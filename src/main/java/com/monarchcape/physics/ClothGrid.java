package com.monarchcape.physics;

import net.minecraft.util.Mth;

/**
 * The vertices of the cloth, row by row from the collar: where they are, where they were before the current step, and
 * the shape that pulls at them. {@link CapeCloth} moves them, the contact classes stop them.
 */
final class ClothGrid {
    static final int COLS = CapeSimulation.COLS;
    static final int ROWS = CapeSimulation.ROWS;
    static final int COUNT = CapeSimulation.NODE_COUNT;
    /** Rows next to the collar that lie on the shoulders. */
    static final int ROWS_ON_SHOULDERS = 3;
    static final int BELOW_SHOULDERS = COLS * ROWS_ON_SHOULDERS;

    final float[] x = new float[COUNT], y = new float[COUNT], z = new float[COUNT];
    final float[] fromX = new float[COUNT], fromY = new float[COUNT], fromZ = new float[COUNT];
    final float[] nx = new float[COUNT], ny = new float[COUNT], nz = new float[COUNT];
    final float[] fromNx = new float[COUNT], fromNy = new float[COUNT], fromNz = new float[COUNT];
    /** The shape after this frame and after the one before. */
    final float[] shapeX = new float[COUNT], shapeY = new float[COUNT], shapeZ = new float[COUNT];
    final float[] lastShapeX = new float[COUNT], lastShapeY = new float[COUNT], lastShapeZ = new float[COUNT];

    void translate(float dx, float dy, float dz) {
        for (int i = 0; i < COUNT; i++) {
            x[i] += dx;
            y[i] += dy;
            z[i] += dz;
            lastShapeX[i] += dx;
            lastShapeY[i] += dy;
            lastShapeZ[i] += dz;
        }
    }

    /** Starts a step. */
    void remember() {
        System.arraycopy(x, 0, fromX, 0, COUNT);
        System.arraycopy(y, 0, fromY, 0, COUNT);
        System.arraycopy(z, 0, fromZ, 0, COUNT);
        System.arraycopy(nx, 0, fromNx, 0, COUNT);
        System.arraycopy(ny, 0, fromNy, 0, COUNT);
        System.arraycopy(nz, 0, fromNz, 0, COUNT);
    }

    void rememberShape() {
        System.arraycopy(shapeX, 0, lastShapeX, 0, COUNT);
        System.arraycopy(shapeY, 0, lastShapeY, 0, COUNT);
        System.arraycopy(shapeZ, 0, lastShapeZ, 0, COUNT);
    }

    /** Puts the cloth right where its shape is. */
    void settle() {
        System.arraycopy(shapeX, 0, x, 0, COUNT);
        System.arraycopy(shapeY, 0, y, 0, COUNT);
        System.arraycopy(shapeZ, 0, z, 0, COUNT);
        rememberShape();
        updateNormals();
    }

    /** Moves a vertex, unless it is pinned to the collar. */
    void shift(int i, float dx, float dy, float dz) {
        if (i >= COLS) {
            x[i] += dx;
            y[i] += dy;
            z[i] += dz;
        }
    }

    void updateNormals() {
        for (int i = 0; i < COUNT; i++) {
            int left = left(i), right = right(i), up = up(i), down = down(i);
            float ux = x[right] - x[left], uy = y[right] - y[left], uz = z[right] - z[left];
            float wx = x[down] - x[up], wy = y[down] - y[up], wz = z[down] - z[up];
            float a = uy * wz - uz * wy, b = uz * wx - ux * wz, c = ux * wy - uy * wx;
            float size = Mth.sqrt(a * a + b * b + c * c);
            if (size > 1.0e-9f) {
                nx[i] = a / size;
                ny[i] = b / size;
                nz[i] = c / size;
            }
        }
    }

    /** Distance between two vertices of the shape. */
    float shapeDistance(int a, int b) {
        return Mth.sqrt(Mth.square(shapeX[a] - shapeX[b]) + Mth.square(shapeY[a] - shapeY[b]) + Mth.square(shapeZ[a] - shapeZ[b]));
    }

    // Neighbours of a vertex, or the vertex itself at the edge

    static int left(int i) {
        return i % COLS > 0 ? i - 1 : i;
    }

    static int right(int i) {
        return i % COLS < COLS - 1 ? i + 1 : i;
    }

    static int up(int i) {
        return i >= COLS ? i - COLS : i;
    }

    static int down(int i) {
        return i < COUNT - COLS ? i + COLS : i;
    }

    static float sumOfNeighbours(float[] values, int i) {
        return values[left(i)] + values[right(i)] + values[up(i)] + values[down(i)];
    }
}
