package com.monarchcape.physics;

import java.util.Arrays;

/**
 * The terrain around the player as one continuous height field for the cape to rest on.
 *
 * Blocks are cliffs, and a constraint that jumps by a whole block makes cloth sliding over an edge pop into spikes.
 * So each block's surface is extended outwards as a steep ramp: moving a little always changes the height a little.
 *
 * Which surface counts in each column is decided once per tick by walking outwards from the player's feet, stepping up
 * at most {@link #CLIMB}. Columns that cannot be reached that way are walls.
 */
final class GroundField {
    static final double NONE = Double.NEGATIVE_INFINITY;

    /** Looks up the top of the block at a position, or {@link #NONE} if there is nothing solid. */
    interface BlockTops {
        double top(int x, int y, int z);
    }

    private static final double CLIMB = 2.1;
    /** Surfaces up to this far above the feet are always reachable: the cape comes down onto them from above. */
    private static final double FEET_REACH = 0.6;
    private static final int MAX_DEPTH = 24;
    /** Ramp around each block: flat for the first bit, then falling this many blocks per block. */
    private static final double RAMP_FLAT = 0.07;
    private static final double RAMP_SLOPE = 2.5;

    private int radius = -1;
    private int size;
    private int minX, minZ;
    private double[] surface = new double[0];
    private boolean[] reached = new boolean[0];
    private boolean[] uneven = new boolean[0];
    private int[] queue = new int[0];
    private boolean flat = true;

    void rebuild(BlockTops tops, double feetX, double feetY, double feetZ, int newRadius) {
        if (newRadius != radius) {
            radius = newRadius;
            size = radius * 2 + 1;
            surface = new double[size * size];
            reached = new boolean[size * size];
            uneven = new boolean[size * size];
            queue = new int[size * size];
        }
        int startX = (int) Math.floor(feetX), startZ = (int) Math.floor(feetZ);
        minX = startX - radius;
        minZ = startZ - radius;
        Arrays.fill(reached, false);

        double minCeiling = feetY + FEET_REACH;
        int start = radius * size + radius;
        double first = findSurface(tops, startX, startZ, minCeiling);
        surface[start] = Double.isNaN(first) ? feetY : first;
        reached[start] = true;
        int head = 0, tail = 0;
        queue[tail++] = start;
        while (head < tail) {
            int cell = queue[head++];
            int cx = cell % size, cz = cell / size;
            double ceiling = Math.max(minCeiling, surface[cell] + CLIMB);
            for (int side = 0; side < 4; side++) {
                int nx = cx + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = cz + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= size || nz >= size) continue;
                int next = nz * size + nx;
                if (reached[next]) continue;
                double found = findSurface(tops, minX + nx, minZ + nz, ceiling);
                if (Double.isNaN(found)) continue; // A wall from here, but maybe not from a higher neighbour
                surface[next] = found;
                reached[next] = true;
                queue[tail++] = next;
            }
        }

        flat = true;
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int cell = z * size + x;
                boolean differs = !reached[cell];
                for (int oz = Math.max(0, z - 1); oz <= Math.min(size - 1, z + 1) && !differs; oz++) {
                    for (int ox = Math.max(0, x - 1); ox <= Math.min(size - 1, x + 1); ox++) {
                        int other = oz * size + ox;
                        if (!reached[other] || surface[other] != surface[cell]) {
                            differs = true;
                            break;
                        }
                    }
                }
                uneven[cell] = differs;
                flat &= !differs;
            }
        }
    }

    /** Highest open surface at or below the ceiling, NONE over a deep pit, NaN if solid blocks reach above the ceiling. */
    private static double findSurface(BlockTops tops, int x, int z, double ceiling) {
        int start = (int) Math.floor(ceiling);
        boolean covered = tops.top(x, start + 1, z) != NONE;
        for (int y = start; y > start - MAX_DEPTH; y--) {
            double top = tops.top(x, y, z);
            if (top != NONE) {
                return !covered && top <= ceiling ? top : Double.NaN;
            }
            covered = false;
        }
        return NONE;
    }

    /** True if every column is at the same height, so a plain clamp is enough. */
    boolean isFlat() {
        return flat;
    }

    boolean isWall(double x, double z) {
        int cx = (int) Math.floor(x) - minX, cz = (int) Math.floor(z) - minZ;
        return cx >= 0 && cz >= 0 && cx < size && cz < size && !reached[cz * size + cx];
    }

    /** Continuous ground height at a world position, or NONE. */
    double heightAt(double x, double z) {
        int cx = (int) Math.floor(x) - minX, cz = (int) Math.floor(z) - minZ;
        if (cx < 0 || cz < 0 || cx >= size || cz >= size) {
            return NONE;
        }
        int cell = cz * size + cx;
        if (!uneven[cell]) {
            return surface[cell];
        }
        double fx = x - minX - cx, fz = z - minZ - cz;
        double best = NONE;
        for (int oz = -1; oz <= 1; oz++) {
            if (cz + oz < 0 || cz + oz >= size) continue;
            double dz = oz < 0 ? fz : oz > 0 ? 1.0 - fz : 0.0;
            for (int ox = -1; ox <= 1; ox++) {
                if (cx + ox < 0 || cx + ox >= size) continue;
                int other = cell + oz * size + ox;
                if (!reached[other] || surface[other] <= best) continue;
                double dx = ox < 0 ? fx : ox > 0 ? 1.0 - fx : 0.0;
                double distance = Math.sqrt(dx * dx + dz * dz);
                best = Math.max(best, surface[other] - RAMP_SLOPE * Math.max(0.0, distance - RAMP_FLAT));
            }
        }
        return best;
    }
}
