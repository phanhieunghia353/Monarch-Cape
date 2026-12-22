package com.monarchcape.physics;

/** A critically damped spring: catches up with its target as fast as possible without overshooting. */
final class DampedSpring {
    float value;
    float velocity;

    void snapTo(float target) {
        value = target;
        velocity = 0f;
    }

    /** Uses the exact solution, so it is stable for any time step. */
    void step(float target, float stiffness, float dt) {
        float decay = (float) Math.exp(-stiffness * dt);
        float offset = value - target;
        float impulse = (velocity + stiffness * offset) * dt;
        value = target + (offset + impulse) * decay;
        velocity = (velocity - impulse * stiffness) * decay;
    }
}
