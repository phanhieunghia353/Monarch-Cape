package com.monarchcape.physics;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;

/**
 * Keeps the cloth on top of the ground and out of walls.
 *
 * Every correction has to stay continuous in the cloth's position. One that switches on and off at a block edge makes
 * the cloth pop into spikes there; see {@link GroundField} and {@link FaceSampler}.
 */
final class TerrainCollider {
    private static final int COLS = CapeSimulation.COLS;
    private static final int ROWS = CapeSimulation.ROWS;

    /** Gap between the cloth and the ground. */
    private static final float MARGIN = 0.036f;
    private static final float RETRACT_ROWS_PER_SECOND = 45f;
    private static final float EXTEND_ROWS_PER_SECOND = 25f;
    private static final int FIRST_HELD_ROW = 3;

    private final GroundField ground = new GroundField();
    private final FaceSampler sampler = new FaceSampler();
    private final BlockPos.MutableBlockPos blockPos = new BlockPos.MutableBlockPos();

    /** Block tops read during the current tick. NaN means not read yet. */
    private final Long2DoubleOpenHashMap blockTops = new Long2DoubleOpenHashMap();
    private int scannedTick = Integer.MIN_VALUE;
    private Level scannedLevel;

    /** The level the cloth is in, or null where there is no terrain (menus, and the first frame after a reset). */
    private Level level;
    private double playerX, playerY, playerZ;
    private boolean standing;

    /** How many rows of each column are free before a wall holds the rest back. Eased, so it never snaps. */
    private final float[] reach = new float[COLS];
    private final float[] reachTarget = new float[COLS];

    TerrainCollider() {
        blockTops.defaultReturnValue(Double.NaN);
    }

    void reset() {
        Arrays.fill(reach, ROWS - 1);
    }

    /**
     * Sets the player position that cloth coordinates are relative to.
     *
     * @param standing without a level, whether to assume flat ground at the player's feet
     */
    void moveTo(Level level, double x, double y, double z, boolean standing) {
        this.level = level;
        this.playerX = x;
        this.playerY = y;
        this.playerZ = z;
        this.standing = standing;
    }

    /** Reads the terrain around the player, at most once per tick unless the animation clock is standing still. */
    void scan(Level level, double x, double y, double z, float ageInTicks, boolean clockStopped, float scaleLength) {
        int tick = Mth.floor(ageInTicks);
        if (tick == scannedTick && level == scannedLevel && !clockStopped) {
            return;
        }
        blockTops.clear();
        scannedTick = tick;
        scannedLevel = level;
        int radius = Mth.clamp((int) Math.ceil(9.5f * scaleLength) + 1, 6, 24);
        ground.rebuild((bx, by, bz) -> blockTop(level, bx, by, bz), x, y, z, radius);
    }

    /** Height the cloth must stay above at a position, all relative to the player; negative infinity if none. */
    float heightAt(float x, float z) {
        if (level == null) {
            return standing ? MARGIN : Float.NEGATIVE_INFINITY;
        }
        double top = ground.heightAt(playerX + x, playerZ + z);
        if (top == GroundField.NONE) {
            return Float.NEGATIVE_INFINITY;
        }
        // Next to a ledge taller than the shoulders the cape hangs down rather than flipping up behind the head
        float distance = Mth.sqrt(x * x + z * z);
        float highest = 1.25f + 2.0f * Math.max(0f, distance - 0.5f);
        return Math.min((float) (top - playerY) + MARGIN, highest);
    }

    /** Lifts the cloth so that no part of any face is below the ground. */
    void liftOffGround(float[] rx, float[] ry, float[] rz) {
        if (level == null || ground.isFlat()) {
            for (int i = COLS; i < ry.length; i++) {
                ry[i] = Math.max(ry[i], heightAt(rx[i], rz[i]));
            }
            return;
        }
        float[] floor = sampler.maxOverFaces(rx, rz, this::heightAt);
        for (int i = COLS; i < ry.length; i++) {
            ry[i] = Math.max(ry[i], floor[i]);
        }
    }

    /**
     * Shortens each cloth column to where it would enter a wall and bunches the rest up there. The length is eased over
     * time and between neighbouring columns, so swinging past a corner gathers or releases the cloth gradually.
     */
    void holdBackAtWalls(float[] rx, float[] ry, float[] rz, float dt) {
        if (level == null) {
            reset();
            return;
        }
        for (int c = 0; c < COLS; c++) {
            reachTarget[c] = ground.isFlat() ? ROWS - 1 : freeRows(c, rx, ry, rz);
        }
        for (int c = 1; c < COLS; c++) {
            reachTarget[c] = Math.min(reachTarget[c], reachTarget[c - 1] + 1f);
        }
        for (int c = COLS - 2; c >= 0; c--) {
            reachTarget[c] = Math.min(reachTarget[c], reachTarget[c + 1] + 1f);
        }
        for (int c = 0; c < COLS; c++) {
            reach[c] = Mth.clamp(reachTarget[c], reach[c] - RETRACT_ROWS_PER_SECOND * dt, reach[c] + EXTEND_ROWS_PER_SECOND * dt);
            gatherBelow(c, reach[c], rx, ry, rz);
        }
    }

    /** Number of rows, with a fraction, between the collar and the first wall this column runs into. */
    private float freeRows(int c, float[] rx, float[] ry, float[] rz) {
        for (int r = FIRST_HELD_ROW; r < ROWS; r++) {
            if (!insideWall(c, r, 0f, rx, ry, rz)) {
                continue;
            }
            float free = 0f, blocked = 1f; // Position between row r-1 and row r
            for (int step = 0; step < 5; step++) {
                float mid = (free + blocked) * 0.5f;
                if (insideWall(c, r, 1f - mid, rx, ry, rz)) {
                    blocked = mid;
                } else {
                    free = mid;
                }
            }
            return Math.max(FIRST_HELD_ROW, r - 1 + free - 0.2f);
        }
        return ROWS - 1;
    }

    /** Whether the cloth at row r, moved back towards row r-1 by the given fraction, is inside a wall. */
    private boolean insideWall(int c, int r, float towardsPrevious, float[] rx, float[] ry, float[] rz) {
        int i = CapeSimulation.idx(c, r), previous = CapeSimulation.idx(c, r - 1);
        double x = playerX + Mth.lerp(towardsPrevious, rx[i], rx[previous]);
        double z = playerZ + Mth.lerp(towardsPrevious, rz[i], rz[previous]);
        if (!ground.isWall(x, z)) {
            return false;
        }
        double y = playerY + Mth.lerp(towardsPrevious, ry[i], ry[previous]);
        return blockTop(level, Mth.floor(x), Mth.floor(y), Mth.floor(z)) > y;
    }

    private static void gatherBelow(int c, float rows, float[] rx, float[] ry, float[] rz) {
        int row = Mth.floor(rows);
        if (row >= ROWS - 1) {
            return;
        }
        float t = rows - row;
        int a = CapeSimulation.idx(c, row), b = CapeSimulation.idx(c, row + 1);
        float x = Mth.lerp(t, rx[a], rx[b]), y = Mth.lerp(t, ry[a], ry[b]), z = Mth.lerp(t, rz[a], rz[b]);
        for (int r = row + 1; r < ROWS; r++) {
            int i = CapeSimulation.idx(c, r);
            rx[i] = x;
            ry[i] = y;
            rz[i] = z;
        }
    }

    private double blockTop(Level level, int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        double top = blockTops.get(key);
        if (Double.isNaN(top)) {
            top = readBlockTop(level, x, y, z);
            blockTops.put(key, top);
        }
        return top;
    }

    private double readBlockTop(Level level, int x, int y, int z) {
        blockPos.set(x, y, z);
        BlockState state = level.getBlockState(blockPos);
        if (state.isAir()) {
            return GroundField.NONE;
        }
        VoxelShape collision = state.getCollisionShape(level, blockPos);
        boolean snow = state.getBlock() instanceof SnowLayerBlock; // A single layer has no collision but is visible
        if (collision.isEmpty() && !snow) {
            return GroundField.NONE;
        }
        // Soul sand, mud and snow are drawn taller than they collide
        return y + Math.max(height(collision), height(state.getShape(level, blockPos)));
    }

    private static double height(VoxelShape shape) {
        return shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y);
    }
}
