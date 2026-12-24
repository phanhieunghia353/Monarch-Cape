package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;

/** Keeps layers of the cape on the side of each other that they were on before the step. */
final class LayerContact {
    private static final float LAYER = 0.055f;
    private static final float REACH = 0.17f;
    /** Cloth closer together than this, measured along the cloth, cannot be folded onto itself. */
    private static final float SMALLEST_FOLD = 0.45f;
    private static final float CELL = 0.25f;
    private static final int TABLE = 4096;

    private final ClothGrid grid;
    private final float[] x, y, z, nx, ny, nz;
    /** Vertices in each cell of space, as linked lists. */
    private final int[] first = new int[TABLE];
    private final int[] next = new int[COUNT];
    /** Part of the cape that is in each cell. */
    private final int[] topRow = new int[TABLE], lowRow = new int[TABLE], leftCol = new int[TABLE], rightCol = new int[TABLE];
    private final float[] pushX = new float[COUNT], pushY = new float[COUNT], pushZ = new float[COUNT];
    private final int[] pushes = new int[COUNT];
    /** Half of the vertices look for other layers in every step, the rest in the next. */
    private boolean oddStep;

    LayerContact(ClothGrid grid) {
        this.grid = grid;
        x = grid.x;
        y = grid.y;
        z = grid.z;
        nx = grid.nx;
        ny = grid.ny;
        nz = grid.nz;
    }

    /**
     * @param across length of the thread from each vertex to the next column
     * @param along  the same to the next row
     */
    void keepApart(float[] across, float[] along) {
        Arrays.fill(pushX, 0f);
        Arrays.fill(pushY, 0f);
        Arrays.fill(pushZ, 0f);
        Arrays.fill(pushes, 0);
        sortIntoCells();
        oddStep = !oddStep;
        for (int i = ClothGrid.BELOW_SHOULDERS + (oddStep ? 1 : 0); i < COUNT; i += 2) {
            float rowLength = along[Math.min(i, COUNT - COLS - 1)], colLength = across[i % COLS == COLS - 1 ? i - 1 : i];
            pushAwayFromOthers(i, rowLength, colLength);
        }
        spreadPushes();
    }

    private void sortIntoCells() {
        Arrays.fill(first, -1);
        for (int i = ClothGrid.BELOW_SHOULDERS; i < COUNT; i++) {
            int row = i / COLS, col = i % COLS;
            int cell = cell(Mth.floor(x[i] / CELL), Mth.floor(y[i] / CELL), Mth.floor(z[i] / CELL));
            if (first[cell] < 0) {
                topRow[cell] = lowRow[cell] = row;
                leftCol[cell] = rightCol[cell] = col;
            } else { // The rows only go up
                lowRow[cell] = row;
                leftCol[cell] = Math.min(leftCol[cell], col);
                rightCol[cell] = Math.max(rightCol[cell], col);
            }
            next[i] = first[cell];
            first[cell] = i;
        }
    }

    private static int cell(int cx, int cy, int cz) {
        return (cx * 73856093 ^ cy * 19349663 ^ cz * 83492791) & TABLE - 1;
    }

    private void pushAwayFromOthers(int i, float rowLength, float colLength) {
        int cx = Mth.floor(x[i] / CELL), cy = Mth.floor(y[i] / CELL), cz = Mth.floor(z[i] / CELL);
        int row = i / COLS, col = i % COLS;
        for (int k = 0; k < 27; k++) {
            int cell = cell(cx + k % 3 - 1, cy + k / 3 % 3 - 1, cz + k / 9 - 1);
            if (first[cell] < 0) {
                continue;
            }
            // Mostly there is nothing but the cloth right around this vertex
            int rows = Math.max(Math.abs(topRow[cell] - row), Math.abs(lowRow[cell] - row));
            int cols = Math.max(Math.abs(leftCol[cell] - col), Math.abs(rightCol[cell] - col));
            if (rows * rowLength + cols * colLength < SMALLEST_FOLD) {
                continue;
            }
            for (int j = first[cell]; j >= 0; j = next[j]) {
                float dx = x[i] - x[j], dy = y[i] - y[j], dz = z[i] - z[j];
                if (dx * dx + dy * dy + dz * dz < (REACH + LAYER) * (REACH + LAYER)
                        && Math.abs(j / COLS - row) * rowLength + Math.abs(j % COLS - col) * colLength >= SMALLEST_FOLD) {
                    pushApart(i, j, dx, dy, dz);
                }
            }
        }
    }

    private void pushApart(int i, int j, float dx, float dy, float dz) {
        float square = dx * dx + dy * dy + dz * dz;
        float over = dx * nx[j] + dy * ny[j] + dz * nz[j];
        if (square - over * over > REACH * REACH) {
            return;
        }
        float ox = grid.fromX[i] - grid.fromX[j], oy = grid.fromY[i] - grid.fromY[j], oz = grid.fromZ[i] - grid.fromZ[j];
        float overBefore = ox * grid.fromNx[j] + oy * grid.fromNy[j] + oz * grid.fromNz[j];
        float side = Math.signum(overBefore == 0f ? over : overBefore);
        float missing = LAYER - over * side;
        if (missing <= 0f) {
            return;
        }
        float push = 0.5f * Math.min(missing, LAYER) * side;
        push(i, nx[j] * push, ny[j] * push, nz[j] * push);
        push(j, -nx[j] * push, -ny[j] * push, -nz[j] * push);
    }

    private void push(int i, float dx, float dy, float dz) {
        pushX[i] += dx;
        pushY[i] += dy;
        pushZ[i] += dz;
        pushes[i]++;
    }

    /** Spreads the pushes over the cloth around them. Every vertex on its own would leave it crumpled. */
    private void spreadPushes() {
        for (int i = 0; i < COUNT; i++) {
            float share = pushes[i] == 0 ? 0f : 1f / pushes[i];
            pushX[i] *= share;
            pushY[i] *= share;
            pushZ[i] *= share;
        }
        for (int i = COLS; i < COUNT; i++) {
            x[i] += 0.4f * pushX[i] + 0.15f * ClothGrid.sumOfNeighbours(pushX, i);
            y[i] += 0.4f * pushY[i] + 0.15f * ClothGrid.sumOfNeighbours(pushY, i);
            z[i] += 0.4f * pushZ[i] + 0.15f * ClothGrid.sumOfNeighbours(pushZ, i);
        }
    }
}
