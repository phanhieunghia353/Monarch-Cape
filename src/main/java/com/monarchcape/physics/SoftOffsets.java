package com.monarchcape.physics;

/** Offsets for many vertices that ease towards their targets like {@link DampedSpring}, sharing the costly terms. */
final class SoftOffsets {
    final float[] x;
    final float[] y;
    final float[] z;
    private final float[] targetX, targetY, targetZ;
    private final float[] speedX, speedY, speedZ;

    SoftOffsets(int count) {
        x = new float[count];
        y = new float[count];
        z = new float[count];
        targetX = new float[count];
        targetY = new float[count];
        targetZ = new float[count];
        speedX = new float[count];
        speedY = new float[count];
        speedZ = new float[count];
    }

    void aim(int i, float toX, float toY, float toZ, float weight) {
        targetX[i] = toX * weight;
        targetY[i] = toY * weight;
        targetZ[i] = toZ * weight;
    }

    /** Lets a range of vertices return to no offset. */
    void fade(int from, int to) {
        for (int i = from; i < to; i++) {
            aim(i, 0f, 0f, 0f, 0f);
        }
    }

    void step(float stiffness, float dt) {
        float decay = (float) Math.exp(-stiffness * dt);
        step(x, speedX, targetX, stiffness, decay, dt);
        step(y, speedY, targetY, stiffness, decay, dt);
        step(z, speedZ, targetZ, stiffness, decay, dt);
    }

    private static void step(float[] value, float[] speed, float[] target, float stiffness, float decay, float dt) {
        for (int i = 0; i < value.length; i++) {
            float offset = value[i] - target[i];
            float impulse = (speed[i] + stiffness * offset) * dt;
            value[i] = target[i] + (offset + impulse) * decay;
            speed[i] = (speed[i] - impulse * stiffness) * decay;
        }
    }
}
