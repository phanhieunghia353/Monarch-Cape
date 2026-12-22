package com.monarchcape.physics;

/**
 * Evaluates a height or depth field over the whole cloth surface, not only at its vertices.
 *
 * The field is sampled at every vertex, edge midpoint and face centre. Each vertex then gets the highest value found on
 * any face it belongs to: if all corners of a face clear everything under that face, the face does too. Because it is
 * a maximum of continuous values it is itself continuous, which is what keeps the cloth from popping.
 */
final class FaceSampler {
    private static final int COLS = CapeSimulation.COLS;
    private static final int ROWS = CapeSimulation.ROWS;
    private static final int FINE_COLS = COLS * 2 - 1;
    private static final int FINE_ROWS = ROWS * 2 - 1;

    interface Field {
        float at(float a, float b);
    }

    private final float[] fine = new float[FINE_COLS];
    private final float[] rowMax = new float[FINE_ROWS * COLS];
    private final float[] result = new float[COLS * ROWS];

    /** The returned array is reused by the next call. Row 0 is pinned to the shoulders and gets no value. */
    float[] maxOverFaces(float[] a, float[] b, Field field) {
        for (int fr = 0; fr < FINE_ROWS; fr++) {
            if (fr < 2) { // The pinned collar must not pull the first free row
                for (int c = 0; c < COLS; c++) rowMax[fr * COLS + c] = Float.NEGATIVE_INFINITY;
                continue;
            }
            int r0 = (fr >> 1) * COLS, r1 = r0 + (fr & 1) * COLS;
            for (int fc = 0; fc < FINE_COLS; fc++) {
                int c0 = fc >> 1, c1 = c0 + (fc & 1);
                fine[fc] = field.at(
                        (a[r0 + c0] + a[r0 + c1] + a[r1 + c0] + a[r1 + c1]) * 0.25f,
                        (b[r0 + c0] + b[r0 + c1] + b[r1 + c0] + b[r1 + c1]) * 0.25f);
            }
            for (int c = 0; c < COLS; c++) {
                rowMax[fr * COLS + c] = windowMax(fine, c * 2, FINE_COLS);
            }
        }
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                float best = Float.NEGATIVE_INFINITY;
                for (int fr = Math.max(0, r * 2 - 2); fr <= Math.min(FINE_ROWS - 1, r * 2 + 2); fr++) {
                    best = Math.max(best, rowMax[fr * COLS + c]);
                }
                result[r * COLS + c] = best;
            }
        }
        return result;
    }

    private static float windowMax(float[] values, int centre, int length) {
        float best = Float.NEGATIVE_INFINITY;
        for (int i = Math.max(0, centre - 2); i <= Math.min(length - 1, centre + 2); i++) {
            best = Math.max(best, values[i]);
        }
        return best;
    }
}
