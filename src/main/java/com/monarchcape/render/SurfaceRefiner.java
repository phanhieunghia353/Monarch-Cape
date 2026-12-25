package com.monarchcape.render;

import com.monarchcape.physics.CapeAnimator;

/**
 * Splits every cell of the cape into smaller ones that lie on a smooth curve through the vertices, so that neither its
 * outline nor its shading shows the cells of the simulation.
 */
final class SurfaceRefiner {
    private static final int COLS = CapeAnimator.COLS;
    private static final int ROWS = CapeAnimator.ROWS;
    private static final int MOST_DETAIL = 3;
    private static final SurfaceRefiner[] BY_DETAIL = new SurfaceRefiner[MOST_DETAIL + 1];

    /** Parts of a cell along each side, and how many vertices that makes. */
    final int detail, cols, rows;
    /** Weights of four neighbouring vertices for every place between the middle two. */
    private final float[][] weights;
    /** The surface refined across the cape, but not along it yet. */
    private final float[] halfDone;

    private SurfaceRefiner(int detail) {
        this.detail = detail;
        cols = (COLS - 1) * detail + 1;
        rows = (ROWS - 1) * detail + 1;
        halfDone = new float[ROWS * cols];
        weights = new float[detail][];
        for (int k = 0; k < detail; k++) {
            weights[k] = catmullRom((float) k / detail);
        }
    }

    /** @param detail parts of a cell along each side */
    static SurfaceRefiner of(int detail) {
        if (BY_DETAIL[detail] == null) {
            BY_DETAIL[detail] = new SurfaceRefiner(detail);
        }
        return BY_DETAIL[detail];
    }

    private static float[] catmullRom(float t) {
        float t2 = t * t, t3 = t2 * t;
        return new float[]{0.5f * (-t + 2f * t2 - t3), 0.5f * (2f - 5f * t2 + 3f * t3), 0.5f * (t + 4f * t2 - 3f * t3), 0.5f * (t3 - t2)};
    }

    /** Follows a smooth curve through the values at the vertices. */
    void smooth(float[] values, float[] out) {
        for (int r = 0; r < ROWS; r++) {
            refineRow(values, r * COLS, r * cols);
        }
        for (int r = 0; r < ROWS - 1; r++) {
            int from = r * cols, to = r * detail * cols;
            System.arraycopy(halfDone, from, out, to, cols);
            for (int k = 1; k < detail; k++) {
                blendRows(from, r > 0, r < ROWS - 2, weights[k], out, to + k * cols);
            }
        }
        System.arraycopy(halfDone, (ROWS - 1) * cols, out, (rows - 1) * cols, cols);
    }

    private void refineRow(float[] values, int from, int to) {
        for (int c = 0; c < COLS - 1; c++) {
            float b = values[from + c], d = values[from + c + 1];
            // Beyond the edges the cape goes on straight
            float a = c > 0 ? values[from + c - 1] : 2f * b - d;
            float e = c < COLS - 2 ? values[from + c + 2] : 2f * d - b;
            halfDone[to + c * detail] = b;
            for (int k = 1; k < detail; k++) {
                float[] w = weights[k];
                halfDone[to + c * detail + k] = w[0] * a + w[1] * b + w[2] * d + w[3] * e;
            }
        }
        halfDone[to + cols - 1] = values[from + COLS - 1];
    }

    private void blendRows(int row, boolean hasAbove, boolean hasBelow, float[] w, float[] out, int to) {
        float a = w[0], b = w[1], d = w[2], e = w[3];
        int above = row - cols, next = row + cols, below = row + 2 * cols;
        if (!hasAbove) { // Goes on straight, as in refineRow
            above = row;
            b += a;
            d -= a;
        }
        if (!hasBelow) {
            below = next;
            d += e;
            b -= e;
        }
        float[] from = halfDone;
        for (int c = 0; c < cols; c++) {
            out[to + c] = a * from[above + c] + b * from[row + c] + d * from[next + c] + e * from[below + c];
        }
    }

    /** Raises values that are lower than others given at the vertices, with straight lines in between. */
    void keepAbove(float[] lowest, float[] out) {
        for (int row = 0; row < rows; row++) {
            int r = Math.min(row / detail, ROWS - 2);
            float down = (float) row / detail - r;
            for (int c = 0; c < COLS; c++) {
                int i = r * COLS + c;
                halfDone[c] = lowest[i] + (lowest[i + COLS] - lowest[i]) * down;
            }
            for (int col = 0; col < cols; col++) {
                int c = Math.min(col / detail, COLS - 2);
                float across = (float) col / detail - c;
                int i = row * cols + col;
                out[i] = Math.max(out[i], halfDone[c] + (halfDone[c + 1] - halfDone[c]) * across);
            }
        }
    }

    /** The vertices of the free edge: down one side, along the hem and up the other. */
    int[] rim() {
        int[] rim = new int[2 * (rows - 1) + cols];
        int k = 0;
        for (int r = 0; r < rows; r++) {
            rim[k++] = r * cols;
        }
        for (int c = 1; c < cols; c++) {
            rim[k++] = (rows - 1) * cols + c;
        }
        for (int r = rows - 2; r >= 0; r--) {
            rim[k++] = r * cols + cols - 1;
        }
        return rim;
    }
}
