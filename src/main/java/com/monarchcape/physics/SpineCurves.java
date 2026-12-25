package com.monarchcape.physics;

import org.joml.Vector3f;

import static com.monarchcape.physics.CapeRigs.SPINES;
import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.ROWS;

/** Smooth curves across the cape, one for each row, through the points where the spines cross it. */
final class SpineCurves {
    /** For each column the piece of the curve it is on, and how far along that it is, with its square and cube. */
    private static final int[] PIECE = new int[COLS];
    private static final float[] T = new float[COLS], T2 = new float[COLS], T3 = new float[COLS];

    static {
        for (int c = 0; c < COLS; c++) {
            float position = Math.min((float) c / (COLS - 1) * (SPINES - 1), SPINES - 1.0001f);
            PIECE[c] = (int) position;
            T[c] = position - PIECE[c];
            T2[c] = T[c] * T[c];
            T3[c] = T2[c] * T[c];
        }
    }

    private final Vector3f[] crossings = ClothMath.newPoints(SPINES);

    /**
     * Works out a row of the surface through a grid of joints.
     *
     * @param spines joints of each spine, from the collar to the hem
     * @param xs     where to put the row, from its first vertex on
     */
    void layRow(Vector3f[][] spines, int row, float[] xs, float[] ys, float[] zs, int first) {
        for (int s = 0; s < SPINES; s++) {
            ClothMath.interpolate(spines[s], (float) row / (ROWS - 1), crossings[s]);
        }
        for (int c = 0; c < COLS; ) {
            int piece = PIECE[c];
            Vector3f a = crossings[Math.max(0, piece - 1)], b = crossings[piece];
            Vector3f d = crossings[piece + 1], e = crossings[Math.min(SPINES - 1, piece + 2)];
            int end = c;
            while (end < COLS && PIECE[end] == piece) {
                end++;
            }
            layPiece(xs, first, c, end, a.x, b.x, d.x, e.x);
            layPiece(ys, first, c, end, a.y, b.y, d.y, e.y);
            layPiece(zs, first, c, end, a.z, b.z, d.z, e.z);
            c = end;
        }
    }

    private static void layPiece(float[] out, int first, int from, int to, float p0, float p1, float p2, float p3) {
        float constant = 2f * p1, linear = -p0 + p2, square = 2f * p0 - 5f * p1 + 4f * p2 - p3, cube = -p0 + 3f * p1 - 3f * p2 + p3;
        for (int c = from; c < to; c++) {
            out[first + c] = 0.5f * (constant + linear * T[c] + square * T2[c] + cube * T3[c]);
        }
    }
}
