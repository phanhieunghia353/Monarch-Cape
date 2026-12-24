package com.monarchcape.physics;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.Arrays;

/**
 * The blocks around the player as the cape sees them. Reads them once per tick and keeps the cloth on top of the ground;
 * {@link WallCollider} keeps it out of walls.
 *
 * Every correction has to stay continuous in the cloth's position. One that switches on and off at a block edge makes
 * the cloth pop into spikes there; see {@link GroundField} and {@link FaceSampler}.
 */
final class TerrainCollider {
    private static final int COLS = CapeSimulation.COLS;

    /** Gap between the cloth and the ground. */
    static final float MARGIN = 0.036f;
    /** Blocks per second. Cloth swinging past the edge of a drop would otherwise jump up to the ledge in one frame. */
    private static final float LIFT_SPEED = 16f;
    private static final float SETTLE_SPEED = 12f;
    private static final float AT_FEET = 0.4f;

    private final GroundField ground = new GroundField();
    private final FaceSampler sampler = new FaceSampler();
    private final BlockCache blocks = new BlockCache();
    private final WallCollider walls = new WallCollider(ground, blocks);
    /** Height of the cape where it was in the last frame, for every column of blocks. */
    private final Long2DoubleOpenHashMap capeAbove = new Long2DoubleOpenHashMap();
    private int scannedTick = Integer.MIN_VALUE;

    /** False in menus and in the first frame after a reset. */
    private boolean hasTerrain;
    private double playerX, playerY, playerZ;
    private boolean standing;

    /** How far each vertex is currently raised to clear the ground. */
    private final float[] lift = new float[CapeSimulation.NODE_COUNT];

    TerrainCollider() {
        capeAbove.defaultReturnValue(Double.NaN);
    }

    void reset() {
        Arrays.fill(lift, 0f);
    }

    WallCollider walls() {
        return walls;
    }

    /**
     * Sets the player position that cloth coordinates are relative to.
     *
     * @param hasTerrain whether to collide with the blocks read by {@link #scan}
     * @param standing   without blocks, whether to assume flat ground at the player's feet
     */
    void moveTo(boolean hasTerrain, double x, double y, double z, boolean standing) {
        this.hasTerrain = hasTerrain;
        this.playerX = x;
        this.playerY = y;
        this.playerZ = z;
        this.standing = standing;
        walls.moveTo(hasTerrain, x, y, z);
    }

    /** Reads the terrain around the player, at most once per tick unless the animation clock is standing still. */
    void scan(BlockTops source, float[] rx, float[] ry, float[] rz, double x, double y, double z, float ageInTicks, boolean clockStopped, float scaleLength) {
        int tick = Mth.floor(ageInTicks);
        if (tick == scannedTick && blocks.readsFrom(source) && !clockStopped) {
            return;
        }
        scannedTick = tick;
        blocks.restart(source);
        capeAbove.clear();
        for (int i = COLS; i < rx.length; i++) {
            long column = BlockPos.asLong(Mth.floor(playerX + rx[i]), 0, Mth.floor(playerZ + rz[i]));
            double height = playerY + ry[i], highest = capeAbove.get(column);
            capeAbove.put(column, Double.isNaN(highest) ? height : Math.max(height, highest));
        }
        int radius = Mth.clamp((int) Math.ceil(9.5f * scaleLength) + 1, 6, 24);
        ground.rebuild(blocks, (bx, bz) -> capeAbove.get(BlockPos.asLong(bx, 0, bz)), x, y, z, radius);
    }

    /** Height the cloth must stay above at a position, all relative to the player; negative infinity if none. */
    float heightAt(float x, float z) {
        if (!hasTerrain) {
            return standing ? MARGIN : Float.NEGATIVE_INFINITY;
        }
        double top = ground.heightAt(playerX + x, playerZ + z);
        if (top == BlockTops.NONE) {
            return Float.NEGATIVE_INFINITY;
        }
        float height = (float) (top - playerY) + MARGIN;
        if (ground.isRaised()) {
            return height;
        }
        // Next to a ledge taller than the shoulders the cape hangs down rather than flipping up behind the head
        float distance = Mth.sqrt(x * x + z * z);
        return Math.min(height, 1.25f + 2.0f * Math.max(0f, distance - 0.5f));
    }

    boolean isUneven() {
        return hasTerrain && !ground.isFlat();
    }

    /** Whether a position, relative to the player, is inside a block. The surface itself is not. */
    boolean isInsideBlock(float x, float y, float z) {
        double worldY = playerY + y;
        return blocks.top(Mth.floor(playerX + x), Mth.floor(worldY), Mth.floor(playerZ + z)) > worldY + 0.01;
    }

    /** Lifts the cloth so that no part of any face stays below the ground. */
    void liftOffGround(float[] rx, float[] ry, float[] rz, float dt) {
        if (!isUneven()) {
            for (int i = COLS; i < ry.length; i++) {
                lift[i] = Math.max(0f, heightAt(rx[i], rz[i]) - ry[i]);
                ry[i] += lift[i];
            }
            return;
        }
        float[] floor = sampler.maxOverFaces(rx, rz, this::heightAt);
        for (int i = COLS; i < ry.length; i++) {
            // Raised together with a face that reaches over the next block, cloth at the feet would end up inside the player
            boolean atFeet = standing && rx[i] * rx[i] + rz[i] * rz[i] < AT_FEET * AT_FEET;
            float needed = Math.max(0f, (atFeet ? heightAt(rx[i], rz[i]) : floor[i]) - ry[i]);
            lift[i] = Mth.clamp(needed, lift[i] - SETTLE_SPEED * dt, lift[i] + LIFT_SPEED * dt);
            ry[i] += lift[i];
        }
    }
}
