package com.monarchcape.physics;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.COUNT;

/**
 * Remembers where vertices were when contact had nothing to do with them. Contact takes several turns in every step, and
 * after the first most of the cloth stays where it is, so there is nothing to check again.
 */
final class UnmovedCloth {
    private final ClothGrid grid;
    private final float[] x = new float[COUNT], y = new float[COUNT], z = new float[COUNT];

    UnmovedCloth(ClothGrid grid) {
        this.grid = grid;
    }

    void forgetAll() {
        Arrays.fill(x, Float.NaN);
    }

    void remember(int i) {
        x[i] = grid.x[i];
        y[i] = grid.y[i];
        z[i] = grid.z[i];
    }

    void forget(int i) {
        x[i] = Float.NaN;
    }

    /** Whether a vertex is still exactly where it was remembered. */
    boolean isThere(int i) {
        return grid.x[i] == x[i] && grid.y[i] == y[i] && grid.z[i] == z[i];
    }
}
