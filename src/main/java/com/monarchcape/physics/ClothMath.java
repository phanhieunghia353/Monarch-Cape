package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** Small functions that the parts of the simulation share. */
final class ClothMath {
    private ClothMath() {}

    /** Fraction of the remaining distance to cover in one step, independent of the frame rate. */
    static float easing(float rate, float dt) {
        return 1.0f - (float) Math.exp(-rate * dt);
    }

    /** Goes from 0 to 1 without a corner at either end. */
    static float smooth(float t) {
        float c = Mth.clamp(t, 0f, 1f);
        return c * c * (3f - 2f * c);
    }

    /** Factor that makes a vector no longer than allowed. */
    static float atMost(float most, float dx, float dy, float dz) {
        float square = dx * dx + dy * dy + dz * dz;
        return square <= most * most ? 1f : most / Mth.sqrt(square);
    }

    /** Distance between two vertices. */
    static float distance(float[] xs, float[] ys, float[] zs, int a, int b) {
        return Mth.sqrt(Mth.square(xs[a] - xs[b]) + Mth.square(ys[a] - ys[b]) + Mth.square(zs[a] - zs[b]));
    }

    /** Point of a smooth Catmull-Rom curve through all given points, from 0 at the first to 1 at the last. */
    static void interpolate(Vector3f[] points, float t, Vector3f out) {
        int last = points.length - 1;
        float position = Mth.clamp(t * last, 0f, points.length - 1.0001f);
        int segment = Mth.floor(position);
        float f = position - segment;
        Vector3f p0 = points[Math.max(0, segment - 1)];
        Vector3f p1 = points[segment];
        Vector3f p2 = points[Math.min(last, segment + 1)];
        Vector3f p3 = points[Math.min(last, segment + 2)];
        out.set(catmullRom(p0.x, p1.x, p2.x, p3.x, f),
                catmullRom(p0.y, p1.y, p2.y, p3.y, f),
                catmullRom(p0.z, p1.z, p2.z, p3.z, f));
    }

    private static float catmullRom(float p0, float p1, float p2, float p3, float t) {
        float t2 = t * t;
        float t3 = t2 * t;
        return 0.5f * ((2f * p1)
                + (-p0 + p2) * t
                + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2
                + (-p0 + 3f * p1 - 3f * p2 + p3) * t3);
    }

    static Vector3f[] newPoints(int count) {
        Vector3f[] points = new Vector3f[count];
        for (int i = 0; i < count; i++) {
            points[i] = new Vector3f();
        }
        return points;
    }

    static Vector3f[][] newPoints(int rows, int cols) {
        Vector3f[][] points = new Vector3f[rows][];
        for (int r = 0; r < rows; r++) {
            points[r] = newPoints(cols);
        }
        return points;
    }
}
