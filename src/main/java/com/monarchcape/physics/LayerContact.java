package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;
import static com.monarchcape.physics.ClothGrid.ROWS;

/**
 * Keeps layers of the cape on the side of each other that they are on. When they do get through each other, squeezed between
 * the player and a post for example, nothing on the spot tells which side is the right one. But the line along which two
 * layers cross gets shorter in one direction only, towards an edge of the cape, so they slide that way until they are free
 * (intersection contour minimization, Volino and Magnenat-Thalmann 2006).
 */
final class LayerContact {
    private static final float LAYER = 0.055f;
    /** Layers this close can touch before the next search. */
    private static final float NEAR = 0.08f;
    /** A vertex this far behind a layer has not just passed through it. */
    private static final float DEEPEST = 2f * LAYER;
    /** Cloth closer together than this, measured along the cloth, cannot be folded onto itself. */
    private static final float SMALLEST_FOLD = 0.45f;
    private static final int FEWEST_CELLS_IN_FOLD = 3;
    /** Blocks that two crossing layers slide apart in one go, and how short the line has to get for less than half of that. */
    private static final float SLIDE = 0.03f;
    private static final float CLEAR_DIRECTION = 0.5f;
    /** Sine of the angle between a thread and a layer below which they count as parallel. */
    private static final float PARALLEL = 0.1f;
    private static final int SPREADING = 2;

    private final ClothGrid grid;
    private final float[] x, y, z;
    private final CloseCells close = new CloseCells();
    private boolean searched;
    /** Length of the thread from each vertex to the next column and to the next row. */
    private float[] across, along;
    private float[] pushX = new float[COUNT], pushY = new float[COUNT], pushZ = new float[COUNT], spare = new float[COUNT];
    private final float[] pushes = new float[COUNT];
    private boolean touched;
    /** Vertices next to a line along which layers cross, now and at the end of the last step. */
    private boolean[] crossed = new boolean[COUNT], wasCrossed = new boolean[COUNT];

    LayerContact(ClothGrid grid) {
        this.grid = grid;
        x = grid.x;
        y = grid.y;
        z = grid.z;
    }

    /** Looks for layers that are close to each other. Those that touch stay known, so every other step is enough. */
    void beginStep(float[] across, float[] along) {
        this.across = across;
        this.along = along;
        boolean[] old = wasCrossed;
        wasCrossed = crossed;
        crossed = old;
        searched = !searched;
        if (searched) {
            close.find(grid, across, along, NEAR, SMALLEST_FOLD);
        }
        keepApart();
    }

    void keepApart() {
        Arrays.fill(crossed, false);
        if (close.count == 0) {
            return;
        }
        Arrays.fill(pushX, 0f);
        Arrays.fill(pushY, 0f);
        Arrays.fill(pushZ, 0f);
        Arrays.fill(pushes, 0f);
        int touching = 0;
        for (int k = 0; k < close.count; k++) {
            int a = close.first[k], b = close.second[k];
            touched = false;
            keepOffCell(a, b);
            keepOffCell(b, a);
            if (touched) {
                close.first[touching] = a;
                close.second[touching++] = b;
            }
        }
        close.count = touching;
        if (touching > 0) {
            spreadPushes();
        }
    }

    private void keepOffCell(int cell, int other) {
        keepOff(cell, other, other + 1, other + COLS);
        keepOff(cell, other + COLS + 1, other + COLS, other + 1);
    }

    /** Keeps a cell off one triangle of another cell. Threads and vertices at its far sides are up to the next cells, if there are any. */
    private void keepOff(int cell, int p, int q, int r) {
        float ux = x[q] - x[p], uy = y[q] - y[p], uz = z[q] - z[p], vx = x[r] - x[p], vy = y[r] - y[p], vz = z[r] - z[p];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        float area = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (area < 1.0e-7f) {
            return;
        }
        nx /= area;
        ny /= area;
        nz /= area;
        int right = cell + 1, below = cell + COLS, corner = below + 1;
        float height = nx * x[p] + ny * y[p] + nz * z[p];
        float over = nx * x[cell] + ny * y[cell] + nz * z[cell] - height, overRight = nx * x[right] + ny * y[right] + nz * z[right] - height;
        float overBelow = nx * x[below] + ny * y[below] + nz * z[below] - height, overCorner = nx * x[corner] + ny * y[corner] + nz * z[corner] - height;
        if (Math.min(Math.min(over, overRight), Math.min(overBelow, overCorner)) > DEEPEST
                || Math.max(Math.max(over, overRight), Math.max(overBelow, overCorner)) < -DEEPEST) {
            return;
        }
        boolean lastCol = cell % COLS == COLS - 2, lastRow = cell / COLS == ROWS - 2;
        slideOut(cell, right, over, overRight, p, q, r, nx, ny, nz, area);
        slideOut(cell, below, over, overBelow, p, q, r, nx, ny, nz, area);
        separate(cell, over, p, q, r, nx, ny, nz, area);
        if (lastCol) {
            slideOut(right, corner, overRight, overCorner, p, q, r, nx, ny, nz, area);
            separate(right, overRight, p, q, r, nx, ny, nz, area);
        }
        if (lastRow) {
            slideOut(below, corner, overBelow, overCorner, p, q, r, nx, ny, nz, area);
            separate(below, overBelow, p, q, r, nx, ny, nz, area);
        }
        if (lastCol && lastRow) {
            separate(corner, overCorner, p, q, r, nx, ny, nz, area);
        }
    }

    /**
     * Moves a thread that goes through a triangle in the direction in which the line gets shorter along which the layers cross.
     *
     * @param overA how far the start of the thread is above the triangle
     * @param nx    normal of the triangle
     * @param area  twice its area
     */
    private void slideOut(int a, int b, float overA, float overB, int p, int q, int r, float nx, float ny, float nz, float area) {
        if (overA * overB >= 0f) {
            return;
        }
        float t = overA / (overA - overB), ex = x[b] - x[a], ey = y[b] - y[a], ez = z[b] - z[a];
        float px = x[a] + ex * t - x[p], py = y[a] + ey * t - y[p], pz = z[a] + ez * t - z[p];
        float shareQ = shareOf(p, r, px, py, pz, nx, ny, nz) / area, shareR = -shareOf(p, q, px, py, pz, nx, ny, nz) / area;
        if (shareQ < 0f || shareR < 0f || shareQ + shareR > 1f) {
            return;
        }
        crossed[a] = crossed[b] = crossed[p] = crossed[q] = crossed[r] = true;
        // Follow the line into the cells on both sides of the thread. In the middle of flat cloth the two cancel out
        boolean alongRow = b == a + 1;
        int next = alongRow ? COLS : 1, place = alongRow ? a / COLS : a % COLS, last = alongRow ? ROWS - 1 : COLS - 1;
        float dx = 0f, dy = 0f, dz = 0f;
        for (int side = place > 0 ? -next : next; side <= (place < last ? next : -next); side += 2 * next) {
            float wx = x[a + side] - x[a], wy = y[a + side] - y[a], wz = z[a + side] - z[a];
            float mx = ey * wz - ez * wy, my = ez * wx - ex * wz, mz = ex * wy - ey * wx;
            float lx = ny * mz - nz * my, ly = nz * mx - nx * mz, lz = nx * my - ny * mx;
            float inwards = lx * (my * ez - mz * ey) + ly * (mz * ex - mx * ez) + lz * (mx * ey - my * ex);
            float share = Math.copySign(1f / Math.max(1.0e-9f, Mth.sqrt(lx * lx + ly * ly + lz * lz)), inwards);
            dx += lx * share;
            dy += ly * share;
            dz += lz * share;
        }
        float length = Mth.sqrt(ex * ex + ey * ey + ez * ez), steep = (overB - overA) / length;
        float up = 2f * (ex * dx + ey * dy + ez * dz) / length * steep / (steep * steep + PARALLEL * PARALLEL);
        dx -= up * nx;
        dy -= up * ny;
        dz -= up * nz;
        float move = 0.5f * SLIDE / Mth.sqrt(dx * dx + dy * dy + dz * dz + CLEAR_DIRECTION * CLEAR_DIRECTION);
        dx *= move;
        dy *= move;
        dz *= move;
        push(a, 1f - t, dx, dy, dz);
        push(b, t, dx, dy, dz);
        pushTriangle(p, q, r, shareQ, shareR, -dx, -dy, -dz);
    }

    /** Twice the area that a place takes up next to one side of a triangle, given relative to the first corner of that side. */
    private float shareOf(int p, int r, float px, float py, float pz, float nx, float ny, float nz) {
        float vx = x[r] - x[p], vy = y[r] - y[p], vz = z[r] - z[p];
        return nx * (py * vz - pz * vy) + ny * (pz * vx - px * vz) + nz * (px * vy - py * vx);
    }

    /** Keeps a vertex as far away from a triangle as a layer is thick. */
    private void separate(int i, float over, int p, int q, int r, float nx, float ny, float nz, float area) {
        if (Math.abs(over) > DEEPEST || isJoined(i, p)) {
            return;
        }
        float px = x[i] - x[p], py = y[i] - y[p], pz = z[i] - z[p];
        float shareQ = shareOf(p, r, px, py, pz, nx, ny, nz) / area, shareR = -shareOf(p, q, px, py, pz, nx, ny, nz) / area;
        if (shareQ < 0f || shareR < 0f || shareQ + shareR > 1f) {
            return;
        }
        // Next to a crossing the side from before may be the wrong one
        boolean known = !(wasCrossed[i] || wasCrossed[p] || wasCrossed[q] || wasCrossed[r]);
        float side = (known ? overBefore(i, p, q, r, shareQ, shareR) : over) < 0f ? -1f : 1f;
        float missing = LAYER - over * side;
        if (missing > 0f) {
            float push = 0.5f * missing * side;
            push(i, 1f, nx * push, ny * push, nz * push);
            pushTriangle(p, q, r, shareQ, shareR, -nx * push, -ny * push, -nz * push);
        }
    }

    private boolean isJoined(int i, int j) {
        int rows = Math.abs(j / COLS - i / COLS), cols = Math.abs(j % COLS - i % COLS);
        float rowLength = along[Math.min(i, COUNT - COLS - 1)], colLength = across[i % COLS == COLS - 1 ? i - 1 : i];
        return rows + cols < FEWEST_CELLS_IN_FOLD || rows * rowLength + cols * colLength < SMALLEST_FOLD;
    }

    /** Positive if a vertex was above a triangle before the step. */
    private float overBefore(int i, int p, int q, int r, float shareQ, float shareR) {
        float[] fx = grid.fromX, fy = grid.fromY, fz = grid.fromZ;
        float ux = fx[q] - fx[p], uy = fy[q] - fy[p], uz = fz[q] - fz[p], vx = fx[r] - fx[p], vy = fy[r] - fy[p], vz = fz[r] - fz[p];
        float dx = fx[i] - fx[p] - ux * shareQ - vx * shareR, dy = fy[i] - fy[p] - uy * shareQ - vy * shareR, dz = fz[i] - fz[p] - uz * shareQ - vz * shareR;
        return dx * (uy * vz - uz * vy) + dy * (uz * vx - ux * vz) + dz * (ux * vy - uy * vx);
    }

    private void push(int i, float share, float dx, float dy, float dz) {
        touched = true;
        pushX[i] += dx * share;
        pushY[i] += dy * share;
        pushZ[i] += dz * share;
        pushes[i] += share;
    }

    private void pushTriangle(int p, int q, int r, float shareQ, float shareR, float dx, float dy, float dz) {
        push(p, 1f - shareQ - shareR, dx, dy, dz);
        push(q, shareQ, dx, dy, dz);
        push(r, shareR, dx, dy, dz);
    }

    /** Spreads the pushes over the cloth around them. Every vertex on its own would leave it crumpled. */
    private void spreadPushes() {
        for (int i = 0; i < COUNT; i++) {
            float share = 1f / Math.max(1f, pushes[i]);
            pushX[i] *= share;
            pushY[i] *= share;
            pushZ[i] *= share;
        }
        for (int k = 0; k < SPREADING; k++) {
            pushX = spread(pushX);
            pushY = spread(pushY);
            pushZ = spread(pushZ);
        }
        for (int i = COLS; i < COUNT; i++) {
            x[i] += pushX[i];
            y[i] += pushY[i];
            z[i] += pushZ[i];
        }
    }

    private float[] spread(float[] push) {
        float[] out = spare;
        for (int i = COLS; i < COUNT; i++) {
            out[i] = 0.4f * push[i] + 0.15f * ClothGrid.sumOfNeighbours(push, i);
        }
        spare = push;
        return out;
    }
}
