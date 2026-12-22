package com.monarchcape.physics;

import net.minecraft.util.Mth;

/**
 * The middle line of the cape on the ground, as a tractrix: each joint moves only when the one before it pulls it.
 * Turning on the spot therefore leaves the train where it lies, and walking drags it along the path that was walked.
 *
 * Positions are in the simulation's local space. Joint 0 is the collar, joint 1 hangs behind the waist and the rest lie
 * on the floor.
 */
final class GroundTrain {
    private static final int JOINTS = CapeRigs.JOINTS;
    private static final float[] LINK_LENGTH = {0.0f, 0.24f, 1.59f, 2.78f, 3.67f};
    /** Distance from the player's centre to the cloth on their back. */
    private static final float BACK_OFFSET = 0.15f;
    private static final float BOOT_RADIUS = 0.52f;
    /** Limits how far the width axis turns per link, so a U-turn curves like a carpet instead of twisting over. */
    private static final float MAX_TWIST = 0.78f;
    private static final float EPSILON = 1e-4f;

    final float[] x = new float[JOINTS];
    final float[] z = new float[JOINTS];
    /** Unit vector across the cape at each joint. The direction away from the player is (sideZ, -sideX). */
    final float[] sideX = new float[JOINTS];
    final float[] sideZ = new float[JOINTS];

    /** Lays the train out straight behind a player standing at the local origin. */
    void reset(float collarX, float collarZ, float bodyYaw, float scaleLength) {
        float sin = Mth.sin(bodyYaw * Mth.DEG_TO_RAD);
        float cos = Mth.cos(bodyYaw * Mth.DEG_TO_RAD);
        float distance = BACK_OFFSET;
        for (int j = 0; j < JOINTS; j++) {
            distance += LINK_LENGTH[j] * scaleLength;
            x[j] = sin * distance;
            z[j] = -cos * distance;
            sideX[j] = cos;
            sideZ[j] = sin;
        }
        x[0] = collarX;
        z[0] = collarZ;
    }

    void translate(float dx, float dz) {
        for (int j = 0; j < JOINTS; j++) {
            x[j] += dx;
            z[j] += dz;
        }
    }

    void step(float playerX, float playerZ, float collarX, float collarZ, float bodyYaw, float scaleLength, float dt) {
        float sin = Mth.sin(bodyYaw * Mth.DEG_TO_RAD);
        float cos = Mth.cos(bodyYaw * Mth.DEG_TO_RAD);
        x[0] = collarX;
        z[0] = collarZ;
        sideX[0] = cos;
        sideZ[0] = sin;

        bendAroundWaist(playerX, playerZ, sin, cos, scaleLength, dt);
        for (int j = 2; j < JOINTS; j++) {
            pushOffBoots(j, playerX, playerZ, sin, cos);
            pullAlong(j, LINK_LENGTH[j] * scaleLength);
        }
        for (int j = 1; j < JOINTS; j++) {
            alignWidth(j);
        }
    }

    /** Joint 1 sits between the player's back and the train, so the cape wraps around the hip after a turn. */
    private void bendAroundWaist(float playerX, float playerZ, float sin, float cos, float scaleLength, float dt) {
        float dirX = sin, dirZ = -cos;
        float toTrainX = x[2] - playerX, toTrainZ = z[2] - playerZ;
        float distance = Mth.sqrt(toTrainX * toTrainX + toTrainZ * toTrainZ);
        if (distance > 1e-3f) {
            dirX = dirX * 0.62f + toTrainX / distance * 0.38f;
            dirZ = dirZ * 0.62f + toTrainZ / distance * 0.38f;
            float length = Mth.sqrt(dirX * dirX + dirZ * dirZ);
            if (length > 1e-3f) {
                dirX /= length;
                dirZ /= length;
            } else { // Facing the train: go around the hip, not through the stomach
                dirX = cos;
                dirZ = sin;
            }
        }
        float reach = BACK_OFFSET + LINK_LENGTH[1] * scaleLength;
        float blend = 1.0f - (float) Math.exp(-14.0f * dt);
        x[1] = Mth.lerp(blend, x[1], playerX + dirX * reach);
        z[1] = Mth.lerp(blend, z[1], playerZ + dirZ * reach);
    }

    private void pushOffBoots(int j, float playerX, float playerZ, float sin, float cos) {
        float dx = x[j] - playerX, dz = z[j] - playerZ;
        float distance = Mth.sqrt(dx * dx + dz * dz);
        if (distance >= BOOT_RADIUS) {
            return;
        }
        boolean centred = distance <= EPSILON;
        x[j] = playerX + (centred ? sin : dx / distance) * BOOT_RADIUS;
        z[j] = playerZ + (centred ? -cos : dz / distance) * BOOT_RADIUS;
    }

    private void pullAlong(int j, float linkLength) {
        float dx = x[j] - x[j - 1], dz = z[j] - z[j - 1];
        float distance = Mth.sqrt(dx * dx + dz * dz);
        if (distance > linkLength && distance > EPSILON) {
            float scale = linkLength / distance;
            x[j] = x[j - 1] + dx * scale;
            z[j] = z[j - 1] + dz * scale;
        }
    }

    private void alignWidth(int j) {
        float parentX = sideX[j - 1], parentZ = sideZ[j - 1];
        float dx = x[j] - x[j - 1], dz = z[j] - z[j - 1];
        float distance = Mth.sqrt(dx * dx + dz * dz);
        float acrossX = distance > EPSILON ? -dz / distance : parentX;
        float acrossZ = distance > EPSILON ? dx / distance : parentZ;

        float cross = parentX * acrossZ - parentZ * acrossX;
        float dot = Mth.clamp(parentX * acrossX + parentZ * acrossZ, -1.0f, 1.0f);
        float twist = Mth.clamp((float) Math.atan2(cross, dot), -MAX_TWIST, MAX_TWIST);
        float sin = Mth.sin(twist), cos = Mth.cos(twist);
        sideX[j] = parentX * cos - parentZ * sin;
        sideZ[j] = parentX * sin + parentZ * cos;
    }
}
