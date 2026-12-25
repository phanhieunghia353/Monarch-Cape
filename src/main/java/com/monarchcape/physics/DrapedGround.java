package com.monarchcape.physics;

import net.minecraft.util.Mth;

/**
 * The ground as a heavy cape lies on it. {@link GroundField} says where the ground really is; this is never below that.
 *
 * Cloth easily bends one way. It folds down every step of a staircase and hangs down behind a ledge. It cannot bend two ways at
 * once without crumpling, so over single blocks and holes it comes down in a slope and bridges what is too narrow for it.
 */
final class DrapedGround {
    /** Heights known per block and direction. In between they are interpolated. */
    private static final int PER_BLOCK = 4;
    private static final double TOUCHING = 0.1;
    private static final double LEAST_WIDTH = 0.25;
    /** Beside a deeper drop than this the slope gets narrower again, because cloth hangs down there. */
    private static final double DEEP = 2.0;
    /** The most that a difference between two columns counts when looking for the ways the ground bends. */
    private static final double STEEPEST = 2.0;
    /** How much the ground has to bend the second way, compared with the first, for cloth to bridge it. */
    private static final double BENDS_TWO_WAYS = 0.25;

    /** How cloth lies that has to bend only one way, and two ways. */
    private final Drape folded = new Drape(0.1, 0.4, 3), bridged = new Drape(0.3, 0.7, 8);
    private int size, count;
    private int minX, minZ;
    /** Top of the blocks right below each height, which smoothing must not go through. */
    private double[] top = new double[0];
    /** For every column 0 where the ground bends one way to 1 where it bends two ways. */
    private double[] bridging = new double[0];
    private double[] slopeX = new double[0], slopeZ = new double[0];

    /** @param size number of columns along each side of the field, which starts at a block */
    void rebuild(GroundField ground, int minX, int minZ, int size) {
        this.minX = minX;
        this.minZ = minZ;
        if (this.size != size) {
            this.size = size;
            count = size * PER_BLOCK + 1;
            top = new double[count * count];
            bridging = new double[size * size];
            slopeX = new double[size * size];
            slopeZ = new double[size * size];
        }
        folded.rebuild(ground);
        bridged.rebuild(ground);
        findBridges(ground);
    }

    /** Looks at the slopes around every column: whether they all lead the same way or its opposite. */
    private void findBridges(GroundField ground) {
        for (int cell = 0; cell < bridging.length; cell++) {
            int x = minX + cell % size, z = minZ + cell / size;
            slopeX[cell] = slope(ground.surfaceOf(x, z), ground.surfaceOf(x + 1, z));
            slopeZ[cell] = slope(ground.surfaceOf(x, z), ground.surfaceOf(x, z + 1));
        }
        for (int cell = 0; cell < bridging.length; cell++) {
            double xx = 0.0, zz = 0.0, xz = 0.0;
            for (int cz = Math.max(0, cell / size - 2); cz <= Math.min(size - 1, cell / size + 1); cz++) {
                for (int cx = Math.max(0, cell % size - 2); cx <= Math.min(size - 1, cell % size + 1); cx++) {
                    double dx = slopeX[cz * size + cx], dz = slopeZ[cz * size + cx];
                    xx += dx * dx;
                    zz += dz * dz;
                    xz += dx * dz;
                }
            }
            double middle = 0.5 * (xx + zz), apart = Math.sqrt(0.25 * (xx - zz) * (xx - zz) + xz * xz);
            bridging[cell] = middle == 0.0 ? 0.0 : ClothMath.smooth((float) ((middle - apart) / (middle + apart) / BENDS_TWO_WAYS));
        }
    }

    private static double slope(double from, double to) {
        return Double.isNaN(from) || Double.isNaN(to) ? 0.0 : Math.clamp(to - from, -STEEPEST, STEEPEST);
    }

    double heightAt(double x, double z) {
        double px = (x - minX) * PER_BLOCK, pz = (z - minZ) * PER_BLOCK;
        if (px < 0.0 || pz < 0.0 || px >= count - 1 || pz >= count - 1) {
            return BlockTops.NONE;
        }
        return Mth.lerp(bridgingAt(x - minX - 0.5, z - minZ - 0.5), folded.heightAt(px, pz), bridged.heightAt(px, pz));
    }

    private double bridgingAt(double x, double z) {
        double cx = Math.clamp(x, 0.0, size - 1.001), cz = Math.clamp(z, 0.0, size - 1.001);
        return interpolate(bridging, size, cx, cz);
    }

    private static double interpolate(double[] values, int width, double x, double z) {
        int i = (int) x, j = (int) z, k = j * width + i;
        double near = Mth.lerp(x - i, values[k], values[k + 1]), far = Mth.lerp(x - i, values[k + width], values[k + width + 1]);
        return Mth.lerp(z - j, near, far);
    }

    /** One way for cloth to lie on the ground. */
    private final class Drape {
        /** Distance around a block over which cloth lies as high as on top of it, and width of the slope next to that. */
        private final double ledge, slopeWidth;
        private final int smoothingPasses;
        private double[] height = new double[0], smoothed = new double[0];

        Drape(double ledge, double slopeWidth, int smoothingPasses) {
            this.ledge = ledge;
            this.slopeWidth = slopeWidth;
            this.smoothingPasses = smoothingPasses;
        }

        void rebuild(GroundField ground) {
            if (height.length != count * count) {
                height = new double[count * count];
                smoothed = new double[count * count];
            }
            for (int j = 0; j < count; j++) {
                for (int i = 0; i < count; i++) {
                    layOver(ground, j * count + i, minX + (double) i / PER_BLOCK, minZ + (double) j / PER_BLOCK);
                }
            }
            for (int pass = 0; pass < smoothingPasses; pass++) {
                smooth(1);
                smooth(count);
            }
        }

        private void layOver(GroundField ground, int k, double x, double z) {
            int cellX = (int) Math.floor(x), cellZ = (int) Math.floor(z);
            double own = ground.surfaceOf(cellX, cellZ);
            if (Double.isNaN(own)) { // Inside a wall, where cloth never is
                own = highestAround(ground, cellX, cellZ);
            }
            double highest = own, below = own;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    double other = ground.surfaceOf(cellX + dx, cellZ + dz);
                    if (!(other > highest)) { // Also for walls
                        continue;
                    }
                    double toX = Math.max(0.0, Math.max(cellX + dx - x, x - cellX - dx - 1));
                    double toZ = Math.max(0.0, Math.max(cellZ + dz - z, z - cellZ - dz - 1));
                    double distance = Math.sqrt(toX * toX + toZ * toZ), away = distance - ledge, drop = other - own;
                    if (distance < TOUCHING) {
                        below = Math.max(below, other);
                    }
                    double width = Math.max(LEAST_WIDTH, slopeWidth * Math.min(1.0, Math.min(drop, DEEP / drop)));
                    if (away < width) {
                        highest = Math.max(highest, other - drop * Math.max(0.0, away) / width);
                    }
                }
            }
            height[k] = highest;
            top[k] = below;
        }

        /** @param next how many heights further the neighbour is */
        private void smooth(int next) {
            System.arraycopy(height, 0, smoothed, 0, height.length);
            for (int k = next; k < height.length - next; k++) {
                smoothed[k] = Math.max(top[k], 0.25 * (height[k - next] + 2.0 * height[k] + height[k + next]));
            }
            double[] rough = height;
            height = smoothed;
            smoothed = rough;
        }

        double heightAt(double px, double pz) {
            return interpolate(height, count, px, pz);
        }
    }

    private static double highestAround(GroundField ground, int cellX, int cellZ) {
        double highest = ground.lowest();
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                double other = ground.surfaceOf(cellX + dx, cellZ + dz);
                highest = other > highest ? other : highest;
            }
        }
        return highest;
    }
}
