// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
// Appended to MetalRender's terrain_decode.h and terrain_shade.h: while ray tracing lights the terrain, MetalRender's
// lightmap is left out. A plain grey light stands in, for what is drawn over it, and alpha tells the composite how much.

// Our own vertex stage: MetalRender's terrain_vs only reads the records of merged quads.
struct MrtFrame {
    int4 camBlock;
    float4 camFrac;
};

// Kept small: terrain is mostly vertices, and every value handed on costs time.
struct MrtOut {
    float4 position [[position]];
    half4 color;
    half4 light;           // lightmap place, face shade, stand-in light
    float2 uv;             // in the atlas, or in tiles
    float4 rect [[flat]];  // zero unless the quad repeats its texture
};

struct Terrain {  // Native.bindTerrain
    float time;    // seconds, wrapping every 20 pi
    float amount;  // blocks a tip moves; 0 keeps plants still
    float reach;   // blocks ray tracing relights; 0 leaves the light to MetalRender
    float ambient, sky, block;  // brightness of the light sources now
};

constant uint kPlantGrid = 512;  // Plants.GRID

vertex MrtOut mrt_vs(uint vid [[vertex_id]], uint iid [[instance_id]], device const uint2* list [[buffer(0)]],
                     constant float4x4& projection [[buffer(1)]], constant float4x4& modelView [[buffer(2)]],
                     constant MrtFrame& frame [[buffer(4)]], device const uint* arena [[buffer(5)]],
                     device const uint2* sprites [[buffer(8)]], constant Terrain& terrain [[buffer(24)]],
                     device const uchar* plants [[buffer(25)]]) {
    MrtOut out = {};
    out.position = float4(0, 0, 2, 1);
    uint quad = vid >> 2;
    uint2 entry = list[iid];
    if (quad > (entry.y & 31u)) return out;
    uint tier = (entry.y >> 5) & 3u, corner = vid & 3u;
    TerrainCorner c = terr_decode(arena, sprites, tier, entry.x, quad, corner);
    // the decoder only hands the shade back multiplied into the colour; the third tier has no separate one
    float shade = tier == 0u ? float((arena[(entry.x + quad) * 4u + 3u] >> (8u * corner)) & 255u) / 255.0f
              : tier == 1u ? float(terr_bits(arena + (entry.x + quad * 2u) * 4u, 223u + 8u * corner, 8)) / 255.0f : 1.0f;
    int3 secOff = int3(int(entry.y << 17) >> 24, int(entry.y << 9) >> 24, int(entry.y << 1) >> 24);
    int3 secPos = ((frame.camBlock.xyz >> 4) + secOff) << 4;
    float3 world = c.pos + float3(secPos - frame.camBlock.xyz) - frame.camFrac.xyz;
    if (terrain.amount > 0 && tier != 0u) {  // the first tier only holds faces of full blocks
        // the opposite corner gives the sprite's middle and the quad's foot
        TerrainCorner o = terr_decode(arena, sprites, tier, entry.x, quad, corner ^ 2u);
        uint2 cell = min(uint2((c.uv + o.uv) * 0.5 * kPlantGrid), kPlantGrid - 1);
        uint kind = plants[cell.y * kPlantGrid + cell.x];
        // roots stand still; the upper half of a two-block plant carries on from the tip of the lower
        float weight = kind == 0 ? 0.0 : max(c.pos.y - o.pos.y, 0.0) + (kind == 2 ? 1.0 : 0.0);
        if (weight > 0) {
            // phase from the place in the world, whole waves per 1024 blocks so the wrap does not show
            float2 at = float2(secPos.xz & 1023) + c.pos.xz;
            float k = 6.2831853 / 1024;
            float2 wave = float2(sin(terrain.time * 1.7 + dot(at, float2(97, 61) * k)),
                                 sin(terrain.time * 2.3 + dot(at, float2(-53, 113) * k)));
            float gust = 0.7 + 0.3 * sin(terrain.time * 0.5 + dot(at, float2(11, 7) * k));
            world.xz += wave * gust * terrain.amount * weight;
        }
    }
    out.position = projection * (modelView * float4(world, 1));
    float2 l = float2(c.light >> 4 & 15u, c.light & 15u) / 15;
    l = l / (4 - 3 * l);
    // rt.metal's vanilla(), in grey; never so dark that eight bits lose the texture
    float light = max(min(terrain.ambient + 0.04 + terrain.sky * l.x + terrain.block * l.y, 1.0) * shade, 0.04);
    out.color = half4(half3(c.rgb), half(c.alpha));
    out.light = half4(kLightmapLut[c.light & 0xFFu], half(shade), half(light));
    out.uv = c.tileRect.z > 0 ? c.tile : c.uv;
    out.rect = c.tileRect;
    return out;
}

// 0 where ray tracing lights the pixel, 1 where MetalRender does. The composite fades over the same stretch.
static float mrt_far(float4 pos, float2 fogDist, constant FogUniforms& fog, constant TerrainFogRecon& r, constant Terrain& terrain) {
    // fogged pixels keep vanilla's light: relighting them would relight the fog too
    if (terrain.reach <= 0 || vanilla_fog_factor(fogDist, fog) * fog.color.a >= 0.03) return 1;
    // blocks from the eye, level: terrain_fog_dist only has it mixed with the height
    float w = 1.0f / pos.w;
    float vz = w / r.proj2.x;
    float3 v = float3(((2.0f * pos.x / r.viewport.x - 1.0f) * w - r.proj.z * vz) / r.proj.x,
                      ((1.0f - 2.0f * pos.y / r.viewport.y) * w - r.proj.w * vz) / r.proj.y, vz);
    return smoothstep(0.85, 0.97, length(float2(dot(r.row0.xyz, v) + r.row0.w, dot(r.row2.xyz, v) + r.row2.w)) / terrain.reach);
}

fragment half4 mrt_terrain(MrtOut in [[stage_in]], texture2d<half> blockAtlas [[texture(0)]],
                           texture2d<half> lightmap [[texture(1)]], constant FogUniforms& fog [[buffer(6)]],
                           constant TerrainFogRecon& recon [[buffer(7)]], constant Terrain& terrain [[buffer(24)]]) {
    bool tiled = in.rect.z > 0;
    float2 gx = dfdx(tiled ? in.uv * in.rect.zw : in.uv), gy = dfdy(tiled ? in.uv * in.rect.zw : in.uv);
    float2 uv = tiled ? in.rect.xy + fract(in.uv * 0.99999f) * in.rect.zw : in.uv;
    half4 tex = blockAtlas.sample(kTerrAtlasSampler, uv, gradient2d(gx, gy));
    float2 fogDist = terrain_fog_dist(in.position, recon);
    float far = mrt_far(in.position, fogDist, fog, recon, terrain);
    if (far >= 1) return terrain_shade_cutout(tex, in.color, in.light.xy, fogDist, lightmap, fog);
    if (tex.a < 0.5h && !(in.color.a > 0.994h && in.color.a < 0.998h)) discard_fragment();
    // Shade with exactly the light alpha can hold, so dividing it out again loses nothing. No buffer write here: a
    // fragment with side effects is shaded even where nearer terrain hides it, which cost over a millisecond.
    uint level = uint(round(sqrt(saturate(in.light.w)) * 126));
    uint open = in.light.y > 0.5h;  // to the sky, as far as vanilla knows
    float light = float(level * level) / (126 * 126);
    half3 rgb = tex.rgb * in.color.rgb * half(light / max(in.light.z, 0.01h));
    if (far > 0) rgb = mix(rgb, terrain_shade_cutout(tex, in.color, in.light.xy, fogDist, lightmap, fog).rgb, half(far));
    return half4(rgb, half(float(level << 1 | open) / 255));  // 254 and 255 stay free: other things drawn are opaque
}

// Water as MetalRender shades it; stained glass in the same light as the terrain behind, since the composite divides
// both by that. The pipeline leaves alpha alone: it is still the terrain's.
fragment half4 mrt_translucent(MrtOut in [[stage_in]], texture2d<half> blockAtlas [[texture(0)]],
                               texture2d<half> lightmap [[texture(1)]], constant FogUniforms& fog [[buffer(6)]],
                               constant TerrainFogRecon& recon [[buffer(7)]], constant Terrain& terrain [[buffer(24)]]) {
    bool tiled = in.rect.z > 0;
    float2 gx = dfdx(tiled ? in.uv * in.rect.zw : in.uv), gy = dfdy(tiled ? in.uv * in.rect.zw : in.uv);
    float2 uv = tiled ? in.rect.xy + fract(in.uv * 0.99999f) * in.rect.zw : in.uv;
    half4 tex = blockAtlas.sample(kTerrAtlasSamplerAniso, uv, gradient2d(gx, gy));
    float2 fogDist = terrain_fog_dist(in.position, recon);
    half4 out = terrain_shade_water(tex, in.color, in.light.xy, fogDist, lightmap, fog);
    if (in.color.a >= 0.998h)  // not water, by terrain_shade_water's test
        out.rgb = mix(tex.rgb * in.color.rgb * (in.light.w / max(in.light.z, 0.01h)), out.rgb, half(mrt_far(in.position, fogDist, fog, recon, terrain)));
    return out;
}
// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
