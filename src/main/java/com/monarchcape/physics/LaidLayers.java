package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.NODE_COUNT;
import static com.monarchcape.physics.CapeSimulation.ROWS;
import static com.monarchcape.physics.ClothMath.distance;
import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.ClothMath.smooth;

/**
 * Where the shape of the cape lies on itself, one layer lies on top of the other with all its folds. The hem comes to rest
 * first, so what is closer to the collar lies on what is beyond it.
 */
final class LaidLayers {
    /** Distance between two layers. */
    private static final float GAP = 0.06f;
    /** Distance along the cloth from which on it counts as another layer. */
    private static final float NEXT_LAYER = 0.9f;
    /** Cloth deeper below another part than this does not lie on it but hangs or is folded some other way. */
    private static final float DEEPEST = 0.35f;
    /** Height that raised cloth loses per block next to the layer it lies on. */
    private static final float SLOPE = 0.4f;
    /** Slope up to which cloth can carry another layer. */
    private static final float STEEPEST = 0.5f;
    private static final float RISING_RATE = 8f;
    /** Smaller changes in height than this are ignored. The heights below come in steps, and cloth at rest would follow them. */
    private static final float STILL = 0.03f;
    /** Heights are kept in a grid that repeats after a distance greater than the cape is long. */
    private static final int SIZE = 256, MASK = SIZE - 1;
    private static final float PER_BLOCK = 6f;
    /** Points of every cell of the mesh that are put into the grid. */
    private static final int SAMPLES_ACROSS = 2, SAMPLES_ALONG = 4;

    private final float[] highest = new float[SIZE * SIZE];
    /** How far each vertex is raised. */
    private final float[] raised = new float[NODE_COUNT], wanted = new float[NODE_COUNT];

    void reset() {
        Arrays.fill(raised, 0f);
    }

    /** @param rowLength length of the cloth from one row to the next */
    void stack(float[] rx, float[] ry, float[] rz, float rowLength, float dt) {
        Arrays.fill(highest, Float.NEGATIVE_INFINITY);
        int apart = Math.max(2, Mth.ceil(NEXT_LAYER / rowLength));
        float rising = easing(RISING_RATE, dt);
        for (int r = ROWS - 1; r > ClothGrid.ROWS_ON_SHOULDERS; r--) {
            if (r + apart < ROWS - 1) {
                addCells(r + apart, rx, ry, rz);
            }
            layRow(r, rx, ry, rz, rising);
        }
    }

    private void layRow(int row, float[] rx, float[] ry, float[] rz, float rising) {
        int first = row * COLS;
        float free = CapeSimulation.belowCollar(row - ClothGrid.ROWS_ON_SHOULDERS); // Next to the shoulders the cape hangs from them
        for (int i = first; i < first + COLS; i++) {
            float missing = below(rx[i], rz[i]) + GAP - ry[i];
            wanted[i] = missing <= 0f ? 0f : missing * (1f - smooth(missing / DEEPEST - 1f));
            int beyond = i + COLS;
            if (beyond < NODE_COUNT) {
                wanted[i] = Math.max(wanted[i], raised[beyond] - SLOPE * distance(rx, ry, rz, i, beyond));
            }
        }
        for (int i = first + 1; i < first + COLS; i++) {
            wanted[i] = Math.max(wanted[i], wanted[i - 1] - SLOPE * distance(rx, ry, rz, i, i - 1));
        }
        for (int i = first + COLS - 2; i >= first; i--) {
            wanted[i] = Math.max(wanted[i], wanted[i + 1] - SLOPE * distance(rx, ry, rz, i, i + 1));
        }
        for (int i = first; i < first + COLS; i++) {
            float change = free * wanted[i] - raised[i];
            raised[i] += rising * Math.signum(change) * Math.max(0f, Math.abs(change) - STILL);
            ry[i] += raised[i];
        }
    }

    /** Puts the cells between a row and the next one into the grid. */
    private void addCells(int row, float[] rx, float[] ry, float[] rz) {
        for (int c = 0; c < COLS - 1; c++) {
            int a = row * COLS + c, b = a + 1, d = a + COLS, e = d + 1;
            float steep = tooSteep(rx, ry, rz, a, d) + tooSteep(rx, ry, rz, b, e);
            for (int k = 0; k < SAMPLES_ALONG; k++) {
                float t = (float) k / SAMPLES_ALONG;
                float leftX = Mth.lerp(t, rx[a], rx[d]), leftY = Mth.lerp(t, ry[a], ry[d]), leftZ = Mth.lerp(t, rz[a], rz[d]);
                float rightX = Mth.lerp(t, rx[b], rx[e]), rightY = Mth.lerp(t, ry[b], ry[e]), rightZ = Mth.lerp(t, rz[b], rz[e]);
                for (int m = 0; m < SAMPLES_ACROSS; m++) {
                    float u = (float) m / SAMPLES_ACROSS;
                    int at = cellAt(Mth.floor(Mth.lerp(u, leftX, rightX) * PER_BLOCK), Mth.floor(Mth.lerp(u, leftZ, rightZ) * PER_BLOCK));
                    highest[at] = Math.max(highest[at], Mth.lerp(u, leftY, rightY) - steep);
                }
            }
        }
    }

    /** Nothing lies on cloth that hangs, so the steeper it is the lower it counts. */
    private static float tooSteep(float[] rx, float[] ry, float[] rz, int a, int b) {
        float along = Mth.sqrt(Mth.square(rx[a] - rx[b]) + Mth.square(rz[a] - rz[b]));
        return Math.max(0f, Math.abs(ry[a] - ry[b]) - STEEPEST * along);
    }

    /** Height of the layers below a point, or negative infinity. */
    private float below(float x, float z) {
        int cellX = Mth.floor(x * PER_BLOCK), cellZ = Mth.floor(z * PER_BLOCK);
        float top = Float.NEGATIVE_INFINITY;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                top = Math.max(top, highest[cellAt(cellX + dx, cellZ + dz)]);
            }
        }
        return top;
    }

    private static int cellAt(int cellX, int cellZ) {
        return (cellZ & MASK) * SIZE + (cellX & MASK);
    }
}
