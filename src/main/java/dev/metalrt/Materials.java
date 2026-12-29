package dev.metalrt;

/** Vanilla has no PBR textures, so material values are guessed from the block's name. */
final class Materials {
    private Materials() {
    }

    /** rgba8, red in the low byte. */
    static int color(String name, int mapColor, int light) {
        int rgb = mapColor;
        if (light > 0) rgb = lightColor(name, mapColor);  // for light sources this is the colour they emit
        return 0xFF000000 | (rgb & 0x00FF00) | (rgb >> 16 & 0xFF) | (rgb & 0xFF) << 16;
    }

    /** First match wins, so the specific names come before the general ones. */
    private static final String[][] LIGHTS = {
            { "end_portal", "30E0B0" }, { "end_gateway", "30E0B0" }, { "portal", "B040FF" }, { "soul", "30C8FF" },
            { "redstone_lamp", "FFC070" }, { "redstone", "FF2010" }, { "copper_bulb", "FFB060" },
            { "copper_torch", "60FF70" }, { "copper_lantern", "60FF70" }, { "copper_campfire", "60FF70" },
            { "sea_lantern", "B0F0FF" }, { "sea_pickle", "B0FF90" }, { "conduit", "80E8FF" }, { "beacon", "D0F4FF" },
            { "end_rod", "F0E8FF" }, { "glowstone", "FFD070" }, { "shroomlight", "FF9038" },
            { "verdant_froglight", "90FFA0" }, { "pearlescent_froglight", "F0A0FF" }, { "ochre_froglight", "FFE060" },
            { "lava", "FF5808" }, { "magma", "FF4808" }, { "fire", "FF8020" }, { "crying_obsidian", "9030FF" },
            { "respawn_anchor", "A040FF" }, { "amethyst", "C080FF" }, { "sculk", "20D0D0" }, { "glow_lichen", "80E0B0" },
            { "ender_chest", "40D0A0" }, { "torch", "FFA040" }, { "lantern", "FFA848" }, { "vines", "FFB030" } };

    static int lightColor(String name, int mapColor) {
        for (String[] l : LIGHTS) if (name.contains(l[0])) return Integer.parseInt(l[1], 16);
        return 0xFFB060;
    }

    /** roughness, metalness, emission in bytes 0-2; byte 3 is filled by the mesher. */
    static int props(String name, boolean water, int light) {
        float rough = 0.9f, metal = 0;
        boolean weathered = name.contains("ore") || name.contains("oxidized") || name.contains("weathered")
                || name.startsWith("raw_");
        boolean pack = Config.on("pbrPack");
        if (water) rough = 0.03f;
        else if (pack && !weathered && (name.contains("diamond_block") || name.contains("emerald_block")
                || name.contains("lapis_block") || name.contains("redstone_block") || name.contains("amethyst_block")
                || name.contains("quartz") || name.contains("obsidian") || name.contains("glazed") || name.contains("ice"))) {
            rough = 0.04f;  // the pack's polished surfaces mirror sharply
            if (name.endsWith("_block") && !name.contains("quartz")) metal = 0.45f;
        }
        else if (!weathered && (name.contains("iron_block") || name.contains("gold_block") || name.contains("copper")
                || name.contains("netherite_block"))) {
            rough = 0.08f;
            metal = 1;
        } else if (!weathered && (name.contains("anvil") || name.contains("chain") || name.contains("cauldron")
                || name.contains("hopper") || name.startsWith("iron_") || name.equals("bell"))) {
            rough = 0.3f;
            metal = 1;
        } else if (name.contains("glazed")) rough = 0.06f;
        else if (name.contains("ice") || name.contains("diamond_block") || name.contains("emerald_block")) rough = 0.12f;
        else if (name.contains("obsidian") || name.contains("lapis_block") || name.contains("amethyst")) rough = 0.2f;
        else if (name.startsWith("polished") || name.contains("quartz") || name.contains("prismarine")
                || name.contains("purpur")) rough = 0.3f;
        else if (name.contains("concrete") || name.contains("terracotta")) rough = 0.75f;
        else if (name.contains("planks") || name.startsWith("smooth_")) rough = 0.65f;
        return (int) (rough * 255) | (int) (metal * 255) << 8 | (light * 17) << 16;
    }
}
