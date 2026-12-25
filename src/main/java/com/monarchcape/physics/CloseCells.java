package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.ROWS;

/**
 * Finds cells of the cape that are close to other cells of it. Boxes around larger and larger blocks of cells tell quickly
 * where there is nothing to look at.
 */
final class CloseCells {
    private static final int WIDE = COLS - 1, HIGH = ROWS - 1;
    private static final int LEVELS = 7;
    /**
     * What is kept for each block: the smallest x, y and z of its vertices and of their normals, the largest of each, and the
     * longest thread across and along the cape.
     */
    private static final int SIZE = 14, NORMAL = 3, LARGEST = 6, ACROSS = 12, ALONG = 13;
    /** Cloth has to turn by more than 60 degrees before it can touch itself close by. Normals are then this far apart. */
    private static final float SHARPEST_TURN = 1f;
    /** Up to so many cells, the ones at both ends and in the middle tell whether the cloth between them turns. */
    private static final int CELLS_IN_FOLD = 8;

    private final int[] wide = new int[LEVELS], high = new int[LEVELS];
    private final float[][] blocks = new float[LEVELS][];
    /** How close cells have to be, along each axis, and the length of cloth that it takes to fold it onto itself. */
    private float distance, fold;
    private float[] x, y, z;

    /** Pairs of cells, each given by its upper left vertex. */
    int[] first = new int[1024], second = new int[1024];
    int count;

    CloseCells() {
        for (int level = 0, w = WIDE, h = HIGH; level < LEVELS; level++, w = w + 1 >> 1, h = h + 1 >> 1) {
            wide[level] = w;
            high[level] = h;
            blocks[level] = new float[w * h * SIZE];
        }
    }

    /**
     * Finds all cells that are closer to each other than some distance, except where the cloth between them is too short and
     * too flat to be folded.
     *
     * @param across length of the thread from each vertex to the next column
     * @param along  the same to the next row
     */
    void find(ClothGrid grid, float[] across, float[] along, float distance, float fold) {
        this.distance = distance;
        this.fold = fold;
        x = grid.x;
        y = grid.y;
        z = grid.z;
        count = 0;
        surroundCells(x, 0);
        surroundCells(y, 1);
        surroundCells(z, 2);
        surroundCells(grid.nx, NORMAL);
        surroundCells(grid.ny, NORMAL + 1);
        surroundCells(grid.nz, NORMAL + 2);
        measureCells(across, along);
        for (int level = 1; level < LEVELS; level++) {
            joinBlocks(level);
        }
        findWithin(LEVELS - 1, 0, 0);
    }

    private void surroundCells(float[] p, int place) {
        float[] out = blocks[0];
        for (int r = 0; r < HIGH; r++) {
            for (int c = 0, i = r * COLS, k = r * WIDE * SIZE + place; c < WIDE; c++, i++, k += SIZE) {
                float a = p[i], b = p[i + 1], d = p[i + COLS], e = p[i + COLS + 1];
                out[k] = Math.min(Math.min(a, b), Math.min(d, e));
                out[k + LARGEST] = Math.max(Math.max(a, b), Math.max(d, e));
            }
        }
    }

    private void measureCells(float[] across, float[] along) {
        float[] out = blocks[0];
        for (int r = 0; r < HIGH; r++) {
            for (int c = 0, i = r * COLS, k = r * WIDE * SIZE; c < WIDE; c++, i++, k += SIZE) {
                out[k + ACROSS] = across[i];
                out[k + ALONG] = along[i];
            }
        }
    }

    private void joinBlocks(int level) {
        float[] in = blocks[level - 1], out = blocks[level];
        int w = wide[level - 1], h = high[level - 1];
        for (int r = 0, k = 0; r < high[level]; r++) {
            for (int c = 0; c < wide[level]; c++, k += SIZE) {
                int right = Math.min(2 * c + 1, w - 1), below = Math.min(2 * r + 1, h - 1);
                int a = (2 * r * w + 2 * c) * SIZE, b = (2 * r * w + right) * SIZE, d = (below * w + 2 * c) * SIZE, e = (below * w + right) * SIZE;
                for (int v = 0; v < LARGEST; v++) {
                    out[k + v] = Math.min(Math.min(in[a + v], in[b + v]), Math.min(in[d + v], in[e + v]));
                }
                for (int v = LARGEST; v < SIZE; v++) {
                    out[k + v] = Math.max(Math.max(in[a + v], in[b + v]), Math.max(in[d + v], in[e + v]));
                }
            }
        }
    }

    /** Looks for cells close to each other inside a single block. */
    private void findWithin(int level, int c, int r) {
        if (level == 0 || c >= wide[level] || r >= high[level] || isFlat(level, c, r, c, r)) {
            return;
        }
        for (int k = 0; k < 4; k++) {
            int left = 2 * c + (k & 1), top = 2 * r + (k >> 1);
            findWithin(level - 1, left, top);
            for (int l = k + 1; l < 4; l++) {
                findBetween(level - 1, left, top, 2 * c + (l & 1), 2 * r + (l >> 1));
            }
        }
    }

    private void findBetween(int level, int c, int r, int c2, int r2) {
        int w = wide[level], h = high[level];
        if (c >= w || c2 >= w || r >= h || r2 >= h) {
            return;
        }
        int cols = Math.abs(c - c2), rows = Math.abs(r - r2);
        if (level == 0 && cols <= 1 && rows <= 1) {
            return; // They share a vertex
        }
        float[] in = blocks[level];
        int a = (r * w + c) * SIZE, b = (r2 * w + c2) * SIZE;
        float room = lengthBetween(level, a, b, cols + 1 << level, rows + 1 << level) < fold ? 0f : distance; // What cannot be folded can only cross
        for (int axis = 0; axis < NORMAL; axis++) {
            if (in[a + axis] > in[b + axis + LARGEST] + room || in[b + axis] > in[a + axis + LARGEST] + room) {
                return;
            }
        }
        if (isFlat(level, c, r, c2, r2)) {
            return;
        }
        if (level == 0) {
            add(r * COLS + c, r2 * COLS + c2, room);
            return;
        }
        for (int k = 0; k < 4; k++) {
            for (int l = 0; l < 4; l++) {
                findBetween(level - 1, 2 * c + (k & 1), 2 * r + (k >> 1), 2 * c2 + (l & 1), 2 * r2 + (l >> 1));
            }
        }
    }

    /** Whether the cloth from one block to another is too short and too flat to touch itself. */
    private boolean isFlat(int level, int c, int r, int c2, int r2) {
        float[] in = blocks[level];
        int w = wide[level], a = (r * w + c) * SIZE, b = (r2 * w + c2) * SIZE, between = ((r + r2 >> 1) * w + (c + c2 >> 1)) * SIZE;
        int cols = Math.abs(c - c2) + 1 << level, rows = Math.abs(r - r2) + 1 << level;
        if (Math.max(cols, rows) > CELLS_IN_FOLD && lengthBetween(level, a, b, cols, rows) > fold) {
            return false;
        }
        float square = 0f;
        for (int v = NORMAL; v < LARGEST; v++) {
            float largest = Math.max(Math.max(in[a + v + LARGEST], in[b + v + LARGEST]), in[between + v + LARGEST]);
            square += Mth.square(largest - Math.min(Math.min(in[a + v], in[b + v]), in[between + v]));
        }
        return square < SHARPEST_TURN * SHARPEST_TURN;
    }

    /** Length of cloth from one corner to the opposite one of an area around two blocks. */
    private float lengthBetween(int level, int a, int b, int cols, int rows) {
        float[] in = blocks[level];
        return cols * Math.max(in[a + ACROSS], in[b + ACROSS]) + rows * Math.max(in[a + ALONG], in[b + ALONG]);
    }

    /** Whether there is room between two cells on the line from one to the other. Boxes around slanting cells overlap much earlier. */
    private boolean areApart(int a, int b, float room) {
        int a2 = a + COLS + 1, b2 = b + COLS + 1;
        float dx = x[b] + x[b2] - x[a] - x[a2], dy = y[b] + y[b2] - y[a] - y[a2], dz = z[b] + z[b2] - z[a] - z[a2];
        float furthest = Math.max(Math.max(along(a, dx, dy, dz), along(a + 1, dx, dy, dz)), Math.max(along(a + COLS, dx, dy, dz), along(a2, dx, dy, dz)));
        float closest = Math.min(Math.min(along(b, dx, dy, dz), along(b + 1, dx, dy, dz)), Math.min(along(b + COLS, dx, dy, dz), along(b2, dx, dy, dz)));
        float gap = closest - furthest;
        return gap > 0f && gap * gap > room * room * (dx * dx + dy * dy + dz * dz);
    }

    private float along(int i, float dx, float dy, float dz) {
        return x[i] * dx + y[i] * dy + z[i] * dz;
    }

    private void add(int a, int b, float room) {
        if (a < ClothGrid.BELOW_SHOULDERS || b < ClothGrid.BELOW_SHOULDERS || areApart(a, b, room)) {
            return;
        }
        if (count == first.length) {
            first = Arrays.copyOf(first, 2 * count);
            second = Arrays.copyOf(second, 2 * count);
        }
        first[count] = a;
        second[count++] = b;
    }
}
