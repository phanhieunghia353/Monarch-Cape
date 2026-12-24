package com.monarchcape.physics;

import net.minecraft.util.Mth;

/**
 * Heading of each row of joints while flying. Every row chases the one above it, so a turn travels down the cape as a
 * soft S-curve instead of swinging it around like a board.
 */
final class SkyYawChain {
    private static final float MAX_BEND_DEG = 40f;

    /** Headings in degrees, from the collar to the hem. */
    final float[] yaw = new float[CapeRigs.JOINTS];
    private final DampedSpring[] bend = new DampedSpring[CapeRigs.JOINTS];

    SkyYawChain() {
        for (int j = 0; j < bend.length; j++) {
            bend[j] = new DampedSpring();
        }
    }

    void reset(float bodyYaw) {
        for (int j = 0; j < yaw.length; j++) {
            yaw[j] = bodyYaw;
            bend[j].snapTo(0f);
        }
    }

    void step(float bodyYaw, float velocityX, float velocityZ, boolean flying, float dt) {
        yaw[0] = leadingYaw(bodyYaw, velocityX, velocityZ, flying);
        for (int j = 1; j < yaw.length; j++) {
            float parentYaw = yaw[j - 1];
            bend[j].value = -Mth.degreesDifference(yaw[j], parentYaw);
            bend[j].step(0f, 14.0f - j * 2.55f, dt);
            yaw[j] = parentYaw + Mth.clamp(bend[j].value, -MAX_BEND_DEG, MAX_BEND_DEG);
        }
    }

    /** The faster the player flies, the more the cape lines up with the flight path rather than the body. */
    private static float leadingYaw(float bodyYaw, float velocityX, float velocityZ, boolean flying) {
        float speed = Mth.sqrt(velocityX * velocityX + velocityZ * velocityZ);
        if (!flying || speed <= 0.5f) {
            return bodyYaw;
        }
        float flightYaw = (float) Math.toDegrees(Math.atan2(-velocityX, velocityZ));
        float blend = Mth.clamp((speed - 0.5f) / 6.5f, 0f, 0.72f);
        float turned = Mth.degreesDifference(bodyYaw, flightYaw);
        if (Math.abs(turned) > 90f) { // Backwards the cape goes ahead instead of around the player
            turned -= Math.signum(turned) * 180f;
        }
        return bodyYaw + turned * blend * Math.min(1f, Math.abs(90f - Math.abs(turned)) / 20f);
    }
}
