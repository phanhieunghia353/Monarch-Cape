package com.monarchcape.physics;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Reads block tops from a Minecraft level. */
final class LevelBlockTops implements BlockTops {
    private final Level level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    LevelBlockTops(Level level) {
        this.level = level;
    }

    @Override
    public double top(int x, int y, int z) {
        pos.set(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            return NONE;
        }
        VoxelShape collision = state.getCollisionShape(level, pos);
        boolean snow = state.getBlock() instanceof SnowLayerBlock; // A single layer has no collision but is visible
        if (collision.isEmpty() && !snow) {
            return NONE;
        }
        // Soul sand, mud and snow are drawn taller than they collide
        return y + Math.max(height(collision), height(state.getShape(level, pos)));
    }

    private static double height(VoxelShape shape) {
        return shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
    }
}
