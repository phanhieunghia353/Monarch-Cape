package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.monarchcape.physics.CapeRigs.JOINTS;

/**
 * The state of the chain that {@link GroundTrain} moves. Node 0 is at the collar, and link i leads from node i - 1 to node
 * i. Values that belong to a link are stored at the node where it ends.
 */
final class TrainLinks {
    static final int LINKS = 28;
    /** Distance from the player's centre to the cloth on their back. */
    static final float BACK_OFFSET = 0.15f;
    static final float EPSILON = 1e-4f;

    final float[] x = new float[LINKS + 1];
    final float[] y = new float[LINKS + 1];
    final float[] z = new float[LINKS + 1];
    /** Where the nodes were before the step. */
    final float[] lastX = new float[LINKS + 1];
    final float[] lastZ = new float[LINKS + 1];
    /** Horizontal length of each link. */
    final float[] length = new float[LINKS + 1];
    /** Height lost along each link. */
    final float[] drop = new float[LINKS + 1];
    /** Heading of each link, as an angle whose direction is (sin, -cos). */
    final float[] heading = new float[LINKS + 1];
    /** Direction in which the cloth is drawn, the same as the heading except in a fold. */
    final float[] facing = new float[LINKS + 1];
    /** How much each link faces another way than the one before it. */
    final float[] turn = new float[LINKS + 1];
    /** Angle between each link and the one before it. Not wrapped, so that it remembers which way round it went. */
    final float[] bend = new float[LINKS + 1];
    /** Links that run the opposite way under the cape, because the player stands on it. */
    final boolean[] under = new boolean[LINKS + 1];
    /** 0 to 1, whether each node is off the ground. */
    final float[] airborne = new float[LINKS + 1];
    /** 0 to 1, how long each node has been in the air. */
    final float[] hanging = new float[LINKS + 1];

    /** Height of each node in the sculpted train, above flat ground. */
    final float[] sculpted = new float[LINKS + 1];
    /** Position of each node among the joints of the rig, 0 at the collar. */
    final float[] jointOf = new float[LINKS + 1];
    float linkLength = 1f;

    /** First link that runs back under the cape, or one more than there are if there is none. */
    int firstUnder = LINKS + 1;
    /**
     * Whether the cape lies ahead with its inner side up, but next to the player instead of under their feet, and on which
     * side: 1 to their right, -1 to their left.
     */
    boolean beside;
    float besideSign = 1f;

    /** Middle line of the sculpted train. */
    private final Vector3f[] spine = ClothMath.newPoints(JOINTS);
    private final Vector3f before = new Vector3f();
    private final Vector3f after = new Vector3f();

    /** The chain covers the middle of the sculpted train and takes its height from there. */
    void measure(float scaleLength) {
        float[][] middle = CapeRigs.GROUND[CapeRigs.SPINES / 2];
        linkLength = (CapeRigs.behind(middle[JOINTS - 1], scaleLength) - BACK_OFFSET) / LINKS;
        for (int j = 0; j < JOINTS; j++) {
            spine[j].set(middle[j][0], middle[j][1], CapeRigs.behind(middle[j], scaleLength));
        }
        for (int i = 0; i <= LINKS; i++) {
            int joint = jointBeyond(i);
            jointOf[i] = joint - 1 + shareOfJoint(i, joint);
        }
        int samples = LINKS * 3;
        int i = 0;
        ClothMath.interpolate(spine, 0f, before);
        for (int s = 1; s <= samples; s++) {
            ClothMath.interpolate(spine, (float) s / samples, after);
            while (i <= LINKS && (distanceOf(i) <= after.z || s == samples)) {
                float t = (distanceOf(i) - before.z) / Math.max(EPSILON, after.z - before.z);
                sculpted[i++] = Mth.lerp(Mth.clamp(t, 0f, 1f), before.y, after.y);
            }
            before.set(after);
        }
    }

    /** Distance of a node behind the player when the cape is stretched out straight. */
    float distanceOf(int i) {
        return BACK_OFFSET + i * linkLength;
    }

    /** Position on the chain, in links, for a distance behind the player on the straight cape. */
    float positionOf(float behind) {
        return (behind - BACK_OFFSET) / linkLength;
    }

    /** First joint of the rig that lies beyond a node. */
    int jointBeyond(int i) {
        int joint = 1;
        while (joint < JOINTS - 1 && spine[joint].z < distanceOf(i)) {
            joint++;
        }
        return joint;
    }

    /** How far a node is on the way from the joint before to this one, 0 to 1. */
    float shareOfJoint(int i, int joint) {
        return Mth.clamp((distanceOf(i) - spine[joint - 1].z) / jointDistance(joint), 0f, 1f);
    }

    /** Distance between a joint and the one before it. */
    float jointDistance(int joint) {
        return spine[joint].z - spine[joint - 1].z;
    }

    void translate(float dx, float dy, float dz) {
        for (int i = 0; i <= LINKS; i++) {
            x[i] += dx;
            y[i] += dy;
            z[i] += dz;
        }
    }

    /** Starts a step. */
    void remember() {
        System.arraycopy(x, 0, lastX, 0, x.length);
        System.arraycopy(z, 0, lastZ, 0, z.length);
    }

    boolean hasLowerLayer() {
        return firstUnder <= LINKS;
    }

    void findLowerLayer() {
        firstUnder = 1;
        while (firstUnder <= LINKS && !under[firstUnder]) {
            firstUnder++;
        }
    }

    /** Angle to add to the heading of a link to get the direction it runs in. */
    float reversal(int i) {
        return under[i] ? Mth.PI : 0f;
    }

    /** Heading of a link that leads this far along both axes. */
    float headingAlong(int i, float dx, float dz) {
        return (float) Math.atan2(dx, -dz) - reversal(i);
    }

    float sculptedDrop(int i) {
        return sculpted[i - 1] - sculpted[i];
    }

    /** Length of the cloth in a link. */
    float clothLength(int i) {
        float drop = sculptedDrop(i);
        return Mth.sqrt(linkLength * linkLength + drop * drop);
    }

    /** 0 for a link that lies or slopes, 1 for one that hangs or is blown almost straight down or up. */
    float steepness(int i) {
        // At the back the cape is steep to begin with, and cloth that comes from under the feet keeps their direction
        float expected = drop[i] > 0f || under[i] ? Math.abs(sculptedDrop(i)) : 0f;
        return Mth.clamp(((Math.abs(drop[i]) - expected) / clothLength(i) - 0.6f) / 0.3f, 0f, 1f);
    }

    /** Curvature of the chain, averaged over a few links because cloth does not change its width abruptly. */
    float curvature(int link, float t, float links) {
        float sum = 0f, weight = 0f;
        int range = (int) links;
        for (int i = Math.max(1, link + 1 - range); i <= Math.min(LINKS, link + 1 + range); i++) {
            float w = Math.max(0f, 1f - Math.abs(i - link - t) / links);
            sum += turn[i] * w;
            weight += w;
        }
        return weight == 0f ? 0f : sum / weight / linkLength;
    }

    /**
     * Position between two nodes on a smooth curve through the chain. Straight lines from node to node show up as creases
     * where the train bends tightly around the player.
     *
     * @param nodes {@link #x} or {@link #z}
     */
    float along(float[] nodes, int i, float t) {
        float a = nodes[i], b = nodes[i + 1];
        boolean atFold = !beside && (under[i + 1] != under[Math.min(LINKS, i + 2)] || i > 0 && under[i] != under[i + 1]);
        if (t <= 0f || t >= 1f || atFold) {
            return Mth.lerp(t, a, b);
        }
        // Links pushed together are short, and a long neighbour must not swing the curve around them
        float start = 0.5f * (b - nodes[Math.max(0, i - 1)]) * shareOfLength(i + 1, i);
        float end = 0.5f * (nodes[Math.min(LINKS, i + 2)] - a) * shareOfLength(i + 1, i + 2);
        float t2 = t * t, t3 = t2 * t;
        return (2f * t3 - 3f * t2 + 1f) * a + (t3 - 2f * t2 + t) * start + (3f * t2 - 2f * t3) * b + (t3 - t2) * end;
    }

    private float shareOfLength(int link, int neighbour) {
        if (neighbour < 1 || neighbour > LINKS) {
            return 1f;
        }
        return Math.min(1f, 2f * length[link] / Math.max(EPSILON, length[link] + length[neighbour]));
    }

    static float wrap(float radians) {
        return radians - Mth.TWO_PI * Math.round(radians / Mth.TWO_PI);
    }
}
