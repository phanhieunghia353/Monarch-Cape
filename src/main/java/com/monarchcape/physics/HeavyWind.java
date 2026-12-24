package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;

/**
 * The air moving past the cape: the wind from the settings minus the movement of the player. Direction makes no
 * difference to what it does, only its speed. Its force grows with the square of the speed and works against the weight
 * of the cloth and the friction of the ground.
 */
final class HeavyWind {
    /** How fast the cape reacts in still air, and what every 100% of wind strength adds. */
    private static final float SPEED_IN_CALM = 0.35f;
    private static final float SPEED_PER_STRENGTH = 2.5f;
    /** Blocks per second at 100% strength, a little more than walking. */
    static final float WIND_SPEED = 5f;
    /** Speed at which the force of the air equals the weight of the cloth. */
    private static final float FLOATING_SPEED = 4.5f;

    /** Wind as seen by the player: how much blows out of the back and to the side, and how strongly. */
    record Seen(float back, float side, float power) {
        /** Strength up to 100%, which the rigs were sculpted for. */
        float blend() {
            return Mth.clamp(power, 0.0f, 1.0f);
        }

        /** Strength beyond 100%. */
        float gust() {
            return Math.max(0.0f, power - 1.0f);
        }

        /** How far to blend towards the rigs for wind from behind. */
        float forward() {
            return Mth.clamp(-back * blend(), 0.0f, 1.0f);
        }
    }

    // Strength along both axes of the direction in the settings
    private final DampedSpring ahead = new DampedSpring();
    private final DampedSpring across = new DampedSpring();
    /** The same air, seen from above in world axes. */
    private float airX, airY, airZ;
    private float windX, windZ;
    private float gustTime;
    /** Every cape gets its own gusts, so capes side by side do not move alike. */
    private final float gustPhase = (float) (Math.random() * 100.0);

    void reset(MonarchCapeConfig cfg) {
        ahead.snapTo(targetAhead(cfg));
        across.snapTo(targetAcross(cfg));
        airX = airY = airZ = windX = windZ = 0f;
    }

    void step(MonarchCapeConfig cfg, float bodyYaw, float velocityX, float velocityY, float velocityZ, float dt) {
        float strength = Math.max(Mth.clamp(cfg.windStrength, 0f, 1.8f), Mth.sqrt(ahead.value * ahead.value + across.value * across.value));
        float change = SPEED_IN_CALM + SPEED_PER_STRENGTH * strength;
        ahead.step(targetAhead(cfg), change, dt);
        across.step(targetAcross(cfg), change, dt);
        gustTime += dt;

        // Real wind is never steady. This also decides which way a cape goes that the wind meets exactly head-on
        float t = gustTime + gustPhase;
        float veer = 0.13f * Mth.sin(t * 0.9f) + 0.08f * Mth.sin(t * 2.3f);
        float gust = 1f + 0.10f * Mth.sin(t * 0.7f) + 0.06f * Mth.sin(t * 1.9f);

        Seen seen = seenBy(cfg, bodyYaw);
        float yaw = bodyYaw * Mth.DEG_TO_RAD + veer;
        float sin = Mth.sin(yaw), cos = Mth.cos(yaw);
        float back = seen.back() * seen.power() * WIND_SPEED * gust, side = -seen.side() * seen.power() * WIND_SPEED * gust;
        windX = sin * back + cos * side;
        windZ = -cos * back + sin * side;
        airX = windX - velocityX;
        airZ = windZ - velocityZ;
        airY = -velocityY; // Falling is wind from below
    }

    /** Wind over the ground along the x axis, gusts included. */
    float windX() {
        return windX;
    }

    float windZ() {
        return windZ;
    }

    float airSpeed() {
        return Mth.sqrt(airX * airX + airZ * airZ);
    }

    /** Force of the air on the cloth, as a multiple of its weight. */
    float force() {
        return (airX * airX + airY * airY + airZ * airZ) / (FLOATING_SPEED * FLOATING_SPEED);
    }

    /** The same for the wind alone, without the player's movement. */
    float windForce() {
        return (windX * windX + windZ * windZ) / (FLOATING_SPEED * FLOATING_SPEED);
    }

    /**
     * How steeply the air lets the cloth hang, as height lost per length: 1 straight down in still air, close to 0 in a
     * storm, and negative when the air comes from below.
     */
    float slope() {
        float force = force();
        if (force < 1.0e-3f) {
            return 1f;
        }
        float speed = Mth.sqrt(force) * FLOATING_SPEED;
        float drag = 1.6f * (float) Math.pow(force, 1.3); // Flapping adds to the drag, the more the stronger the wind
        float along = drag * airSpeed() / speed, down = 1f - drag * airY / speed;
        return down / Mth.sqrt(along * along + down * down);
    }

    /** Where the air moves to, as an angle whose direction is (sin, -cos). */
    float downwind() {
        return (float) Math.atan2(airX, -airZ);
    }

    /** How fast the cape turns with the air. */
    float swiftness() {
        return SPEED_IN_CALM + SPEED_PER_STRENGTH * Math.min(2.5f, airSpeed() / WIND_SPEED);
    }

    Seen seenBy(MonarchCapeConfig cfg, float bodyYaw) {
        float power = Mth.sqrt(ahead.value * ahead.value + across.value * across.value);
        if (power < 1.0e-3f) {
            return new Seen(0f, 0f, 0f);
        }
        float cos = ahead.value / power, sin = across.value / power;
        if (cfg.windRelativeToPlayer) {
            return new Seen(-cos, sin, power);
        }
        float yawCos = Mth.cos(bodyYaw * Mth.DEG_TO_RAD), yawSin = Mth.sin(bodyYaw * Mth.DEG_TO_RAD);
        return new Seen(cos * yawCos + sin * yawSin, cos * yawSin - sin * yawCos, power);
    }

    private static float targetAhead(MonarchCapeConfig cfg) {
        return Mth.cos(cfg.windAngleDeg * Mth.DEG_TO_RAD) * Mth.clamp(cfg.windStrength, 0.0f, 1.8f);
    }

    private static float targetAcross(MonarchCapeConfig cfg) {
        return Mth.sin(cfg.windAngleDeg * Mth.DEG_TO_RAD) * Mth.clamp(cfg.windStrength, 0.0f, 1.8f);
    }
}
