package com.monarchcape.physics;

import net.minecraft.util.Mth;

/** Where the player is while the cloth moves on by one frame, which takes several steps. */
final class PlayerPath {
    /** After the current step, before it, and after the whole frame. */
    float x, y, z;
    float beforeX, beforeY, beforeZ;
    float endX, endY, endZ;
    /** Blocks per second during this frame. */
    float speedX, speedY, speedZ;
    private float startX, startY, startZ;

    void translate(float dx, float dy, float dz) {
        startX += dx;
        startY += dy;
        startZ += dz;
    }

    void startAtEnd() {
        startX = endX;
        startY = endY;
        startZ = endZ;
    }

    void setEnd(float x, float y, float z) {
        endX = x;
        endY = y;
        endZ = z;
    }

    void measureSpeed(float dt) {
        speedX = (endX - startX) / dt;
        speedY = (endY - startY) / dt;
        speedZ = (endZ - startZ) / dt;
    }

    float speed() {
        return Mth.sqrt(speedX * speedX + speedY * speedY + speedZ * speedZ);
    }

    /** Moves on to a step, given as the parts of the frame at which it begins and ends. */
    void moveTo(float before, float after) {
        x = Mth.lerp(after, startX, endX);
        y = Mth.lerp(after, startY, endY);
        z = Mth.lerp(after, startZ, endZ);
        beforeX = Mth.lerp(before, startX, endX);
        beforeY = Mth.lerp(before, startY, endY);
        beforeZ = Mth.lerp(before, startZ, endZ);
    }
}
