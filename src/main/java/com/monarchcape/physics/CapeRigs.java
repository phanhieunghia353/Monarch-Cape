package com.monarchcape.physics;

/**
 * Rest shapes of the cape, sculpted by hand.
 *
 * Each rig is indexed as {@code [spine][joint]}, with spines running from the right shoulder to the left and joints
 * from the collar to the hem. A joint is {sideways, up, out of the back}, in blocks from the player's feet.
 */
final class CapeRigs {
    static final int SPINES = 5;
    static final int JOINTS = 5;

    /** In the air, filled by wind from the front. */
    static final float[][][] SKY = {
            {{-0.44f, 1.42f, 0.14f}, {-1.52f, 0.83f, 0.95f}, {-2.16f,  0.03f, 1.65f}, {-3.08f, -0.93f, 2.43f}, {-4.56f, -2.46f, 3.36f}},
            {{-0.22f, 1.43f, 0.15f}, {-0.75f, 1.05f, 1.20f}, {-0.99f,  0.36f, 2.01f}, {-1.27f, -1.49f, 3.10f}, {-2.24f, -3.54f, 3.67f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f, 0.93f, 0.81f}, { 0.00f, -0.03f, 2.35f}, { 0.00f, -2.04f, 3.40f}, { 0.00f, -4.32f, 3.39f}},
            {{ 0.22f, 1.43f, 0.15f}, { 0.75f, 1.05f, 1.20f}, { 0.99f,  0.36f, 2.01f}, { 1.27f, -1.49f, 3.10f}, { 2.24f, -3.54f, 3.67f}},
            {{ 0.44f, 1.42f, 0.14f}, { 1.52f, 0.83f, 0.95f}, { 2.16f,  0.03f, 1.65f}, { 3.08f, -0.93f, 2.43f}, { 4.56f, -2.46f, 3.36f}}
    };

    /** In the air without wind. */
    static final float[][][] SKY_CALM = {
            {{-0.44f, 1.42f, 0.14f}, {-0.68f, 0.55f, 0.32f}, {-1.05f, -0.75f, 0.52f}, {-1.55f, -2.25f, 0.72f}, {-2.15f, -3.85f, 0.92f}},
            {{-0.22f, 1.43f, 0.15f}, {-0.35f, 0.52f, 0.36f}, {-0.54f, -0.85f, 0.58f}, {-0.78f, -2.55f, 0.80f}, {-1.08f, -4.45f, 1.02f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f, 0.50f, 0.38f}, { 0.00f, -0.92f, 0.62f}, { 0.00f, -2.75f, 0.86f}, { 0.00f, -4.85f, 1.08f}},
            {{ 0.22f, 1.43f, 0.15f}, { 0.35f, 0.52f, 0.36f}, { 0.54f, -0.85f, 0.58f}, { 0.78f, -2.55f, 0.80f}, { 1.08f, -4.45f, 1.02f}},
            {{ 0.44f, 1.42f, 0.14f}, { 0.68f, 0.55f, 0.32f}, { 1.05f, -0.75f, 0.52f}, { 1.55f, -2.25f, 0.72f}, { 2.15f, -3.85f, 0.92f}}
    };

    /** In the air with wind from behind: the cape passes under the feet. */
    static final float[][][] SKY_FORWARD = {
            {{-0.44f, 1.42f, 0.14f}, {-0.76f, 1.04f, -0.24f}, {-1.55f,  0.55f, -1.45f}, {-2.55f, -0.35f, -2.75f}, {-4.08f, -1.55f, -4.12f}},
            {{-0.22f, 1.43f, 0.15f}, {-0.82f, 0.55f, -0.15f}, {-1.12f, -0.22f, -1.40f}, {-1.26f, -1.30f, -3.27f}, {-2.01f, -3.29f, -4.98f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f,-0.29f,  0.42f}, { 0.00f, -1.39f, -0.50f}, { 0.00f, -2.32f, -2.36f}, { 0.00f, -3.52f, -5.37f}},
            {{ 0.22f, 1.43f, 0.15f}, { 0.82f, 0.55f, -0.15f}, { 1.12f, -0.22f, -1.40f}, { 1.26f, -1.30f, -3.27f}, { 2.01f, -3.29f, -4.98f}},
            {{ 0.44f, 1.42f, 0.14f}, { 0.76f, 1.04f, -0.24f}, { 1.55f,  0.55f, -1.45f}, { 2.55f, -0.35f, -2.75f}, { 4.08f, -1.55f, -4.12f}}
    };

    /** On the ground, trailing behind. */
    static final float[][][] GROUND = {
            {{-0.42f, 1.42f, 0.14f}, {-0.57f, 0.58f, 0.27f}, {-1.01f, 0.04f, 2.04f}, {-1.13f, 0.04f, 3.68f}, {-1.43f, 0.04f, 6.61f}},
            {{-0.21f, 1.43f, 0.15f}, {-0.31f, 0.50f, 0.39f}, {-0.42f, 0.12f, 1.80f}, {-0.61f, 0.04f, 4.35f}, {-0.77f, 0.04f, 7.80f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f, 0.55f, 0.36f}, { 0.00f, 0.09f, 1.95f}, { 0.00f, 0.04f, 4.73f}, { 0.00f, 0.04f, 8.40f}},
            {{ 0.21f, 1.43f, 0.15f}, { 0.31f, 0.50f, 0.39f}, { 0.42f, 0.12f, 1.80f}, { 0.61f, 0.04f, 4.35f}, { 0.77f, 0.04f, 7.80f}},
            {{ 0.42f, 1.42f, 0.14f}, { 0.57f, 0.58f, 0.27f}, { 1.01f, 0.04f, 2.04f}, { 1.13f, 0.04f, 3.68f}, { 1.43f, 0.04f, 6.61f}}
    };

    /** Falling fast: the cape streams above the head. */
    static final float[][][] FREEFALL = {
            {{-0.44f, 1.42f, 0.14f}, {-0.95f, 2.35f, 0.45f}, {-1.55f, 3.55f, 0.78f}, {-2.15f, 4.85f, 1.05f}, {-2.75f, 6.15f, 1.30f}},
            {{-0.22f, 1.43f, 0.15f}, {-0.48f, 2.45f, 0.52f}, {-0.78f, 3.72f, 0.88f}, {-1.08f, 5.10f, 1.18f}, {-1.38f, 6.50f, 1.45f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f, 2.50f, 0.56f}, { 0.00f, 3.82f, 0.94f}, { 0.00f, 5.25f, 1.24f}, { 0.00f, 6.75f, 1.52f}},
            {{ 0.22f, 1.43f, 0.15f}, { 0.48f, 2.45f, 0.52f}, { 0.78f, 3.72f, 0.88f}, { 1.08f, 5.10f, 1.18f}, { 1.38f, 6.50f, 1.45f}},
            {{ 0.44f, 1.42f, 0.14f}, { 0.95f, 2.35f, 0.45f}, { 1.55f, 3.55f, 0.78f}, { 2.15f, 4.85f, 1.05f}, { 2.75f, 6.15f, 1.30f}}
    };

    /**
     * Falling fast with the cape under the feet. Not sculpted but derived: the soles hold the middle, the air lifts the
     * rest past the player.
     */
    static final float[][][] SLING = {
            {{-0.44f, 1.42f, 0.14f}, {-1.00f,  0.95f,  0.32f}, {-1.50f,  1.55f, -0.20f}, {-2.30f, 3.30f, -1.05f}, {-2.90f, 5.40f, -1.60f}},
            {{-0.22f, 1.43f, 0.15f}, {-0.52f,  0.02f,  0.40f}, {-0.58f, -0.02f, -0.46f}, {-1.15f, 1.75f, -1.55f}, {-1.45f, 4.30f, -2.30f}},
            {{ 0.00f, 1.44f, 0.15f}, { 0.00f, -0.08f,  0.42f}, { 0.00f, -0.10f, -0.52f}, { 0.00f, 1.35f, -1.75f}, { 0.00f, 3.90f, -2.60f}},
            {{ 0.22f, 1.43f, 0.15f}, { 0.52f,  0.02f,  0.40f}, { 0.58f, -0.02f, -0.46f}, { 1.15f, 1.75f, -1.55f}, { 1.45f, 4.30f, -2.30f}},
            {{ 0.44f, 1.42f, 0.14f}, { 1.00f,  0.95f,  0.32f}, { 1.50f,  1.55f, -0.20f}, { 2.30f, 3.30f, -1.05f}, { 2.90f, 5.40f, -1.60f}}
    };

    private static final float[][][][] ALL = {SKY, SKY_CALM, SKY_FORWARD, GROUND, FREEFALL};
    /** Links near the collar are short, and holding them to that would make the cape stiff in fast turns. */
    private static final float SHORTEST_LIMIT = 2.1f;

    /** Distance behind the player at which the train gets to the ground. */
    private static final float HEELS = 0.4f;

    private CapeRigs() {}

    /**
     * Distance behind the player of a joint of the train. A shorter cape hangs down their back just as far from the heels, and only
     * what lies on the ground beyond them is shorter. Any closer, the feet would tread on it all the time.
     */
    static float behind(float[] joint, float scaleLength) {
        float back = joint[2];
        return scaleLength >= 1f ? back * scaleLength : Math.min(back, HEELS) + Math.max(0f, back - HEELS) * scaleLength;
    }

    /** Greatest distance between a joint and the one above it in any rig, for a cape of a given size. */
    static float longestLink(int joint, float scaleWidth, float scaleLength) {
        float longest = SHORTEST_LIMIT * scaleLength;
        for (float[][][] rig : ALL) {
            for (float[][] spine : rig) {
                float[] a = spine[joint - 1], b = spine[joint];
                longest = Math.max(longest, (float) Math.hypot(Math.hypot(scaleWidth * (a[0] - b[0]), scaleLength * (a[1] - b[1])), scaleLength * (a[2] - b[2])));
            }
        }
        return longest;
    }
}
