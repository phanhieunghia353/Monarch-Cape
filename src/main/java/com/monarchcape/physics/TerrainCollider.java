package com.monarchcape.physics;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/**
 * The blocks around the player as the cape sees them. Reads them about once per tick and keeps the cloth on top of the ground;
 * {@link WallCollider} keeps it out of walls.
 *
 * Every correction has to stay continuous in the cloth's position. One that switches on and off at a block edge makes
 * the cloth pop into spikes there; see {@link GroundField} and {@link LedgeContact}.
 */
final class TerrainCollider {
    private static final int COLS = CapeSimulation.COLS;

    /** Gap between the cloth and the ground. */
    static final float MARGIN = 0.036f;
    /** Blocks around the player that are always known, and the most. */
    private static final int LEAST_REACH = 6, MOST_REACH = 32;
    /** Blocks that the cape can get further before the next scan. Its reach counts in steps of this. */
    private static final int SPARE = 2;
    private static final int SHAPE_PASSES = 3;
    /** How often the push that a shape gets is evened out along its rows. */
    private static final int SMOOTHING = 3;
    private static final float SECONDS_BETWEEN_SCANS = 0.05f;
    /** Ledges up to this height above the feet hold the cape, however close they are. */
    private static final float LOW_LEDGE = 1.25f;

    private final GroundField ground = new GroundField();
    private final LedgeContact ledges = new LedgeContact(ground);
    private final BlockCache blocks = new BlockCache();
    private final WallCollider walls = new WallCollider(ground, blocks);
    /** Height of the cape where it was in the last frame, for every column of blocks. */
    private final Long2DoubleOpenHashMap capeAbove = new Long2DoubleOpenHashMap();
    private float sinceScan;

    /** False in menus and in the first frame after a reset. */
    private boolean hasTerrain;
    private double playerX, playerY, playerZ;
    private boolean standing;
    /** The shape before it was moved, and how far each vertex of a row has been. */
    private final float[][] before = new float[3][CapeSimulation.NODE_COUNT];
    private final float[] moved = new float[COLS];

    TerrainCollider() {
        capeAbove.defaultReturnValue(Double.NaN);
    }

    void reset() {
        sinceScan = SECONDS_BETWEEN_SCANS;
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

    /** Reads the terrain around the player, about once per tick. */
    void scan(BlockTops source, float[] rx, float[] ry, float[] rz, double x, double y, double z, float dt) {
        sinceScan += dt;
        if (sinceScan < SECONDS_BETWEEN_SCANS && blocks.readsFrom(source)) {
            return;
        }
        sinceScan = 0f;
        blocks.restart(source);
        capeAbove.clear();
        float farthest = 0f;
        for (int i = COLS; i < rx.length; i++) {
            farthest = Math.max(farthest, rx[i] * rx[i] + rz[i] * rz[i]);
            long column = BlockPos.asLong(Mth.floor(playerX + rx[i]), 0, Mth.floor(playerZ + rz[i]));
            double height = playerY + ry[i], highest = capeAbove.get(column);
            capeAbove.put(column, Double.isNaN(highest) ? height : Math.max(height, highest));
        }
        int reach = (Mth.ceil(Mth.sqrt(farthest)) / SPARE + 2) * SPARE;
        ground.rebuild(blocks, (bx, bz) -> capeAbove.get(BlockPos.asLong(bx, 0, bz)), x, y, z, Mth.clamp(reach, LEAST_REACH, MOST_REACH));
    }

    /** Height the cloth must stay above at a position, all relative to the player; negative infinity if none. */
    float heightAt(float x, float z) {
        return standingClear(x, z, hasTerrain ? ground.heightAt(playerX + x, playerZ + z) : 0.0);
    }

    /** The same without the ramps next to blocks. */
    private float flatHeightAt(float x, float z) {
        if (!hasTerrain) {
            return standing ? MARGIN : Float.NEGATIVE_INFINITY;
        }
        double top = ground.surfaceOf(Mth.floor(playerX + x), Mth.floor(playerZ + z));
        return Double.isNaN(top) ? Float.NEGATIVE_INFINITY : (float) (top - playerY) + MARGIN;
    }

    /** The same for the shape of the cape, which lies more smoothly than the ground is. */
    float drapedHeightAt(float x, float z) {
        return standingClear(x, z, hasTerrain ? ground.drapedHeightAt(playerX + x, playerZ + z) : 0.0);
    }

    private float standingClear(float x, float z, double top) {
        if (!hasTerrain) {
            return standing ? MARGIN : Float.NEGATIVE_INFINITY;
        }
        if (top == BlockTops.NONE) {
            return Float.NEGATIVE_INFINITY;
        }
        float height = (float) (top - playerY) + MARGIN;
        if (height <= LOW_LEDGE || ground.isRaised()) {
            return height;
        }
        // Next to a ledge taller than the shoulders the cape hangs down rather than flipping up behind the head
        float distance = Mth.sqrt(x * x + z * z);
        return Math.min(height, LOW_LEDGE + 2.0f * Math.max(0f, distance - 0.5f));
    }

    boolean isUneven() {
        return hasTerrain && !ground.isFlat();
    }

    /**
     * Moves cloth out of the ground.
     *
     * @param shape   height at which each vertex should be
     * @param originX where the player is in the coordinates of the cloth
     * @return whether the vertex had to move
     */
    boolean clearVertex(int i, float[] xs, float[] ys, float[] zs, float[] shape, float originX, float originY, float originZ) {
        if (isUneven() && ledges.clearVertex(i, xs, ys, zs, shape, playerX - originX, playerY - originY, playerZ - originZ)) {
            return true;
        }
        float floor = flatHeightAt(xs[i] - originX, zs[i] - originZ) + originY;
        if (ys[i] >= floor) {
            return false;
        }
        ys[i] = floor;
        return true;
    }

    /** The same for the threads between vertices, which can only get into the edges of blocks. */
    void clearThreads(float[] xs, float[] ys, float[] zs, float[] shape, float originX, float originY, float originZ) {
        if (isUneven()) {
            ledges.clearThreads(xs, ys, zs, shape, playerX - originX, playerY - originY, playerZ - originZ);
        }
    }

    /** Moves the shape of the cape, relative to the player, out of the ground. A shape in a block would pull the cloth into it. */
    void clearShape(float[] rx, float[] ry, float[] rz) {
        for (int pass = 1; pass <= SHAPE_PASSES; pass++) {
            boolean evensOut = isUneven() && pass < SHAPE_PASSES; // The last pass has to leave it clear of all blocks
            if (evensOut) {
                System.arraycopy(rx, 0, before[0], 0, rx.length);
                System.arraycopy(ry, 0, before[1], 0, ry.length);
                System.arraycopy(rz, 0, before[2], 0, rz.length);
            }
            clearThreads(rx, ry, rz, ry, 0f, 0f, 0f);
            for (int i = COLS; i < ry.length; i++) {
                clearVertex(i, rx, ry, rz, ry, 0f, 0f, 0f);
            }
            if (evensOut) {
                evenOut(before[0], rx);
                evenOut(before[1], ry);
                evenOut(before[2], rz);
            }
        }
    }

    /** A row is one piece of cloth. Pushed out one by one, its vertices would stand out as teeth along the edge of a block. */
    private void evenOut(float[] from, float[] to) {
        for (int first = COLS; first < to.length; first += COLS) {
            for (int c = 0; c < COLS; c++) {
                moved[c] = to[first + c] - from[first + c];
            }
            for (int k = 0; k < SMOOTHING; k++) {
                float last = moved[0];
                for (int c = 0; c < COLS; c++) {
                    float own = moved[c];
                    moved[c] = 0.5f * own + 0.25f * (last + moved[Math.min(c + 1, COLS - 1)]);
                    last = own;
                }
            }
            for (int c = 0; c < COLS; c++) {
                to[first + c] = from[first + c] + moved[c];
            }
        }
    }

    /** Works out the height of the ground below each vertex, or that of the vertex itself if it hangs beside a block. */
    void findGroundBelow(float[] rx, float[] ry, float[] rz, float[] below) {
        for (int i = 0; i < ry.length; i++) {
            below[i] = Math.min(ry[i], heightAt(rx[i], rz[i]));
        }
    }
}
