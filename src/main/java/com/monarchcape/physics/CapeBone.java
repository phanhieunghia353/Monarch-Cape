package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

/** A point of the 5x5 grid that carries the shape of the cape. Follows its target like a damped spring. */
final class CapeBone {
    final DampedSpring x = new DampedSpring();
    final DampedSpring y = new DampedSpring();
    final DampedSpring z = new DampedSpring();

    void snapTo(Vector3f target) {
        x.snapTo(target.x);
        y.snapTo(target.y);
        z.snapTo(target.z);
    }

    void step(Vector3f target, float stiffness, float dt) {
        x.step(target.x, stiffness, dt);
        y.step(target.y, stiffness, dt);
        z.step(target.z, stiffness, dt);
    }

    void translate(float dx, float dy, float dz) {
        x.value += dx;
        y.value += dy;
        z.value += dz;
    }

    float distanceTo(CapeBone other) {
        float dx = x.value - other.x.value, dy = y.value - other.y.value, dz = z.value - other.z.value;
        return Mth.sqrt(dx * dx + dy * dy + dz * dz);
    }

    void limitDistance(CapeBone parent, float max) {
        float distance = distanceTo(parent);
        if (distance > max) {
            float scale = max / distance;
            x.value = parent.x.value + (x.value - parent.x.value) * scale;
            y.value = parent.y.value + (y.value - parent.y.value) * scale;
            z.value = parent.z.value + (z.value - parent.z.value) * scale;
        }
    }

    void keepAbove(float floor) {
        if (y.value < floor) {
            y.value = floor;
            y.velocity = Math.max(0f, y.velocity);
        }
    }
}
