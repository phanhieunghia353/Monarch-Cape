package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;
import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.ClothMath.smooth;
import static com.monarchcape.physics.TrainLinks.EPSILON;
import static com.monarchcape.physics.TrainLinks.LINKS;

/**
 * How wide the train is at each node. Cloth that is pulled along draws together into a long train, first next to the player
 * and then further and further out. Cloth that hangs in a strong wind opens up like in flight. Otherwise it stays as it is.
 */
final class TrainWidth {
    /** Distance the cape has to be pulled for each link until it is drawn together. It starts next to the player. */
    private static final float PULL_PER_LINK = 0.12f;
    /** Force of the wind, in weights of the cloth, from which cloth in the air opens up, and with which it opens fully. */
    private static final float OPENING_FORCE = 1.6f;
    private static final float WIDE_OPEN_FORCE = 3.2f;
    private static final float OPENING_RATE = 1.6f;
    private static final float CLOSING_RATE = 1f;
    private static final float GATHERING_RATE = 3f;
    /** A cape that leads around the player instead of straight away from their back cannot open. Turns in radians. */
    private static final float LEAST_WRAPPED = 35f * Mth.DEG_TO_RAD;
    private static final float WRAPPED = 80f * Mth.DEG_TO_RAD;
    /** Width that each side can gain or lose per block along the cape. */
    private static final float EDGE_SLOPE = 0.22f;
    /** Links over which the curvature is averaged. */
    private static final float LINKS_IN_TURN = 3f;
    private static final float LEAST_ROOM = 0.12f;
    private static final float WIDEST_SIDE = 2.5f;
    private static final float ROOM_RATE = 2f;
    private static final int RIGHT = 0;
    private static final int LEFT = 1;

    private final TrainLinks links;
    /** 0 for cloth drawn out long by walking, 1 for cloth spread out as wide as in the air. */
    private final float[] spread = new float[LINKS + 1];
    /** Width of the spread out cape at each node, as a multiple of the long one. */
    private final float[] widest = new float[LINKS + 1];
    /** Half the width without any turn or wall. */
    private final float[] half = new float[LINKS + 1];
    /** For each side, the part of the width that is left after a turn, 0 to 1, and the distance to the next wall. */
    private final float[][] taper = new float[2][LINKS + 1];
    private final float[][] room = new float[2][LINKS + 1];
    /** Sharpest angle between the cape and straight behind the player, up to each link. */
    private final float[] wrapped = new float[LINKS + 1];
    private final float[] squeezed = new float[LINKS + 1];
    private final float[] narrowed = new float[LINKS + 1];
    private float scaleWidth = 1f;

    TrainWidth(TrainLinks links) {
        this.links = links;
    }

    void reset() {
        Arrays.fill(spread, 0f);
        for (int side = RIGHT; side <= LEFT; side++) {
            Arrays.fill(taper[side], 1f);
            Arrays.fill(room[side], WIDEST_SIDE * scaleWidth);
        }
    }

    /** Works out how wide the spread out cape is: a cone from the shoulders to the hem of the flying one. */
    void measure(float scaleWidth) {
        this.scaleWidth = scaleWidth;
        for (int i = 0; i <= LINKS; i++) {
            int joint = links.jointBeyond(i);
            float open = Mth.lerp((float) i / LINKS, longWidth(0), widthOf(CapeRigs.SKY, JOINTS - 1));
            widest[i] = Math.max(1f, open / Mth.lerp(links.shareOfJoint(i, joint), longWidth(joint - 1), longWidth(joint)));
        }
    }

    private static float longWidth(int joint) {
        return widthOf(CapeRigs.GROUND, joint);
    }

    private static float widthOf(float[][][] rig, int joint) {
        return rig[SPINES - 1][joint][0] - rig[0][joint][0];
    }

    private float longWidthAt(int i) {
        return scaleWidth * acrossJoints(i, longWidth(jointBefore(i)), longWidth(jointBefore(i) + 1));
    }

    private int jointBefore(int i) {
        return Math.min(JOINTS - 2, (int) links.jointOf[i]);
    }

    private float acrossJoints(int i, float before, float after) {
        return Mth.lerp(links.jointOf[i] - jointBefore(i), before, after);
    }

    /**
     * Takes over how wide the cape is while it comes down.
     *
     * @param widths distance between both sides at each joint
     */
    void spreadLike(float[] widths) {
        for (int i = 1; i <= LINKS; i++) {
            float narrow = longWidthAt(i);
            float wide = acrossJoints(i, widths[jointBefore(i)], widths[jointBefore(i) + 1]) / narrow;
            spread[i] = Mth.clamp((wide - 1f) / Math.max(EPSILON, widest[i] - 1f), 0f, 1f);
        }
    }

    /**
     * @param settling 0 to 1, how much the cloth moves on the ground because the player turns or has just landed
     * @param walking  0 to 1, whether the player has walked lately
     * @param carried  0 to 1, how much the air carries the cloth
     */
    void step(HeavyWind wind, float settling, float walking, float carried, float dt) {
        float[] x = links.x, z = links.z, heading = links.heading;
        float open = smooth((wind.windForce() - OPENING_FORCE) / (WIDE_OPEN_FORCE - OPENING_FORCE));
        for (int i = 1; i <= LINKS; i++) { // What is gathered at a bend stays gathered beyond it
            wrapped[i] = Math.max(wrapped[i - 1], Math.abs(heading[i] - heading[0]));
        }
        for (int i = LINKS; i >= 1; i--) {
            float airborne = links.airborne[i];
            float toNext = Mth.sqrt(Mth.square(x[i - 1] - x[i]) + Mth.square(z[i - 1] - z[i]));
            float pulled = ((x[i] - links.lastX[i]) * (x[i - 1] - x[i]) + (z[i] - links.lastZ[i]) * (z[i - 1] - z[i])) / Math.max(EPSILON, toNext);
            float drawn = Math.max(0f, pulled) * Math.max(1f - airborne, walking);
            spread[i] += (Math.min(spread[i], spread[i - 1]) - spread[i]) * easing(1f / PULL_PER_LINK, drawn);

            float straight = 1f - smooth((wrapped[i] - LEAST_WRAPPED) / (WRAPPED - LEAST_WRAPPED));
            float downwind = Mth.clamp(2f * Mth.cos(wind.downwind() - heading[i] - links.reversal(i)) - 0.6f, 0f, 1f);
            float width = open * straight * downwind;
            spread[i] += Math.max(0f, width - spread[i]) * easing(OPENING_RATE * airborne, dt);
            // Hanging down it falls together, and led around the player it is squeezed at the bend
            float closing = Math.max(CLOSING_RATE * links.hanging[i], GATHERING_RATE * Math.max(airborne * carried, settling) * (1f - straight));
            spread[i] += Math.min(0f, width - spread[i]) * easing(closing, dt);
        }
    }

    /** How far each side gets before there is a wall. It opens again in its own time. */
    void findRoom(WallCollider walls, float playerX, float playerY, float playerZ, float dt) {
        float widestSide = WIDEST_SIDE * scaleWidth;
        for (int i = 0; i <= LINKS; i++) {
            float cos = Mth.cos(links.facing[i]), sin = Mth.sin(links.facing[i]);
            float fromX = links.x[i] - playerX, height = links.y[i] - playerY + GroundTrain.ABOVE_FLOOR, fromZ = links.z[i] - playerZ;
            for (int side = RIGHT; side <= LEFT; side++) {
                float sign = side == RIGHT ? -1f : 1f, free = widestSide;
                if (walls.present()) {
                    free = 0f;
                    while (free < widestSide && !walls.isInside(fromX + sign * cos * free, height, fromZ + sign * sin * free)) {
                        free += 0.08f;
                    }
                    free = Math.max(LEAST_ROOM, free - 0.12f);
                }
                room[side][i] = Math.min(free, room[side][i] + ROOM_RATE * dt);
            }
        }
    }

    /**
     * Cloth that is squeezed together on the inside of a turn does not jump back to its full width behind it. It opens at
     * a small angle, or as fast as the cape itself gets wider.
     */
    void taperEdges() {
        float slope = EDGE_SLOPE * links.linkLength;
        for (int i = 0; i <= LINKS; i++) {
            half[i] = 0.5f * longWidthAt(i) * at(i);
        }
        for (int side = RIGHT; side <= LEFT; side++) {
            for (int i = 0; i <= LINKS; i++) {
                float curvature = links.curvature(Math.min(i, LINKS - 1), i == LINKS ? 1f : 0f, LINKS_IN_TURN);
                squeezed[i] = Math.abs(squeeze(side == RIGHT ? -half[i] : half[i], curvature));
                float widening = i == 0 ? squeezed[i] : narrowed[i - 1] + Math.max(slope, half[i] - half[i - 1]);
                narrowed[i] = Math.min(Math.min(squeezed[i], widening), room[side][i]);
            }
            for (int i = LINKS - 1; i >= 0; i--) { // It does not get narrower all of a sudden either
                narrowed[i] = Math.min(narrowed[i], narrowed[i + 1] + slope);
            }
            for (int i = 0; i <= LINKS; i++) {
                taper[side][i] = narrowed[i] / Math.max(EPSILON, squeezed[i]);
            }
        }
    }

    /** On the inside of a turn there is no room for the full width, so the cloth is squeezed together there. */
    static float squeeze(float across, float curvature) {
        // A heading that grows turns towards the side across points to when both have the same sign
        float squeeze = across * curvature;
        return squeeze <= 0f ? across : across / (1f + 1.15f * squeeze * squeeze / (squeeze + 0.5f)); // A wide turn leaves enough room
    }

    /** Width at a node, as a multiple of the long train. */
    private float at(int i) {
        if (i == 0) {
            return 1f;
        }
        int before = Math.max(1, i - 1), after = Math.min(LINKS, i + 1);
        return 1f + 0.25f * (spread[before] * (widest[before] - 1f) + 2f * spread[i] * (widest[i] - 1f) + spread[after] * (widest[after] - 1f));
    }

    /** How far the cape reaches to a side of a node: positive to the player's left, negative to their right. */
    float edgeAt(int i, int side) {
        return side < 0 ? -half[i] * taper[RIGHT][i] : half[i] * taper[LEFT][i];
    }

    // The same values between two nodes

    float at(int i, float t) {
        return Mth.lerp(t, at(i), at(i + 1));
    }

    float spreadAt(int i, float t) {
        return Mth.lerp(t, spread[i], spread[i + 1]);
    }

    float halfAt(int i, float t) {
        return Mth.lerp(t, half[i], half[i + 1]);
    }

    /** @param across tells the side, positive to the player's left */
    float taperAt(float across, int i, float t) {
        float[] values = taper[across < 0f ? RIGHT : LEFT];
        return Mth.lerp(t, values[i], values[i + 1]);
    }
}
