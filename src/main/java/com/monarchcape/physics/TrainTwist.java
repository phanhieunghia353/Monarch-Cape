package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.TrainLinks.EPSILON;
import static com.monarchcape.physics.TrainLinks.LINKS;

/**
 * Turns a cape over that lies with its inner side up. The twist spreads from the shoulders to the hem like along a ribbon,
 * easily in the wind and where the cape is pulled. The cape is broad and heavy, though, and the air holds it back: no part
 * turns over faster than it can fall.
 */
final class TrainTwist {
    /** How easily a twist spreads along the cape, in links squared: per second at rest and in a strong wind, per block of pull. */
    private static final float AT_REST = 6f;
    private static final float IN_WIND = 240f;
    private static final float PER_BLOCK = 40f;
    /** Radians per link that cloth can be twisted before it pushes back. */
    private static final float TIGHTEST_TWIST = 0.3f;
    /** Radians per second. */
    private static final float FASTEST_TURN = 3f;
    private static final float FALLING_OVER = 2f;
    /** Angle below which the weight of a side takes it down. */
    private static final float TIPPING_OVER = 100f * Mth.DEG_TO_RAD;
    private static final float INERTIA = 6f;

    private final TrainLinks links;
    /** How far each link still has to turn over, from pi to 0. */
    private final float[] left = new float[LINKS + 1];
    private final float[] speed = new float[LINKS + 1];
    private final float[] wanted = new float[LINKS + 1];
    private final float[] lower = new float[LINKS + 1];

    TrainTwist(TrainLinks links) {
        this.links = links;
    }

    void reset() {
        Arrays.fill(left, 0f);
        Arrays.fill(speed, 0f);
    }

    boolean isTurning() {
        return left[LINKS] > 0f;
    }

    /** Angle left to turn between two nodes. */
    float leftAt(int i, float t) {
        return Mth.lerp(t, left[i], left[i + 1]);
    }

    /** From now on the links count as lying with the outer side up. How far each still is from that is kept here, so nothing moves yet. */
    void start() {
        float[] heading = links.heading;
        int first = links.firstUnder;
        for (int i = first; i <= LINKS; i++) {
            links.under[i] = false;
            heading[i] -= links.besideSign * Mth.PI;
            left[i] = Mth.PI;
        }
        for (int i = 1; i < first; i++) { // Down the back, the cape already turns by a part with every link
            heading[i] = heading[0] + (heading[first] - heading[0]) * i / first;
            left[i] = Mth.PI * i / first;
        }
        for (int i = 1; i <= LINKS; i++) {
            links.bend[i] = heading[i] - heading[i - 1];
        }
        links.firstUnder = LINKS + 1;
        links.beside = false;
    }

    /** @param carried 0 to 1, how much the air carries the cloth */
    void step(float carried, float dt) {
        if (!isTurning()) {
            return;
        }
        spread(carried, dt);
        float gathering = easing(INERTIA, dt), farthest = 0f;
        for (int i = 1; i <= LINKS; i++) {
            // Once a side stands upright its own weight takes it down, and a strong wind presses it flat
            float tipped = left[i] < TIPPING_OVER ? Mth.sin(Math.min(left[i], Mth.HALF_PI)) + 0.15f : 0f;
            float aim = Mth.clamp((wanted[i] - left[i]) / Math.max(EPSILON, dt) - FALLING_OVER * tipped, -FASTEST_TURN, 0f);
            speed[i] += (aim - speed[i]) * gathering;
            left[i] = Math.max(0f, left[i] + speed[i] * dt);
            farthest = Math.max(farthest, left[i]);
        }
        if (farthest < 0.02f) {
            reset();
        }
    }

    /** Every link settles between its neighbours. Solved for all of them at once, from the shoulders down and back up. */
    private void spread(float carried, float dt) {
        lower[0] = wanted[0] = 0f;
        for (int i = 1; i <= LINKS; i++) {
            float moved = Mth.sqrt(Mth.square(links.x[i] - links.lastX[i]) + Mth.square(links.z[i] - links.lastZ[i]));
            float tight = Math.max(0f, Math.abs(left[i] - left[i - 1]) / TIGHTEST_TWIST - 1f);
            float loose = AT_REST * (1f + 20f * tight) * dt + IN_WIND * links.airborne[i] * carried * dt + PER_BLOCK * moved;
            float below = i < LINKS ? loose : 0f;
            float scale = 1f / (1f + loose + below - loose * lower[i - 1]);
            lower[i] = below * scale;
            wanted[i] = (left[i] + loose * wanted[i - 1]) * scale;
        }
        for (int i = LINKS - 1; i >= 1; i--) {
            wanted[i] += lower[i] * wanted[i + 1];
        }
    }
}
