// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
package dev.metalrt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Where the plant textures lie in the block atlas: all the terrain's vertex stage has to tell a plant by. */
final class Plants {
    private Plants() {
    }

    private static final int GRID = 512;  // record.metal's kPlantGrid
    private static Object models;  // what the map was built from; a resource reload replaces it

    /** A byte per atlas cell: 0 not a plant, 1 rooted, 2 upper half. Null while the last one handed out still holds. */
    static ByteBuffer changed() {
        var set = Minecraft.getInstance().getModelManager().getBlockStateModelSet();
        if (set == models) return null;
        models = set;
        ByteBuffer map = ByteBuffer.allocateDirect(GRID * GRID);
        RandomSource random = RandomSource.create(42);
        List<BlockStateModelPart> parts = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof VegetationBlock)) continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                // lily pads and azaleas are things one bumps into, not blades in the wind
                if (!state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) continue;
                byte kind = (byte) (state.hasProperty(DoublePlantBlock.HALF)
                        && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER ? 2 : 1);
                parts.clear();
                random.setSeed(42);
                set.get(state).collectParts(random, parts);
                for (BlockStateModelPart part : parts) {
                    for (BakedQuad q : part.getQuads(null)) mark(map, q, kind);
                    for (Direction side : Direction.values())
                        for (BakedQuad q : part.getQuads(side)) mark(map, q, kind);
                }
            }
        }
        return map;
    }

    private static void mark(ByteBuffer map, BakedQuad quad, byte kind) {
        TextureAtlasSprite sprite = quad.materialInfo().sprite();
        int x1 = (int) Math.ceil(sprite.getU1() * GRID), y1 = (int) Math.ceil(sprite.getV1() * GRID);
        for (int y = (int) (sprite.getV0() * GRID); y < y1; y++)
            for (int x = (int) (sprite.getU0() * GRID); x < x1; x++) map.put(y * GRID + x, kind);
    }
}
