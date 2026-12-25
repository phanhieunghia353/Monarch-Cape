package com.monarchcape.physics;

import java.util.Arrays;

/**
 * The terrain around the player as one continuous height field for the cape to rest on.
 *
 * Blocks are cliffs, and a constraint that jumps by a whole block makes cloth sliding over an edge pop into spikes.
 * So each block's surface is extended outwards as a steep ramp: moving a little always changes the height a little.
 *
 * Which surface counts in each column is decided once per tick by walking outwards from the player's feet, stepping up
 * at most {@link #CLIMB}. The cape also lies on whatever it is above already, however high that is for the player.
 * All other columns are walls.
 */
final class GroundField {
    private static final double NONE = BlockTops.NONE;

    private static final double CLIMB = 2.1;
    /** Surfaces up to this far above the feet are always reachable: the cape comes down onto them from above. */
    private static final double FEET_REACH = 0.6;
    private static final int MAX_DEPTH = 24;
    private static final double ROOM_ABOVE = 0.3;
    /** Ramp around each block: flat for the first bit, then falling at least this many blocks per block. */
    private static final double RAMP_FLAT = 0.07;
    private static final double RAMP_SLOPE = 2.5;
    private static final double STEEPER = 3.5;
    /** Next to a drop the ramp gets steeper, to end well before the next block. Drops count up to this depth. */
    private static final double DEEPEST_RAMP = 14.0;
    /** Depth below the feet at which cloth cannot tell any more how deep it is. */
    private static final double DEEPEST = 30.0;
    /** Distance from the edge of the field at which a position still counts as inside. */
    private static final double EDGE = 1.0e-3;

    private int radius = -1;
    private int size;
    private int minX, minZ;
    private double[] surface = new double[0];
    private boolean[] reached = new boolean[0];
    private boolean[] uneven = new boolean[0];
    /** Highest surface of each uneven column and those around it. */
    private double[] highest = new double[0];
    private int[] queue = new int[0];
    private boolean flat = true;
    private boolean raised;
    private boolean walls;
    /** Height below which no column counts as any deeper. */
    private double lowest;
    private final DrapedGround draped = new DrapedGround();

    /** Height of the cape above a column, or NaN if it is not there. */
    interface Cape {
        double heightAbove(int x, int z);
    }

    void rebuild(BlockTops tops, Cape cape, double feetX, double feetY, double feetZ, int newRadius) {
        if (newRadius != radius) {
            radius = newRadius;
            size = radius * 2 + 1;
            surface = new double[size * size];
            reached = new boolean[size * size];
            uneven = new boolean[size * size];
            highest = new double[size * size];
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
        queue[0] = start;
        spread(tops, minCeiling, 1);
        raised = false;
        for (int cell = 0; cell < reached.length; cell++) {
            double above = reached[cell] ? Double.NaN : cape.heightAbove(minX + cell % size, minZ + cell / size);
            if (Double.isNaN(above)) {
                continue;
            }
            double found = findSurface(tops, minX + cell % size, minZ + cell / size, above + ROOM_ABOVE);
            if (!Double.isNaN(found) && found != NONE) {
                surface[cell] = found;
                reached[cell] = raised = true;
                queue[0] = cell;
                spread(tops, minCeiling, 1);
            }
        }
        findUneven();
        lowest = feetY - DEEPEST;
        if (!flat) {
            draped.rebuild(this, minX, minZ, size);
        }
    }

    /** Steps from the columns in the queue to their neighbours, and on from there. */
    private void spread(BlockTops tops, double minCeiling, int tail) {
        int head = 0;
        while (head < tail) {
            int cell = queue[head++];
            int cx = cell % size, cz = cell / size;
            double ceiling = Math.max(minCeiling, surface[cell] + CLIMB);
            for (int side = 0; side < 4; side++) {
                int nx = cx + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nz = cz + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (nx < 0 || nz < 0 || nx >= size || nz >= size) {
                    continue;
                }
                int next = nz * size + nx;
                if (reached[next]) {
                    continue;
                }
                double found = findSurface(tops, minX + nx, minZ + nz, ceiling);
                if (Double.isNaN(found)) { // A wall from here, but maybe not from a higher neighbour
                    continue;
                }
                surface[next] = found;
                reached[next] = true;
                queue[tail++] = next;
            }
        }
    }

    private void findUneven() {
        flat = true;
        walls = false;
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int cell = z * size + x;
                boolean differs = !reached[cell];
                walls |= differs;
                double top = NONE;
                for (int oz = Math.max(0, z - 1); oz <= Math.min(size - 1, z + 1); oz++) {
                    for (int ox = Math.max(0, x - 1); ox <= Math.min(size - 1, x + 1); ox++) {
                        int other = oz * size + ox;
                        differs |= !reached[other] || surface[other] != surface[cell];
                        top = reached[other] ? Math.max(top, surface[other]) : top;
                    }
                }
                highest[cell] = top;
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

    /** Whether the cape lies on something too high for the player to step onto. */
    boolean isRaised() {
        return raised;
    }

    /** True if every column is at the same height, so a plain clamp is enough. */
    boolean isFlat() {
        return flat;
    }

    boolean hasWalls() {
        return walls;
    }

    boolean isWall(int x, int z) {
        int cx = x - minX, cz = z - minZ;
        return cx >= 0 && cz >= 0 && cx < size && cz < size && !reached[cz * size + cx];
    }

    /** Height of a column, no lower than {@link #lowest}, or NaN for walls and outside the field. */
    double surfaceOf(int x, int z) {
        int cx = x - minX, cz = z - minZ;
        boolean known = cx >= 0 && cz >= 0 && cx < size && cz < size && reached[cz * size + cx];
        return known ? Math.max(lowest, surface[cz * size + cx]) : Double.NaN;
    }

    double lowest() {
        return lowest;
    }

    /** Whether a point is close to the side of a block and not above it. */
    boolean isAtLedge(double x, double y, double z) {
        int cx = (int) Math.floor(x) - minX, cz = (int) Math.floor(z) - minZ;
        return cx >= 0 && cz >= 0 && cx < size && cz < size && uneven[cz * size + cx] && y < highest[cz * size + cx];
    }

    /** In fast flight the cape can reach beyond the field. There the ground goes on as at its edge. */
    private double within(double position, int min) {
        return Math.clamp(position, min + EDGE, min + size - EDGE);
    }

    /** The height at which a heavy cape comes to lie, see {@link DrapedGround}. */
    double drapedHeightAt(double x, double z) {
        return flat ? heightAt(x, z) : draped.heightAt(within(x, minX), within(z, minZ));
    }

    /** Continuous ground height at a world position, or NONE over a pit. */
    double heightAt(double x, double z) {
        x = within(x, minX);
        z = within(z, minZ);
        int cx = (int) Math.floor(x) - minX, cz = (int) Math.floor(z) - minZ;
        int cell = cz * size + cx;
        if (!uneven[cell]) {
            return surface[cell];
        }
        double fx = x - minX - cx, fz = z - minZ - cz;
        double best = reached[cell] ? surface[cell] : NONE; // Only higher neighbours can add to that
        for (int oz = -1; oz <= 1; oz++) {
            if (cz + oz < 0 || cz + oz >= size) {
                continue;
            }
            double dz = oz < 0 ? fz : oz > 0 ? 1.0 - fz : 0.0;
            for (int ox = -1; ox <= 1; ox++) {
                if (cx + ox < 0 || cx + ox >= size) {
                    continue;
                }
                int other = cell + oz * size + ox;
                if (!reached[other] || surface[other] <= best) {
                    continue;
                }
                double dx = ox < 0 ? fx : ox > 0 ? 1.0 - fx : 0.0;
                double distance = Math.sqrt(dx * dx + dz * dz);
                double drop = reached[cell] ? Math.min(DEEPEST_RAMP, surface[other] - surface[cell]) : 0.0;
                double slope = Math.max(RAMP_SLOPE, STEEPER * drop);
                best = Math.max(best, surface[other] - slope * Math.max(0.0, distance - RAMP_FLAT));
            }
        }
        return best;
    }
}
