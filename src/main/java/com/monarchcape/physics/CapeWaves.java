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

    private final CapeSimulation surface;
    private final TerrainCollider terrain;
    private final TrainDetail detail;
    private final float[] offsets = new float[NODE_COUNT];
    private float time;

    CapeWaves(CapeSimulation surface, TerrainCollider terrain, TrainDetail detail) {
        this.surface = surface;
        this.terrain = terrain;
        this.detail = detail;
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
        float k1 = cfg.waveFrequency * Mth.TWO_PI, k2 = k1 * 0.72f;
        float amplitude = cfg.waveAmplitude * (0.25f + strength * 0.75f);
        for (int r = 1; r < ROWS; r++) {
            float v = (float) r / (ROWS - 1);
            float foldDepth = cfg.pleatDepth * (float) Math.sin(Math.min(1.0, v * 1.3) * Math.PI * 0.5) * (0.025f + v * 0.068f);
            for (int c = 0; c < COLS; c++) {
                int i = idx(c, r);
                float u = ((float) c / (COLS - 1)) - 0.5f;

                // Cloth lying on the ground barely moves
                float clearance = Math.max(0f, ry[i] - terrain.heightAt(rx[i], rz[i]));
                float freedom = Mth.clamp(0.05f + clearance * 2.0f, 0.05f, 1.0f);
                float envelope = (float) Math.pow(v, 1.35) * freedom * amplitude;

                float fold = Mth.cos(u * Mth.PI * 14.0f) * foldDepth;
                fold += detail.gathering[r] * GATHER_DEPTH * gatheredFold(u, v);
                fold += detail.slack[r] * SLACK_DEPTH * sag(u, v);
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
        for (int pass = 0; pass < FLATTENING_PASSES; pass++) {
            for (int r = 1; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    int i = idx(c, r);
                    if (c < COLS - 1) {
                        flatten(i, i + 1);
                    }
                    if (r < ROWS - 1) {
                        flatten(i, i + COLS);
                    }
                }
            }
        }
    }

    private void flatten(int a, int b) {
        float x = surface.rx[b] - surface.rx[a], y = surface.ry[b] - surface.ry[a], z = surface.rz[b] - surface.rz[a];
        float distance = Mth.sqrt(x * x + y * y + z * z);
        // Where the cloth is bent, its normals run together on one side and leave less room there
        float left = distance + (offsets[b] * alongNormal(b, x, y, z) - offsets[a] * alongNormal(a, x, y, z)) / Math.max(1.0e-4f, distance);
        if (left < TIGHTEST_CELL * distance) {
            float keep = (1f - TIGHTEST_CELL) * distance / Math.max(1.0e-4f, distance - left);
            offsets[a] *= keep;
            offsets[b] *= keep;
        }
        float step = offsets[b] - offsets[a], steepest = STEEPEST_WAVE * distance;
        if (Math.abs(step) > steepest) {
            float excess = 0.5f * (step - Math.signum(step) * steepest);
            offsets[a] += excess;
            offsets[b] -= excess;
        }
    }

    private float alongNormal(int i, float x, float y, float z) {
        return surface.nx[i] * x + surface.ny[i] * y + surface.nz[i] * z;
    }
}
