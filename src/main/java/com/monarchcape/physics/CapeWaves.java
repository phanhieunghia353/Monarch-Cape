package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;

import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.NODE_COUNT;
import static com.monarchcape.physics.CapeSimulation.ROWS;
import static com.monarchcape.physics.CapeSimulation.idx;
import static com.monarchcape.physics.ClothMath.smooth;

/** Folds from the shoulders to the hem and waves that travel along them. Moves the surface along its normals. */
final class CapeWaves {
    /** Height of the folds where the cloth is squeezed together. */
    private static final float GATHER_DEPTH = 0.16f;
    /** Height of the humps in spare cloth. */
    private static final float SLACK_DEPTH = 0.42f;
    private static final int FLATTENING_PASSES = 4;
    private static final float TIGHTEST_CELL = 0.35f;
    private static final float STEEPEST_WAVE = 0.6f;
    /** Strength of the air from which on the cape is never quite still. Without any wind it hangs without waves. */
    private static final float LIGHT_BREEZE = 0.3f;

    /** The folds of every vertex at full height. They stay in their place on the cape. */
    private static final float[] GATHERED_FOLDS = new float[NODE_COUNT], SAGS = new float[NODE_COUNT];

    static {
        for (int i = 0; i < NODE_COUNT; i++) {
            float u = acrossCape(i % COLS), v = (float) (i / COLS) / (ROWS - 1);
            GATHERED_FOLDS[i] = gatheredFold(u, v);
            SAGS[i] = sag(u, v);
        }
    }

    private final CapeSimulation surface;
    private final TerrainCollider terrain;
    private final TrainDetail detail;
    private final float[] offsets = new float[NODE_COUNT];
    /** From each vertex to the next one across and along the cape. */
    private final Gaps across = new Gaps(1), along = new Gaps(COLS);
    private float time;

    CapeWaves(CapeSimulation surface, TerrainCollider terrain, TrainDetail detail) {
        this.surface = surface;
        this.terrain = terrain;
        this.detail = detail;
    }

    /** Position of a column, from -0.5 to 0.5. */
    private static float acrossCape(int col) {
        return ((float) col / (COLS - 1)) - 0.5f;
    }

    void advance(float seconds) {
        time += seconds;
    }

    /**
     * @param strength  how strongly the air moves the cape, 1 for 100% wind
     * @param skyBlend  0 on the ground to 1 in the air
     * @param underFeet for each row, 0 to 1, how flat it is close to the feet of the player
     */
    void add(MonarchCapeConfig cfg, HeavyWind.Seen wind, float strength, float skyBlend, float[] underFeet) {
        float[] rx = surface.rx, ry = surface.ry, rz = surface.rz;
        // On a smaller cape folds and waves are closer together, so they are lower. On a larger one they lie farther apart
        float foldHeight = Math.min(1f, cfg.scaleWidth), waveHeight = Math.min(foldHeight, cfg.scaleLength);
        float k1 = cfg.waveFrequency * Mth.TWO_PI, k2 = k1 * 0.72f;
        float amplitude = waveHeight * cfg.waveAmplitude * (0.25f * ClothMath.smooth(strength / LIGHT_BREEZE) + strength * 0.75f);
        for (int r = 1; r < ROWS; r++) {
            float v = (float) r / (ROWS - 1);
            float foldDepth = foldHeight * cfg.pleatDepth * (float) Math.sin(Math.min(1.0, v * 1.3) * Math.PI * 0.5) * (0.025f + v * 0.068f);
            float reaching = (float) Math.pow(v, 1.35);
            for (int c = 0; c < COLS; c++) {
                int i = idx(c, r);
                float u = acrossCape(c);

                // Cloth lying on the ground barely moves
                float clearance = Math.max(0f, ry[i] - terrain.drapedHeightAt(rx[i], rz[i]));
                float freedom = Mth.clamp(0.05f + clearance * 2.0f, 0.05f, 1.0f);
                float envelope = reaching * freedom * amplitude;

                float fold = Mth.cos(u * Mth.PI * 14.0f) * foldDepth;
                fold += detail.gathering[r] * foldHeight * GATHER_DEPTH * GATHERED_FOLDS[i];
                fold += detail.slack[r] * waveHeight * SLACK_DEPTH * SAGS[i];
                float w1 = Mth.sin(v * k1 - time * 4.4f + Math.abs(u) * 2.4f) * 0.24f;
                float w2 = Mth.cos(v * k2 - time * 3.1f - u * 3.2f) * 0.13f;
                float offset = fold + (w1 + w2) * envelope;
                if (underFeet[r] > 0.01f) { // Flat between the feet and the ground or the air
                    float fromFeet = Mth.sqrt(rx[i] * rx[i] + ry[i] * ry[i] + rz[i] * rz[i]);
                    offset *= Mth.lerp(underFeet[r], 1f, Mth.clamp((fromFeet - 0.5f) / 1.0f, 0f, 1f));
                }
                offsets[i] = offset * Mth.lerp(skyBlend, detail.smoothness[i], 1f);
            }
        }
        calmInSideWind(wind, skyBlend);
        flattenWhereTight();
        for (int i = COLS; i < NODE_COUNT; i++) {
            rx[i] += surface.nx[i] * offsets[i];
            ry[i] += surface.ny[i] * offsets[i];
            rz[i] += surface.nz[i] * offsets[i];
        }
    }

    /** Folds of bunched up cloth, 0 to 1. They wander and vary in height, or they would look like grooves. */
    private static float gatheredFold(float u, float v) {
        float wide = 0.5f + 0.5f * Mth.sin(u * 15.0f + 2.2f * Mth.sin(v * 9.0f + u * 4.0f));
        float narrow = 0.5f + 0.5f * Mth.sin(u * 37.0f - v * 13.0f);
        float height = 0.6f + 0.4f * Mth.sin(u * 8.0f + v * 21.0f);
        return (0.75f * wide + 0.25f * narrow) * height;
    }

    /** Humps and hollows across the cape, 0 to 1, where there is more cloth than distance to cover. */
    private static float sag(float u, float v) {
        float wide = 0.5f + 0.5f * Mth.sin(v * 46.0f + 1.6f * Mth.sin(u * 5.0f + 0.7f) + 2.5f * u);
        float uneven = 0.55f + 0.45f * Mth.sin(u * 9.0f + v * 17.0f);
        return wide * uneven;
    }

    /** Wind from the side folds the upper half of the cape together, and there is no room for waves between the layers. */
    private void calmInSideWind(HeavyWind.Seen wind, float skyBlend) {
        float folded = skyBlend * Math.abs(wind.side()) * smooth(wind.power() - 0.5f);
        for (int i = COLS; i < NODE_COUNT; i++) {
            float v = (float) (i / COLS) / (ROWS - 1);
            offsets[i] *= 1f - 0.8f * folded * smooth((0.9f - v) / 0.5f);
        }
    }

    /**
     * Lowers waves and folds where the cloth is squeezed together, just enough that no cell gets pushed over the one next
     * to it. Such a cell would show its inner side, as a dark streak.
     */
    private void flattenWhereTight() {
        across.measure(surface);
        along.measure(surface);
        boolean changed = true;
        for (int pass = 0; pass < FLATTENING_PASSES && changed; pass++) {
            changed = false;
            for (int i = COLS; i < NODE_COUNT; i++) {
                if (i % COLS < COLS - 1) {
                    changed |= flatten(i, across);
                }
                if (i < NODE_COUNT - COLS) {
                    changed |= flatten(i, along);
                }
            }
        }
    }

    /** @return whether there was anything to lower */
    private boolean flatten(int a, Gaps gaps) {
        int b = a + gaps.next;
        float room = gaps.room[a];
        float step = offsets[b] - offsets[a], steepest = STEEPEST_WAVE * room;
        boolean steep = Math.abs(step) > steepest;
        if (steep) {
            float excess = 0.5f * (step - Math.signum(step) * steepest);
            offsets[a] += excess;
            offsets[b] -= excess;
        }
        // Where the cloth is bent or twisted, its normals lead the two vertices different ways. Only drawing them apart does no harm
        float from = offsets[a], to = offsets[b];
        float apart = Math.max(0f, to * gaps.leaningNext[a] - from * gaps.leaning[a]);
        float shift = from * from + to * to - 2f * from * to * gaps.alike[a] - apart * apart;
        float most = (1f - TIGHTEST_CELL) * room;
        boolean tight = shift > most * most;
        if (tight) {
            float keep = most / Mth.sqrt(shift);
            offsets[a] *= keep;
            offsets[b] *= keep;
        }
        return tight || steep;
    }

    /**
     * How much room there is between neighbouring vertices, how far the normal of each leans that way and how much both normals
     * are alike. Lowering waves does not change it.
     */
    private static final class Gaps {
        final int next;
        final float[] room = new float[NODE_COUNT], alike = new float[NODE_COUNT];
        final float[] leaning = new float[NODE_COUNT], leaningNext = new float[NODE_COUNT];

        /** @param next how many vertices further the neighbour is */
        Gaps(int next) {
            this.next = next;
        }

        /** In a skewed cell the threads are closer together than their vertices. */
        void measure(CapeSimulation surface) {
            float[] rx = surface.rx, ry = surface.ry, rz = surface.rz, nx = surface.nx, ny = surface.ny, nz = surface.nz;
            for (int a = COLS; a < NODE_COUNT - next; a++) {
                int b = a + next;
                int before = next == 1 ? ClothGrid.up(a) : ClothGrid.left(a), after = next == 1 ? ClothGrid.down(a) : ClothGrid.right(a);
                float x = rx[b] - rx[a], y = ry[b] - ry[a], z = rz[b] - rz[a];
                float distance = Math.max(1.0e-4f, Mth.sqrt(x * x + y * y + z * z));
                float u = rx[after] - rx[before], v = ry[after] - ry[before], w = rz[after] - rz[before];
                float skew = (x * u + y * v + z * w) / distance, square = Math.max(1.0e-8f, u * u + v * v + w * w);
                room[a] = distance * Mth.sqrt(Math.max(0f, 1f - skew * skew / square));
                leaning[a] = (nx[a] * x + ny[a] * y + nz[a] * z) / distance;
                leaningNext[a] = (nx[b] * x + ny[b] * y + nz[b] * z) / distance;
                alike[a] = nx[a] * nx[b] + ny[a] * ny[b] + nz[a] * nz[b];
            }
        }
    }
}
