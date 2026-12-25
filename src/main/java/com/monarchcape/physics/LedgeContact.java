package com.monarchcape.physics;

import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;

/**
 * Lets cloth fold over the edges of blocks. What gets into a block leaves it on the shortest way: on top if it is lying there,
 * at the side if it hangs down. All ways out count, the shorter the more, so cloth sliding over an edge is not thrown from one
 * to the other. Cloth whose shape lies on top always goes up, or a block could come to stand in the middle of the cape.
 */
final class LedgeContact {
    private static final float ROOM = TerrainCollider.MARGIN;
    private static final int TRIES = 2;
    /** Blocks that cloth deep in a block rises in one go, when it belongs on top. */
    private static final double RISE = 0.12;
    /** Height above the top from which on a shape clearly lies there. */
    private static final double ON_TOP = 0.1;
    /** Columns that a thread can lead over. */
    private static final int MOST_COLUMNS = 16;
    /** Square of the least distance that counts, which keeps weights finite. */
    private static final double SHORTEST_WAY = 1.0e-9;

    private final GroundField ground;
    /** World position of the point that is being moved. */
    private double x, y, z;
    /** Height at which it should be. */
    private double goalY;
    /** The cloth whose threads are being moved, and where its coordinates start in the world. */
    private float[] xs, ys, zs, shape;
    private double originX, originY, originZ;

    LedgeContact(GroundField ground) {
        this.ground = ground;
    }

    /**
     * Moves a single vertex out. The coordinates of the cloth start at the given place in the world.
     *
     * @param shape height at which each vertex should be
     */
    boolean clearVertex(int i, float[] xs, float[] ys, float[] zs, float[] shape, double originX, double originY, double originZ) {
        x = originX + xs[i];
        y = originY + ys[i];
        z = originZ + zs[i];
        goalY = originY + shape[i];
        if (!ground.isAtLedge(x, y - ROOM, z) || !leave()) {
            return false;
        }
        xs[i] = (float) (x - originX);
        ys[i] = (float) (y - originY);
        zs[i] = (float) (z - originZ);
        return true;
    }

    /**
     * The edge of a block fits between two vertices as well. Moves every thread out that leads over one.
     *
     * @param shape height at which each vertex should be
     */
    void clearThreads(float[] xs, float[] ys, float[] zs, float[] shape, double originX, double originY, double originZ) {
        this.xs = xs;
        this.ys = ys;
        this.zs = zs;
        this.shape = shape;
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        for (int i = COLS; i < COUNT; i++) {
            int right = ClothGrid.right(i), down = ClothGrid.down(i);
            if (right != i) {
                clearThread(i, right);
            }
            if (down != i) {
                clearThread(i, down);
            }
            if (right != i && down != i) { // The corner of a block fits between the threads of a cell
                clearThread(i, down + 1);
                clearThread(right, down);
            }
        }
    }

    /** Follows a thread from column to column. */
    private void clearThread(int a, int b) {
        double ax = originX + xs[a], ay = originY + ys[a], az = originZ + zs[a];
        double dx = xs[b] - xs[a], dy = ys[b] - ys[a], dz = zs[b] - zs[a];
        int blockX = (int) Math.floor(ax), blockZ = (int) Math.floor(az);
        if (blockX == (int) Math.floor(ax + dx) && blockZ == (int) Math.floor(az + dz)) { // Then only its ends can be in a block
            return;
        }
        int stepX = dx > 0.0 ? 1 : -1, stepZ = dz > 0.0 ? 1 : -1;
        // Parts of the thread at which it gets to the next column along each axis
        double nextX = dx == 0.0 ? 1.0 : (blockX + (dx > 0.0 ? 1 : 0) - ax) / dx;
        double nextZ = dz == 0.0 ? 1.0 : (blockZ + (dz > 0.0 ? 1 : 0) - az) / dz;
        double from = 0.0, before = Double.NaN;
        boolean cameAlongX = false;
        for (int k = 0; k < MOST_COLUMNS; k++) {
            boolean goesAlongX = nextX < nextZ;
            double to = Math.min(1.0, goesAlongX ? nextX : nextZ);
            double top = ground.surfaceOf(blockX, blockZ);
            double after = goesAlongX ? ground.surfaceOf(blockX + stepX, blockZ) : ground.surfaceOf(blockX, blockZ + stepZ);
            double start = ay + dy * from, end = ay + dy * to, lower = Math.min(start, end);
            if (lower < top + ROOM) { // Never for walls
                boolean opensBefore = before < top, opensAfter = to < 1.0 && after < top;
                if (Math.max(start, end) < top) {
                    if (opensBefore && opensAfter && cameAlongX != goesAlongX) {
                        double cornerX = blockX + (stepX > 0 == cameAlongX ? 0 : 1), cornerZ = blockZ + (stepZ > 0 == cameAlongX ? 1 : 0);
                        leaveCorner(a, b, 0.5 * (from + to), top, cornerX, cornerZ);
                    } else {
                        riseOnTop(a, b, 0.5 * (from + to), top);
                    }
                } else if (start < end ? opensBefore : opensAfter) {
                    foldOver(a, b, start < end ? from : to, top + ROOM - lower);
                }
            }
            if (to == 1.0) {
                return;
            }
            from = to;
            before = top;
            cameAlongX = goesAlongX;
            if (goesAlongX) {
                blockX += stepX;
                nextX += stepX / dx;
            } else {
                blockZ += stepZ;
                nextZ += stepZ / dz;
            }
        }
    }

    /**
     * Moves a thread at right angles to itself until it clears the edge of a block.
     *
     * @param t     part of the thread at which it crosses the edge
     * @param depth how far it is below the edge there
     */
    private void foldOver(int a, int b, double t, double depth) {
        double dx = xs[b] - xs[a], dy = ys[b] - ys[a], dz = zs[b] - zs[a];
        double flat = Math.sqrt(dx * dx + dz * dz), push = depth * flat / (flat * flat + dy * dy);
        shift(a, b, t, -dx * push * dy / flat, push * flat, -dz * push * dy / flat);
    }

    /**
     * Moves a thread that cuts off the corner of a block on top of it or around it, like a vertex.
     *
     * @param t part of the thread that is in the middle of the block
     */
    private void leaveCorner(int a, int b, double t, double top, double cornerX, double cornerZ) {
        double dx = xs[b] - xs[a], dz = zs[b] - zs[a], toX = cornerX - originX - xs[a], toZ = cornerZ - originZ - zs[a];
        double beside = (toX * dx + toZ * dz) / (dx * dx + dz * dz), wayX = toX - dx * beside, wayZ = toZ - dz * beside;
        double up = upTo(top, a, b, t), open = 1.0 / Math.max(SHORTEST_WAY, wayX * wayX + wayZ * wayZ);
        double sideways = open * sideways(goalOf(a, b, t), top), all = 1.0 / (up * up) + sideways;
        shift(a, b, t, wayX * sideways / all, rise(up, open, all), wayZ * sideways / all);
    }

    /** Lifts a thread that is in a block with no way out at the sides, if it belongs on top. */
    private void riseOnTop(int a, int b, double t, double top) {
        if (goalOf(a, b, t) > top) {
            double rise = Math.min(upTo(top, a, b, t), RISE);
            shift(a, 0.0, rise, 0.0);
            shift(b, 0.0, rise, 0.0);
        }
    }

    private double upTo(double top, int a, int b, double t) {
        return top + ROOM - originY - ys[a] - (ys[b] - ys[a]) * t;
    }

    /** Height in the world at which a point of a thread should be. */
    private double goalOf(int a, int b, double t) {
        return originY + shape[a] + (shape[b] - shape[a]) * t;
    }

    /** Moves a point of a thread by moving both ends, the closer one more. */
    private void shift(int a, int b, double t, double dx, double dy, double dz) {
        double size = (1.0 - t) * (1.0 - t) + t * t;
        shift(a, dx * (1.0 - t) / size, dy * (1.0 - t) / size, dz * (1.0 - t) / size);
        shift(b, dx * t / size, dy * t / size, dz * t / size);
    }

    private void shift(int i, double dx, double dy, double dz) {
        xs[i] += (float) dx;
        ys[i] += (float) dy;
        zs[i] += (float) dz;
    }

    /** @return whether the point was in a block */
    private boolean leave() {
        boolean moved = false;
        for (int tries = 0; tries < TRIES; tries++) {
            boolean inside = false;
            int highX = (int) Math.floor(x + ROOM), highZ = (int) Math.floor(z + ROOM);
            for (int blockZ = (int) Math.floor(z - ROOM); blockZ <= highZ; blockZ++) {
                for (int blockX = (int) Math.floor(x - ROOM); blockX <= highX; blockX++) {
                    inside |= leave(blockX, blockZ);
                }
            }
            if (!inside) {
                break;
            }
            moved = true;
        }
        return moved;
    }

    private boolean leave(int blockX, int blockZ) {
        double up = ground.surfaceOf(blockX, blockZ) + ROOM - y;
        double west = x - blockX + ROOM, east = 1.0 + 2.0 * ROOM - west, north = z - blockZ + ROOM, south = 1.0 + 2.0 * ROOM - north;
        if (!(up > 0.0) || Math.min(Math.min(west, east), Math.min(north, south)) <= 0.0) { // Also for walls
            return false;
        }
        double toWest = weightOf(west, blockX - 1, blockZ), toEast = weightOf(east, blockX + 1, blockZ);
        double toNorth = weightOf(north, blockX, blockZ - 1), toSouth = weightOf(south, blockX, blockZ + 1);
        double open = toWest + toEast + toNorth + toSouth;
        if (open == 0.0) {
            y += up;
            return true;
        }
        double sideways = sideways(goalY, y + up - ROOM), all = 1.0 / (up * up) + open * sideways;
        x += (toEast * east - toWest * west) * sideways / all;
        z += (toSouth * south - toNorth * north) * sideways / all;
        y += rise(up, open, all);
        return true;
    }

    /** How much the ways out at the sides count, 0 to 1: not at all if the shape lies on top. */
    private static double sideways(double goal, double top) {
        return 1.0 - Math.clamp((goal - top - ROOM) / ON_TOP + 1.0, 0.0, 1.0);
    }

    /**
     * @param open how much the ways out at the sides count together
     * @param all  the same with the one on top
     */
    private static double rise(double up, double open, double all) {
        return Math.min(1.0 / (up * all), Math.max(RISE, 1.0 / Math.sqrt(open)));
    }

    /** How much the way out towards a column counts: the shorter it is the more, and nothing if that column is as high. */
    private double weightOf(double way, int blockX, int blockZ) {
        return ground.surfaceOf(blockX, blockZ) < y ? 1.0 / (way * way) : 0.0;
    }
}
