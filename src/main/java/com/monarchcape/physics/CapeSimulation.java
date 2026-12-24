package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import java.util.Arrays;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;
import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.ClothMath.interpolate;
import static com.monarchcape.physics.ClothMath.newPoints;
import static com.monarchcape.physics.ClothMath.smooth;

/**
 * The shape and motion of one player's cape.
 *
 * A 5x5 grid of bones chases a target blended from the sculpted rigs in {@link CapeRigs}, the train on the ground and
 * the wind. A smooth surface is laid through the bones and waves are added. That is the shape that {@link CapeCloth}
 * follows, which has the last word on where the cape is.
 */
public class CapeSimulation {
    public static final int COLS = 33;
    public static final int ROWS = 37;
    public static final int NODE_COUNT = COLS * ROWS;

    private static final int MIDDLE_SPINE = SPINES / 2;
    private static final int FIRST_ROW_BELOW_HEELS = 11;
    private static final float SECONDS_PER_TICK = 0.05f;
    private static final float MAX_STEP = 0.05f;
    private static final float SAME_FRAME = 1.0e-4f;
    /** If the animation clock stands still this long, time is taken from the system clock instead. */
    private static final long STALLED_CLOCK_NANOS = 250_000_000L;
    /** Moving further than this in one frame is a teleport. */
    private static final double TELEPORT_DISTANCE = 8.0;
    private static final float MAX_SPEED = 28f;
    /** Bones are floats relative to an origin, which follows the player once they are this far away. */
    private static final float REBASE_DISTANCE = 256f;
    /** How far a link may stretch beyond its rest length while the cape catches up. */
    private static final float MAX_STRETCH = 1.18f;
    /** Rows until folds and layers reach their full height. The collar is pinned, so right next to it they would crease. */
    private static final float ROWS_BELOW_COLLAR = 6f;
    /** Distances from the player's centre that are clear of their back and their arms. */
    private static final float BACK = 0.2f;
    private static final float BESIDE_ARM = 0.6f;
    private static final float PAST_THE_ARM = 0.7f;
    /** How fast the wind opens a hanging cape, in still air and for every 100% of strength. */
    private static final float OPENING_IN_CALM = 1.6f;
    private static final float OPENING_PER_STRENGTH = 1.6f;
    private static final float LIFTING_RATE = 7f;
    /** Bend of a flying cape against the flight path, for every block per second. */
    private static final float DRAG_SIDEWAYS = 0.22f;
    private static final float DRAG_UPWARDS = 0.30f;

    /** Surface vertices relative to the player's feet, in world axes. */
    public final float[] rx = new float[NODE_COUNT];
    public final float[] ry = new float[NODE_COUNT];
    public final float[] rz = new float[NODE_COUNT];

    /** Normals of the outer side. */
    public final float[] nx = new float[NODE_COUNT];
    public final float[] ny = new float[NODE_COUNT];
    public final float[] nz = new float[NODE_COUNT];

    /** Collision against the player's posed body; the render layer fills it in before each step. */
    public final BodyShield bodyShield = new BodyShield();

    final HeavyWind heavyWind = new HeavyWind();
    private final TerrainCollider terrain = new TerrainCollider();
    private final GroundTrain train = new GroundTrain(this::groundAt, terrain.walls());
    private final TrainDetail trainDetail = new TrainDetail(train);
    private final CapeWaves waves = new CapeWaves(this, terrain, trainDetail);
    private final CapeCloth cloth = new CapeCloth(terrain, bodyShield);
    private final SkyYawChain skyYaw = new SkyYawChain();
    private final CapeBone[][] bones = new CapeBone[SPINES][JOINTS];

    private final float[] shoulderX = new float[COLS];
    private final float[] shoulderY = new float[COLS];
    private final float[] shoulderZ = new float[COLS];

    private double originX, originY, originZ;
    private double previousX, previousY, previousZ;
    /** Player position relative to the origin. */
    private float localX, localY, localZ;
    private float bodyYaw, yawSin, yawCos;
    private float velocityX, velocityY, velocityZ;
    /** The wind in this step. */
    private HeavyWind.Seen wind = new HeavyWind.Seen(0f, 0f, 0f);

    private boolean airborne = false;
    /** The same, except that a cape which starts over in the air counts as flying at once. */
    private boolean shapedForAir = false;
    private float skyBlend = 0f;
    private float freefallBlend = 0f;
    /** 0 to 1, how far the wind has opened a cape that was lifted off the ground. Until then it hangs down. */
    private final DampedSpring opened = new DampedSpring();
    /** 0 to 1, which joints have been lifted off the ground after taking off, from the collar on. */
    private final float[] lifted = new float[JOINTS];
    /** 1 while wind from behind blows the cape ahead of the player, 0 when they fly faster than that wind. */
    private float windAhead = 1f;
    /** 0 to 1, how fast the player flies backwards. */
    private float backwards = 0f;
    /** 0 to 1, how much of a flying cape passes below the player to their front. */
    private float sweepsForward = 0f;
    /** 0 to 1, whether the cape passes under the feet of a flying or falling player. */
    private float slung = 0f;
    private boolean heldByFeet = false;
    /** 0 to 1, how much the air blows the cape upwards. */
    private float fallingFast = 0f;
    /** Rows above this one hang from the shoulders to the heels or are being drawn over the part the player stands on. */
    private float firstRowUnderFeet = FIRST_ROW_BELOW_HEELS;
    /** Distance the player moved backwards in this step. */
    private float movedBackwards = 0f;
    /** 0 to 1, whether the player's feet press the cape down, in the air or on the ground, and how flat that makes each row. */
    private float pressed = 0f;
    private final float[] underFeet = new float[ROWS];

    private boolean initialized = false;
    private float lastAgeInTicks;
    private long lastStepNanos;

    /** Where the bones want to be, and the shapes that this is put together from. */
    private final Vector3f[][] shape = newPoints(SPINES, JOINTS), skyShape = newPoints(SPINES, JOINTS), otherShape = newPoints(SPINES, JOINTS);
    private final TurningBlend aheadOrBehind = new TurningBlend(false), groundOrSky = new TurningBlend(true), flyingOrFalling = new TurningBlend(false);
    /** How much of the second shape each joint should have, for the blends. */
    private final float[] wanted = new float[JOINTS];

    private final Vector3f[][] spinePoints = newPoints(SPINES, JOINTS);
    private final Vector3f[] rowPoints = newPoints(SPINES);
    private final Vector3f point = new Vector3f();
    private final float[] widths = new float[JOINTS];

    public CapeSimulation() {
        for (CapeBone[] spine : bones) {
            for (int j = 0; j < JOINTS; j++) {
                spine[j] = new CapeBone();
            }
        }
    }

    public static int idx(int col, int row) {
        return row * COLS + col;
    }

    /** 0 to 1, how much height folds and layers may have in a row. */
    static float belowCollar(int row) {
        return Math.min(1f, row / ROWS_BELOW_COLLAR);
    }

    /** 0 on the ground, 1 in the air, and in between while the cape opens or settles. */
    public float skyBlend() {
        return skyBlend;
    }

    /** Starts in the same state of flight as another simulation instead of easing into it. */
    void copyFlightFrom(CapeSimulation other) {
        skyBlend = other.skyBlend;
        opened.snapTo(other.opened.value);
        System.arraycopy(other.lifted, 0, lifted, 0, JOINTS);
        freefallBlend = other.freefallBlend;
    }

    public void setShoulderAnchor(int col, float relX, float relY, float relZ) {
        shoulderX[col] = relX;
        shoulderY[col] = relY;
        shoulderZ[col] = relZ;
    }

    /** True if {@link #update} would advance the cloth for this clock value rather than reuse the current frame. */
    public boolean needsStep(float ageInTicks) {
        return !initialized
                || Math.abs(ageInTicks - lastAgeInTicks) >= SAME_FRAME
                || System.nanoTime() - lastStepNanos >= STALLED_CLOCK_NANOS;
    }

    /**
     * Advances the cape to the given frame. Shader mods submit the same frame several times; repeats do nothing.
     *
     * @param blocks            the blocks to collide with, or null for flat ground
     * @param airborne          whether the cape should open into its flying shape
     * @param freefallIntensity 0 to 1, how much the cape should stream upwards
     */
    public void update(
            BlockTops blocks,
            double x, double y, double z,
            float bodyYawDeg,
            float ageInTicks,
            boolean airborne,
            float freefallIntensity
    ) {
        if (!initialized) {
            reset(x, y, z, bodyYawDeg, ageInTicks);
            return;
        }
        if (!needsStep(ageInTicks)) {
            return;
        }

        long now = System.nanoTime();
        float ticks = ageInTicks - lastAgeInTicks;
        float frameTime = ticks > 0.0f && ticks < 12.0f ? ticks * SECONDS_PER_TICK : (now - lastStepNanos) * 1.0e-9f;
        lastAgeInTicks = ageInTicks;
        lastStepNanos = now;
        if (frameTime <= 0.0002f) {
            return;
        }

        double movedX = x - previousX, movedY = y - previousY, movedZ = z - previousZ;
        double movedSquared = movedX * movedX + movedY * movedY + movedZ * movedZ;
        if (movedSquared > TELEPORT_DISTANCE * TELEPORT_DISTANCE || frameTime > 0.6f) {
            reset(x, y, z, bodyYawDeg, ageInTicks);
            return;
        }

        measureVelocity(movedX, movedY, movedZ, frameTime);
        moveTo(x, y, z);
        turnTo(bodyYawDeg);

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        float dt = Math.min(frameTime, MAX_STEP);
        if (blocks != null) {
            terrain.scan(blocks, rx, ry, rz, x, y, z, ageInTicks, Math.abs(ticks) < SAME_FRAME, cfg.scaleLength);
        }
        waves.advance(dt * Math.max(0.15f, cfg.waveSpeed));

        boolean landed = this.airborne && !airborne && skyBlend > 0.45f;
        this.airborne = shapedForAir = airborne;
        skyBlend = Mth.lerp(easing(3.8f, dt), skyBlend, airborne ? 1.0f : 0.0f);
        freefallBlend = Mth.lerp(easing(5.0f, dt), freefallBlend, freefallIntensity);
        if (landed) {
            startTrainFromBones(cfg);
        }

        terrain.moveTo(blocks != null, originX + localX, originY + localY, originZ + localZ, skyBlend < 0.5f);
        // An ordinary jump is over before the air could do much, and the train on the ground does not move with it
        heavyWind.step(cfg, bodyYaw, velocityX, velocityY * skyBlend, velocityZ, dt);
        wind = heavyWind.seenBy(cfg, bodyYaw);
        train.step(localX, localY, localZ, bodyYaw, cfg.scaleLength, heavyWind, dt);
        pressWithFeet(dt);
        fallingFast = Mth.lerp(easing(12.0f, dt), fallingFast, Mth.clamp((-velocityY - 1.0f) / 7.0f, 0f, 1f));
        liftOff(cfg, dt);
        // The feet carry the cloth under them along; bones left to their springs would fall behind and through the player
        carryBones(slung * (float) movedY);
        movedBackwards = towardsBack((float) movedX, (float) movedZ);
        compareWithWind(dt);
        skyYaw.step(bodyYaw, velocityX, velocityZ, skyBlend > 0.25f, dt);
        stepBones(cfg, dt);
        buildSurface(cfg, frameTime);
    }

    /** Puts the cape in its rest shape, for the first frame and after teleporting. */
    private void reset(double x, double y, double z, float bodyYawDeg, float ageInTicks) {
        originX = previousX = x;
        originY = previousY = y;
        originZ = previousZ = z;
        localX = localY = localZ = 0f;
        velocityX = velocityY = velocityZ = 0f;
        turnTo(bodyYawDeg);
        lastAgeInTicks = ageInTicks;
        lastStepNanos = System.nanoTime();
        initialized = true;

        shapedForAir = skyBlend > 0.5f;
        opened.snapTo(shapedForAir ? 1f : 0f);
        Arrays.fill(lifted, opened.value);

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        terrain.reset();
        terrain.moveTo(false, x, y, z, skyBlend < 0.5f);
        heavyWind.reset(cfg);
        wind = heavyWind.seenBy(cfg, bodyYaw);
        train.reset(localX, localY, localZ, bodyYaw, cfg.scaleLength);
        skyYaw.reset(bodyYaw);
        aheadOrBehind.reset();
        groundOrSky.reset();
        flyingOrFalling.reset();
        computeShape(cfg, MAX_STEP);
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                bones[s][j].snapTo(shape[s][j]);
            }
        }
        cloth.reset();
        buildSurface(cfg, 1.0f); // Long enough for the body collision to settle at once
    }

    /** Divides by the real frame time; the clamped step of {@link #update} would overstate the speed under 20 FPS. */
    private void measureVelocity(double movedX, double movedY, double movedZ, float frameTime) {
        float smoothing = easing(14.0f, frameTime);
        velocityX = Mth.lerp(smoothing, velocityX, Mth.clamp((float) (movedX / frameTime), -MAX_SPEED, MAX_SPEED));
        velocityY = Mth.lerp(smoothing, velocityY, Mth.clamp((float) (movedY / frameTime), -MAX_SPEED, MAX_SPEED));
        velocityZ = Mth.lerp(smoothing, velocityZ, Mth.clamp((float) (movedZ / frameTime), -MAX_SPEED, MAX_SPEED));
    }

    private void moveTo(double x, double y, double z) {
        previousX = x;
        previousY = y;
        previousZ = z;
        localX = (float) (x - originX);
        localY = (float) (y - originY);
        localZ = (float) (z - originZ);
        if (localX * localX + localY * localY + localZ * localZ <= REBASE_DISTANCE * REBASE_DISTANCE) {
            return;
        }
        train.translate(-localX, -localY, -localZ);
        cloth.translate(-localX, -localY, -localZ);
        for (CapeBone[] spine : bones) {
            for (CapeBone bone : spine) {
                bone.translate(-localX, -localY, -localZ);
            }
        }
        originX = x;
        originY = y;
        originZ = z;
        localX = localY = localZ = 0f;
    }

    private void turnTo(float bodyYawDeg) {
        bodyYaw = bodyYawDeg;
        yawSin = Mth.sin(bodyYaw * Mth.DEG_TO_RAD);
        yawCos = Mth.cos(bodyYaw * Mth.DEG_TO_RAD);
    }

    /** Part of a horizontal vector that points out of the player's back. */
    private float towardsBack(float x, float z) {
        return x * yawSin - z * yawCos;
    }

    /** Part of a horizontal vector that points to the player's left. */
    private float towardsLeft(float x, float z) {
        return x * yawCos + z * yawSin;
    }

    /** Height of the ground in local space, for the train. */
    private float groundAt(float x, float z) {
        return terrain.heightAt(x - localX, z - localZ) - TerrainCollider.MARGIN + localY;
    }

    /** After landing the train starts out where the cape comes down, as wide as it was in the air. */
    private void startTrainFromBones(MonarchCapeConfig cfg) {
        for (int j = 0; j < JOINTS; j++) {
            CapeBone bone = bones[MIDDLE_SPINE][j];
            widths[j] = bones[SPINES - 1][j].distanceTo(bones[0][j]);
            rowPoints[j].set(bone.x.value, bone.y.value, bone.z.value);
        }
        CapeBone hem = bones[MIDDLE_SPINE][JOINTS - 1];
        float toTheRight = -towardsLeft(hem.x.value - localX, hem.z.value - localZ);
        train.reset(localX, localY, localZ, bodyYaw, cfg.scaleLength);
        train.land(rowPoints, widths, cfg.scaleWidth, heldByFeet || innerSideUp(), heldByFeet ? 0f : toTheRight);
    }

    /** Whether the wind has blown the cape ahead of the player, like a page that is turned. It then comes down that way. */
    private boolean innerSideUp() {
        float up = 0f;
        for (int j = 1; j < JOINTS; j++) {
            CapeBone left = bones[0][j], right = bones[SPINES - 1][j], above = bones[MIDDLE_SPINE][j - 1], below = bones[MIDDLE_SPINE][j];
            up += (right.z.value - left.z.value) * (below.x.value - above.x.value) - (right.x.value - left.x.value) * (below.z.value - above.z.value);
        }
        return up < 0f;
    }

    private void pressWithFeet(float dt) {
        if (airborne || skyBlend < 0.1f) { // While the cape comes down on the ground it stays under the feet
            heldByFeet = airborne && runsUnderFeet();
            slung = Mth.lerp(easing(10.0f, dt), slung, heldByFeet ? 1f : 0f);
        }
        pressed = Mth.lerp(easing(12.0f, dt), pressed, slung > 0.5f || train.isStoodOn() ? 1f : 0f);
    }

    /**
     * Whether the cape runs from the player's back to their front below the feet. In a wind from the side it can also get to
     * the front past the player, and then nothing holds it.
     */
    private boolean runsUnderFeet() {
        float smallest = Float.MAX_VALUE, largest = -Float.MAX_VALUE, lowest = Float.MAX_VALUE;
        for (CapeBone[] spine : bones) {
            float lastBack = 0f, lastSide = 0f;
            for (int j = 0; j < JOINTS; j++) {
                float dx = spine[j].x.value - localX, dz = spine[j].z.value - localZ;
                float back = towardsBack(dx, dz), side = towardsLeft(dx, dz);
                if (j > 0 && lastBack >= 0f && back < 0f) {
                    float t = lastBack / (lastBack - back);
                    float crossing = Mth.lerp(t, lastSide, side);
                    smallest = Math.min(smallest, crossing);
                    largest = Math.max(largest, crossing);
                    lowest = Math.min(lowest, Mth.lerp(t, spine[j - 1].y.value, spine[j].y.value) - localY);
                }
                lastBack = back;
                lastSide = side;
            }
        }
        // Cloth above the soles cannot get below them again, but cloth the feet already hold stays until it slips off sideways
        return smallest < 0f && largest > 0f && (heldByFeet || lowest < 0.1f);
    }

    /**
     * A player who takes off lifts the cape from the shoulders on. The rest lies on the ground until its turn comes or the
     * wind gets under it. Then it hangs, and only then the wind opens it.
     */
    private void liftOff(MonarchCapeConfig cfg, float dt) {
        if (!airborne) {
            if (skyBlend < 0.1f) {
                opened.snapTo(train.carried()); // Strong wind holds it up already
                Arrays.fill(lifted, 0f);
            }
            return; // A cape that comes down keeps its shape
        }
        opened.step(1f, OPENING_IN_CALM + OPENING_PER_STRENGTH * wind.power(), dt);
        float height = localY - groundAt(localX, localZ);
        float held = 1f - 0.85f * opened.value * Math.min(1f, wind.power());
        for (int j = 0; j < JOINTS; j++) {
            float length = CapeRigs.GROUND[MIDDLE_SPINE][j][2] * cfg.scaleLength;
            float off = smooth((height + 1.2f - 0.75f * held * length) / 1.6f);
            lifted[j] = Math.max(lifted[j], Mth.lerp(easing(LIFTING_RATE, dt), lifted[j], off));
        }
    }

    /**
     * A player who flies faster than the wind from behind meets the air from the front, so the cape streams back instead of
     * ahead. Anywhere else this changes nothing.
     */
    private void compareWithWind(float dt) {
        float ahead = -towardsBack(velocityX, velocityZ);
        float left = 1f;
        if (ahead > 0f && wind.forward() > 0.01f) {
            left = Mth.clamp((-wind.back() * wind.power() - ahead / HeavyWind.WIND_SPEED) / wind.forward(), 0f, 1f);
        }
        windAhead = Mth.lerp(easing(3.0f, dt), windAhead, left);
        backwards = Mth.lerp(easing(3.0f, dt), backwards, Mth.clamp(-ahead / HeavyWind.WIND_SPEED, 0f, 1f));
        sweepsForward = skyBlend * Mth.clamp((sweepsAhead() - 0.05f) / 0.45f, 0f, 1f);
    }

    /** 0 to 1, how far the air takes the cape ahead. Flying backwards is the same to the cape as wind from behind. */
    private float sweepsAhead() {
        return Math.min(1f, wind.forward() * windAhead + backwards);
    }

    private void carryBones(float dy) {
        for (CapeBone[] spine : bones) {
            for (int j = 1; j < JOINTS; j++) {
                spine[j].y.value += dy;
            }
        }
    }

    private void stepBones(MonarchCapeConfig cfg, float dt) {
        computeShape(cfg, dt);
        for (int s = 0; s < SPINES; s++) {
            boolean outer = s == 0 || s == SPINES - 1;
            bones[s][0].snapTo(shape[s][0]);
            for (int j = 1; j < JOINTS; j++) {
                CapeBone bone = bones[s][j];
                pushBackwards(bone, shape[s][j]);
                // Softer towards the hem and the outer edges, so they follow through
                float stiffness = Mth.lerp(skyBlend, 15.0f - j * 1.9f, 11.5f - j * 1.65f) * (outer ? 0.85f : 1.0f);
                bone.step(shape[s][j], stiffness, dt);
                bone.limitDistance(bones[s][j - 1], CapeRigs.longestLink(j) * cfg.scaleLength * MAX_STRETCH);
                if (!shapedForAir) { // In the air the surface is laid over the ground later, see drapeOverGround
                    bone.keepAbove(terrain.heightAt(bone.x.value - localX, bone.z.value - localZ) + localY);
                }
            }
        }
    }

    /** A player who walks backwards pushes the cape ahead of their back; bones that only follow would end up in front. */
    private void pushBackwards(CapeBone bone, Vector3f target) {
        float missing = towardsBack(target.x - bone.x.value, target.z - bone.z.value);
        float shift = Mth.clamp(missing, 0f, Math.max(0f, movedBackwards)) * (1f - skyBlend);
        bone.x.value += yawSin * shift;
        bone.z.value -= yawCos * shift;
    }

    /** Works out where all bones want to be, see {@link #shape}. */
    private void computeShape(MonarchCapeConfig cfg, float dt) {
        for (int s = 0; s < SPINES; s++) {
            int col = s * (COLS - 1) / (SPINES - 1);
            shape[s][0].set(localX + shoulderX[col], localY + shoulderY[col], localZ + shoulderZ[col]);
            skyShape[s][0].set(shape[s][0]);
            otherShape[s][0].set(shape[s][0]);
            for (int j = 1; j < JOINTS; j++) {
                trainTarget(s, j, cfg, shape[s][j]);
                skyTarget(s, j, cfg, 0f, skyShape[s][j]);
                skyTarget(s, j, cfg, 1f, otherShape[s][j]);
            }
        }
        Arrays.fill(wanted, sweepsAhead() * opened.value);
        aheadOrBehind.blend(skyShape, otherShape, wanted, dt);
        slingUnderFeet(cfg);
        for (int j = 0; j < JOINTS; j++) {
            wanted[j] = shapedForAir ? lifted[j] : 0f;
        }
        groundOrSky.blend(shape, skyShape, wanted, dt);
        for (int s = 0; s < SPINES; s++) {
            for (int j = 1; j < JOINTS; j++) {
                freefallTarget(s, j, cfg, otherShape[s][j]);
            }
        }
        Arrays.fill(wanted, freefallBlend * (1f - slung));
        flyingOrFalling.blend(shape, otherShape, wanted, dt);
    }

    /** The train, on the floor or carried by the wind. */
    private void trainTarget(int s, int j, MonarchCapeConfig cfg, Vector3f out) {
        float[] rig = CapeRigs.GROUND[s][j];
        train.place(rig[0] * cfg.scaleWidth, rig[1], rig[2] * cfg.scaleLength, out);
    }

    /** @param forward 0 for the shapes behind the player, 1 for the one that wind from behind blows ahead of them */
    private void skyTarget(int s, int j, MonarchCapeConfig cfg, float forward, Vector3f out) {
        float[] calm = CapeRigs.SKY_CALM[s][j];
        float[] filled = CapeRigs.SKY[s][j];
        float[] forwardRig = CapeRigs.SKY_FORWARD[s][j];
        float v = (float) j / (JOINTS - 1);
        float open = opened.value;
        float filling = wind.blend() * open;

        float x = Mth.lerp(forward, Mth.lerp(filling, calm[0], filled[0]), forwardRig[0]) * cfg.scaleWidth;
        float y = Mth.lerp(forward, Mth.lerp(filling, calm[1], filled[1]), forwardRig[1]);
        float z = Mth.lerp(forward, Mth.lerp(filling, calm[2], filled[2]), forwardRig[2]) * cfg.scaleLength;
        x -= wind.side() * wind.power() * open * (0.65f + 3.10f * v);
        z *= 1.0f - Math.abs(wind.side()) * 0.55f * filling;
        if (wind.gust() > 0.0f) {
            z += (wind.back() >= 0 ? 1f : 1f - 2f * windAhead) * wind.gust() * open * 1.25f * v;
            y = Math.min(1.32f, y + wind.gust() * open * 0.30f * v);
        }
        if (y < 1.40f) { // Below the collar, stretch the drop as well
            y = 1.43f + (y - 1.43f) * cfg.scaleLength;
        }

        place(x, y, z, skyYaw.yaw[j], out);
        // Air drag: the hem trails behind the flight path
        float dragX = airDrag(velocityX, DRAG_SIDEWAYS, v, 2.5f), dragZ = airDrag(velocityZ, DRAG_SIDEWAYS, v, 2.5f);
        // Drag towards the front would pull the cape through the player. Going around them is a matter of the shape
        float ahead = Math.max(0f, -towardsBack(dragX, dragZ));
        out.x += dragX + yawSin * ahead;
        // A cape that passes under the feet cannot rise through them; only the part in front of the player does
        float clear = 1f - forward * (1f - Mth.clamp((-z - 0.6f) / 2.2f, 0f, 1f));
        out.y += Math.max(-2.2f, airDrag(velocityY, DRAG_UPWARDS, v, 2.8f)) * clear;
        out.z += dragZ - yawCos * ahead;
    }

    private static float airDrag(float velocity, float drag, float v, float limit) {
        return Mth.clamp(-velocity * drag * v, -limit, limit);
    }

    /**
     * A cape that passes under the feet while the player falls. The feet push it down with them, so the part below them is
     * stretched like a sling, and the air blows the rest up in front of the player and on both sides.
     */
    private void slingUnderFeet(MonarchCapeConfig cfg) {
        float weight = slung * fallingFast;
        if (weight <= 0.001f) {
            return;
        }
        for (int s = 0; s < SPINES; s++) {
            for (int j = 1; j < JOINTS; j++) {
                float[] rig = CapeRigs.SLING[s][j];
                float y = rig[1] > 0.2f ? rig[1] * Mth.lerp(0.6f, 1f, cfg.scaleLength) : rig[1];
                place(rig[0], y, rig[2], bodyYaw, point);
                Vector3f joint = skyShape[s][j];
                joint.set(Mth.lerp(weight, joint.x, point.x), Mth.lerp(weight, joint.y, point.y), Mth.lerp(weight, joint.z, point.z));
            }
        }
    }

    private void freefallTarget(int s, int j, MonarchCapeConfig cfg, Vector3f out) {
        float[] rig = CapeRigs.FREEFALL[s][j];
        // Sculpted for wind from the front. It leans the other way with wind from behind, and past the arm from the side
        float v = (float) j / (JOINTS - 1);
        float ahead = Mth.clamp(-wind.back(), 0f, 1f) * wind.blend() * Math.min(1f, (j - 1) * 0.5f); // Not before it is above the head
        float side = rig[0] * cfg.scaleWidth - wind.side() * wind.power() * (PAST_THE_ARM * Math.min(1f, 4f * v) + 1.6f * v);
        place(side, rig[1] * cfg.scaleLength, Mth.lerp(ahead, rig[2], -0.8f * rig[2]), skyYaw.yaw[j], out);
    }

    /** Converts a rig position (sideways, up, out of the back) to local space for a given heading. */
    private void place(float side, float up, float back, float yawDeg, Vector3f out) {
        float sin = Mth.sin(yawDeg * Mth.DEG_TO_RAD);
        float cos = Mth.cos(yawDeg * Mth.DEG_TO_RAD);
        out.set(localX + cos * side + sin * back, localY + up, localZ + sin * side - cos * back);
    }

    private void buildSurface(MonarchCapeConfig cfg, float dt) {
        interpolateBones();
        findRowsUnderFeet(cfg, dt);
        trainDetail.addTo(rx, ry, rz, cfg, (1f - skyBlend) * (1f - freefallBlend), dt);
        computeNormals(); // Waves use the surface before collision; normals taken after it flip at every block edge
        float blowing = Mth.lerp(skyBlend, Math.min(1.8f, heavyWind.airSpeed() / HeavyWind.WIND_SPEED), wind.power());
        waves.add(cfg, wind, blowing, skyBlend, underFeet);

        drapeOverGround();
        leadPastPlayer();
        terrain.walls().clear(rx, ry, rz);
        cloth.step(rx, ry, rz, localX, localY, localZ, bodyYaw, !airborne, dt);
        // The ground goes last because it is always in view
        terrain.liftOffGround(rx, ry, rz, dt);
        computeNormals();
    }

    /** Lays a bicubic Catmull-Rom surface through the bones. */
    private void interpolateBones() {
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                CapeBone bone = bones[s][j];
                spinePoints[s][j].set(bone.x.value - localX, bone.y.value - localY, bone.z.value - localZ);
            }
        }
        for (int r = 0; r < ROWS; r++) {
            for (int s = 0; s < SPINES; s++) {
                interpolate(spinePoints[s], (float) r / (ROWS - 1), rowPoints[s]);
            }
            for (int c = 0; c < COLS; c++) {
                interpolate(rowPoints, (float) c / (COLS - 1), point);
                int i = idx(c, r);
                rx[i] = point.x;
                ry[i] = point.y;
                rz[i] = point.z;
            }
        }
    }

    /** Works out how much the feet press down every row, see {@link #pressed}. */
    private void findRowsUnderFeet(MonarchCapeConfig cfg, float dt) {
        int first = FIRST_ROW_BELOW_HEELS;
        while (train.isStoodOn() && first < ROWS - 1 && restingDistance(cfg, first) < train.stoodOnBehind()) {
            first++;
        }
        firstRowUnderFeet = Mth.lerp(easing(12.0f, dt), firstRowUnderFeet, first);
        // In the air the waves flatten gradually towards the feet; from one row to the next would leave a crease
        float rows = Mth.lerp(sweepsForward, 1f, 8f);
        for (int r = 0; r < ROWS; r++) {
            underFeet[r] = pressed * Mth.clamp((r + 1 - firstRowUnderFeet) / rows + sweepsForward, 0f, 1f);
        }
    }

    /** How far behind the player a row lies when the cape is stretched out on the ground. */
    private static float restingDistance(MonarchCapeConfig cfg, int row) {
        float position = (float) row / (ROWS - 1) * (JOINTS - 1);
        int j = Math.min((int) position, JOINTS - 2);
        float[][] middle = CapeRigs.GROUND[MIDDLE_SPINE];
        return Mth.lerp(position - j, middle[j][2], middle[j + 1][2]) * cfg.scaleLength;
    }

    /**
     * Close above the ground most of the cape would hang below it. What reaches the ground runs on along it, so the cape
     * keeps its length. Pushing the cloth straight up instead would pile it up in one spot.
     */
    private void drapeOverGround() {
        if (skyBlend < 0.01f) {
            return;
        }
        float hemYaw = skyYaw.yaw[JOINTS - 1] * Mth.DEG_TO_RAD;
        int hem = idx(COLS / 2, ROWS - 1), middle = idx(COLS / 2, ROWS / 3);
        float awayX = rx[hem] - rx[middle] + 0.5f * Mth.sin(hemYaw), awayZ = rz[hem] - rz[middle] - 0.5f * Mth.cos(hemYaw);
        float away = Math.max(1.0e-3f, Mth.sqrt(awayX * awayX + awayZ * awayZ));
        for (int c = 0; c < COLS; c++) {
            drapeColumn(c, awayX / away, awayZ / away);
        }
    }

    /** @param awayX direction in which the cape leads away from the player */
    private void drapeColumn(int c, float awayX, float awayZ) {
        float fromX = rx[c], fromY = ry[c], fromZ = rz[c];
        float x = fromX, y = fromY, z = fromZ;
        boolean reached = false;
        for (int r = 1; r < ROWS; r++) {
            int i = idx(c, r);
            float dx = rx[i] - fromX, dy = ry[i] - fromY, dz = rz[i] - fromZ;
            fromX = rx[i];
            fromY = ry[i];
            fromZ = rz[i];
            float floor = terrain.heightAt(x + dx, z + dz);
            if (!reached && fromY >= floor) {
                x = fromX;
                y = fromY;
                z = fromZ;
                continue;
            }
            reached = true;
            float length = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            float alongX = dx + awayX * 0.5f * length, alongZ = dz + awayZ * 0.5f * length;
            float size = Math.max(1.0e-4f, Mth.sqrt(alongX * alongX + alongZ * alongZ));
            float down = Mth.clamp(y - Math.max(floor, fromY), -length, length);
            float flat = Mth.sqrt(length * length - down * down);
            x += alongX / size * flat;
            z += alongZ / size * flat;
            y = Math.max(y - down, terrain.heightAt(x, z));
            rx[i] = Mth.lerp(skyBlend, rx[i], x);
            ry[i] = Mth.lerp(skyBlend, ry[i], y);
            rz[i] = Mth.lerp(skyBlend, rz[i], z);
        }
    }

    /**
     * The rigs for wind from behind pass the player on both sides. In a diagonal wind the cape stays behind the back until
     * it is past the arm on the sheltered side, and only gets to the front there or below the feet.
     */
    private void leadPastPlayer() {
        // Up to a fresh wind a cape under the feet hangs below them; a strong one carries it past the arm instead
        float below = slung * Math.max(fallingFast, 1f - smooth((wind.power() - 1.15f) / 0.35f));
        float weight = skyBlend * opened.value * (1f - below);
        if (weight < 0.01f) {
            return;
        }
        float sheltered = -Mth.clamp(4f * wind.side() * wind.blend(), -1f, 1f);
        for (int i = COLS; i < NODE_COUNT; i++) {
            float side = towardsLeft(rx[i], rz[i]), back = towardsBack(rx[i], rz[i]);
            float level = weight * belowCollar(i / COLS) * smooth((ry[i] + 1.2f) / 1.9f) * smooth((2.2f - ry[i]) / 0.3f);
            if (level <= 0f || back > BACK || Math.abs(side) > 3f) {
                continue;
            }
            float inFront = smooth((BACK - back) / 0.4f);
            float outside = side * Math.signum(sheltered);
            float past = BESIDE_ARM + 0.5f * (outside - BESIDE_ARM + Mth.sqrt(Mth.square(outside - BESIDE_ARM) + 0.05f));
            float toSide = (past - outside) * level * inFront * Math.abs(sheltered) * Math.signum(sheltered);
            float toBack = (BACK - back) * level * (1f - inFront) * smooth((BESIDE_ARM - Math.abs(side + toSide)) / 0.15f);
            rx[i] += yawCos * toSide + yawSin * toBack;
            rz[i] += yawSin * toSide - yawCos * toBack;
        }
    }

    /** Outward normals: tangent across the cape x tangent down the cape. The order matters for shader lighting. */
    private void computeNormals() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int left = idx(Math.max(0, c - 1), r), right = idx(Math.min(COLS - 1, c + 1), r);
                int up = idx(c, Math.max(0, r - 1)), down = idx(c, Math.min(ROWS - 1, r + 1));
                float tx = rx[right] - rx[left], ty = ry[right] - ry[left], tz = rz[right] - rz[left];
                float bx = rx[down] - rx[up], by = ry[down] - ry[up], bz = rz[down] - rz[up];

                float x = ty * bz - tz * by;
                float y = tz * bx - tx * bz;
                float z = tx * by - ty * bx;
                float length = Mth.sqrt(x * x + y * y + z * z);
                int i = idx(c, r);
                if (length > 1.0e-5f) {
                    nx[i] = x / length;
                    ny[i] = y / length;
                    nz[i] = z / length;
                } else {
                    nx[i] = 0.0f;
                    ny[i] = 1.0f;
                    nz[i] = 0.0f;
                }
            }
        }
    }
}
