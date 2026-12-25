package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.Arrays;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;
import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.NODE_COUNT;
import static com.monarchcape.physics.CapeSimulation.ROWS;
import static com.monarchcape.physics.ClothMath.distance;

/**
 * How large the cape really is: every piece of thread as long as in the sculpted shape that needs most of it.
 *
 * Cloth can hang loose, but it does not tear, and tension spreads along a thread. So where a shape would stretch one cell, the
 * cloth beyond it is drawn closer instead. Only a cape that is pulled out as a whole, in fast flight, gets longer, and then
 * evenly.
 */
final class ClothSize {
    /** How much longer than its cloth a piece of thread can be, across the cape, and along it compared with the whole column. */
    private static final float GIVE_ACROSS = 1.1f;
    private static final float GIVE_ALONG = 1.3f;
    /** How much neighbouring columns can be shifted against each other, for each block between them. */
    private static final float MOST_SLANT = 0.4f;
    /** The least part of its length that is left of a piece. The rest of what a thread is drawn in spreads to those after it. */
    private static final float LEAST_LEFT = 0.4f;
    private static final float[][][][] SHAPES = {CapeRigs.GROUND, CapeRigs.SKY, CapeRigs.SKY_CALM, CapeRigs.SKY_FORWARD, CapeRigs.FREEFALL};

    /** Length of the thread from each vertex to the next column and to the next row. */
    private final float[] across = new float[NODE_COUNT], along = new float[NODE_COUNT];
    /** Length of every column from the collar to the hem. */
    private final float[] total = new float[COLS];
    /** The most that a thread can measure at present. */
    final float[] widest = new float[NODE_COUNT], longest = new float[NODE_COUNT];
    private float scaleWidth, scaleLength;

    private final SpineCurves curves = new SpineCurves();
    private final Vector3f[][] joints = ClothMath.newPoints(SPINES, JOINTS);
    /** How far each vertex is beyond where its thread reaches. */
    private final float[] excess = new float[NODE_COUNT];
    private final float[] x = new float[NODE_COUNT], y = new float[NODE_COUNT], z = new float[NODE_COUNT];

    void measure(MonarchCapeConfig cfg) {
        if (cfg.scaleWidth == scaleWidth && cfg.scaleLength == scaleLength) {
            return;
        }
        scaleWidth = cfg.scaleWidth;
        scaleLength = cfg.scaleLength;
        Arrays.fill(across, 0f);
        Arrays.fill(along, 0f);
        Arrays.fill(total, 0f);
        for (float[][][] shape : SHAPES) {
            measure(shape);
        }
        for (int i = 0; i < NODE_COUNT; i++) {
            total[i % COLS] += along[i];
            widest[i] = GIVE_ACROSS * across[i];
        }
    }

    private void measure(float[][][] shape) {
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                float[] joint = shape[s][j];
                joints[s][j].set(joint[0] * scaleWidth, joint[1] * scaleLength, joint[2] * scaleLength);
            }
        }
        for (int r = 0; r < ROWS; r++) {
            curves.layRow(joints, r, x, y, z, r * COLS);
        }
        for (int i = 0; i < NODE_COUNT; i++) {
            across[i] = Math.max(across[i], distance(x, y, z, i, ClothGrid.right(i)));
            along[i] = Math.max(along[i], distance(x, y, z, i, ClothGrid.down(i)));
        }
    }

    /** Draws a shape together where it would stretch the cloth. Every vertex stays on the line through its column or row. */
    void fit(float[] rx, float[] ry, float[] rz) {
        for (int r = 1; r < ROWS; r++) {
            int middle = r * COLS + COLS / 2;
            fitHalfRow(middle, 1, middle, rx, ry, rz);
            fitHalfRow(middle, -1, middle - 1, rx, ry, rz);
        }
        boolean fits = true;
        for (int c = 0; c < COLS; c++) {
            stretchEvenly(c, rx, ry, rz);
            fits &= measureExcess(c, COLS, ROWS - 1, c, longest, rx, ry, rz);
        }
        if (fits) {
            return;
        }
        takeNeighboursAlong(rx, ry, rz);
        for (int c = 0; c < COLS; c++) {
            drawIn(c, COLS, ROWS - 1, rx, ry, rz);
        }
    }

    /** @param piece where the longest length of the first piece of thread is stored */
    private void fitHalfRow(int middle, int next, int piece, float[] rx, float[] ry, float[] rz) {
        if (!measureExcess(middle, next, COLS / 2, piece, widest, rx, ry, rz)) {
            drawIn(middle, next, COLS / 2, rx, ry, rz);
        }
    }

    /** A column that is longer than its cloth from end to end is under tension everywhere, not in one place. */
    private void stretchEvenly(int c, float[] rx, float[] ry, float[] rz) {
        float length = 0f;
        for (int i = c; i < NODE_COUNT - COLS; i += COLS) {
            length += distance(rx, ry, rz, i, i + COLS);
        }
        float stretch = GIVE_ALONG * Math.max(1f, length / total[c]);
        for (int i = c; i < NODE_COUNT; i += COLS) {
            longest[i] = stretch * along[i];
        }
    }

    /**
     * Works out how far each vertex of a thread has to move along it, towards its first one, until no piece is too long.
     *
     * @param next  how many vertices further the next one of the thread is
     * @param count number of pieces
     * @return whether none has to move
     */
    private boolean measureExcess(int first, int next, int count, int piece, float[] most, float[] rx, float[] ry, float[] rz) {
        float at = 0f, drawn = 0f;
        boolean fits = true;
        excess[first] = 0f;
        for (int k = 1; k <= count; k++) {
            int i = first + k * next;
            at += distance(rx, ry, rz, i - next, i);
            drawn = Math.min(at, drawn + most[piece + (k - 1) * next]);
            excess[i] = at - drawn;
            fits &= excess[i] == 0f;
        }
        return fits;
    }

    /** The columns are woven together. One that is drawn in takes those beside it along, or the rows would get crooked. */
    private void takeNeighboursAlong(float[] rx, float[] ry, float[] rz) {
        for (int r = 1; r < ROWS; r++) {
            for (int i = r * COLS + 1; i < (r + 1) * COLS; i++) {
                excess[i] = Math.max(excess[i], excess[i - 1] - MOST_SLANT * distance(rx, ry, rz, i, i - 1));
            }
            for (int i = (r + 1) * COLS - 2; i >= r * COLS; i--) {
                excess[i] = Math.max(excess[i], excess[i + 1] - MOST_SLANT * distance(rx, ry, rz, i, i + 1));
            }
        }
    }

    /** Moves the vertices of a thread along it by their excess. */
    private void drawIn(int first, int next, int count, float[] rx, float[] ry, float[] rz) {
        for (int k = 0; k <= count; k++) {
            int i = first + k * next;
            x[k] = rx[i];
            y[k] = ry[i];
            z[k] = rz[i];
        }
        float at = 0f, drawn = 0f;
        int on = 0; // The piece of the old thread that a vertex gets to, with its start and length
        float start = 0f, length = distance(x, y, z, 0, 1);
        for (int k = 1; k <= count; k++) {
            int i = first + k * next;
            float piece = distance(x, y, z, k - 1, k);
            at += piece;
            drawn = Math.max(drawn + LEAST_LEFT * piece, at - excess[i]);
            while (on < k - 1 && start + length < drawn) {
                start += length;
                on++;
                length = distance(x, y, z, on, on + 1);
            }
            float t = Mth.clamp((drawn - start) / Math.max(1.0e-6f, length), 0f, 1f);
            rx[i] = Mth.lerp(t, x[on], x[on + 1]);
            ry[i] = Mth.lerp(t, y[on], y[on + 1]);
            rz[i] = Mth.lerp(t, z[on], z[on + 1]);
        }
    }
}
