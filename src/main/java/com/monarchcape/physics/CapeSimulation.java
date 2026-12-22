package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;

/**
 * The shape and motion of one player's cape.
 *
 * A 5x5 grid of bones chases a target blended from the sculpted rigs in {@link CapeRigs}, the train on the ground and
 * the wind. A smooth surface is laid through the bones, waves are added, and collisions come last.
 *
 * This is deliberately not a free cloth grid: at this size one shrinks sideways under its own tension, flaps as a single
 * sheet and bunches up behind the heels.
 */
public class CapeSimulation {
    public static final int COLS = 33;
    public static final int ROWS = 37;
    public static final int NODE_COUNT = COLS * ROWS;

    private static final int MIDDLE_SPINE = SPINES / 2;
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

    private final TerrainCollider terrain = new TerrainCollider();
    private final GroundTrain train = new GroundTrain();
    private final SkyYawChain skyYaw = new SkyYawChain();
    private final Bone[][] bones = new Bone[SPINES][JOINTS];

    private final float[] shoulderX = new float[COLS];
    private final float[] shoulderY = new float[COLS];
    private final float[] shoulderZ = new float[COLS];

    private double originX, originY, originZ;
    private double previousX, previousY, previousZ;
    /** Player position relative to the origin. */
    private float localX, localY, localZ;
    private float bodyYaw;
    private float velocityX, velocityY, velocityZ;

    private float skyBlend = 0f;
    private float freefallBlend = 0f;
    private float waveTime = 0f;

    private boolean initialized = false;
    private float lastAgeInTicks;
    private long lastStepNanos;

    private final Vector3f target = new Vector3f();
    private final Vector3f blendTarget = new Vector3f();
    private final Vector3f[][] spinePoints = newPoints(SPINES, JOINTS);
    private final Vector3f[] rowPoints = newPoints(1, SPINES)[0];

    /** Wind as seen by the player: how much blows out of the back and to the side, and how strongly. */
    private record Wind(float back, float side, float power) {
        static Wind from(MonarchCapeConfig cfg, float bodyYaw) {
            float power = Mth.clamp(cfg.windStrength, 0.0f, 1.8f);
            if (cfg.windRelativeToPlayer) {
                float angle = cfg.windAngleDeg * Mth.DEG_TO_RAD;
                return new Wind(-Mth.cos(angle), Mth.sin(angle), power);
            }
            float angle = (cfg.windAngleDeg - bodyYaw) * Mth.DEG_TO_RAD;
            return new Wind(Mth.cos(angle), -Mth.sin(angle), power);
        }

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

    private static final class Bone {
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

        void limitDistance(Bone parent, float max) {
            float dx = x.value - parent.x.value;
            float dy = y.value - parent.y.value;
            float dz = z.value - parent.z.value;
            float distance = Mth.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance > max) {
                float scale = max / distance;
                x.value = parent.x.value + dx * scale;
                y.value = parent.y.value + dy * scale;
                z.value = parent.z.value + dz * scale;
            }
        }

        void keepAbove(float floor) {
            if (y.value < floor) {
                y.value = floor;
                y.velocity = Math.max(0f, y.velocity);
            }
        }
    }

    public CapeSimulation() {
        for (Bone[] spine : bones) {
            for (int j = 0; j < JOINTS; j++) {
                spine[j] = new Bone();
            }
        }
    }

    private static Vector3f[][] newPoints(int rows, int cols) {
        Vector3f[][] points = new Vector3f[rows][cols];
        for (Vector3f[] row : points) {
            for (int i = 0; i < cols; i++) {
                row[i] = new Vector3f();
            }
        }
        return points;
    }

    public static int idx(int col, int row) {
        return row * COLS + col;
    }

    /** 0 on the ground, 1 in the air, and in between while the cape opens or settles. */
    public float skyBlend() {
        return skyBlend;
    }

    /** Starts in the same state of flight as another simulation instead of easing into it. */
    void copyFlightFrom(CapeSimulation other) {
        skyBlend = other.skyBlend;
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
     * @param level             the level to collide with, or null for flat ground
     * @param airborne          whether the cape should open into its flying shape
     * @param freefallIntensity 0 to 1, how much the cape should stream upwards
     */
    public void update(
            Level level,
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

        // Divide by the real frame time; the clamped step below would overstate the speed under 20 FPS
        float smoothing = easing(14.0f, frameTime);
        velocityX = Mth.lerp(smoothing, velocityX, Mth.clamp((float) (movedX / frameTime), -MAX_SPEED, MAX_SPEED));
        velocityY = Mth.lerp(smoothing, velocityY, Mth.clamp((float) (movedY / frameTime), -MAX_SPEED, MAX_SPEED));
        velocityZ = Mth.lerp(smoothing, velocityZ, Mth.clamp((float) (movedZ / frameTime), -MAX_SPEED, MAX_SPEED));
        moveTo(x, y, z, bodyYawDeg);

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        float dt = Math.min(frameTime, MAX_STEP);
        if (level != null) {
            terrain.scan(level, x, y, z, ageInTicks, Math.abs(ticks) < SAME_FRAME, cfg.scaleLength);
        }
        waveTime += dt * Math.max(0.15f, cfg.waveSpeed);

        float previousSkyBlend = skyBlend;
        skyBlend = Mth.lerp(easing(3.8f, dt), skyBlend, airborne ? 1.0f : 0.0f);
        freefallBlend = Mth.lerp(easing(5.0f, dt), freefallBlend, freefallIntensity);
        if (previousSkyBlend >= 0.45f && skyBlend < 0.45f) {
            startTrainFromBones();
        }

        terrain.moveTo(level, originX + localX, originY + localY, originZ + localZ, skyBlend < 0.5f);
        train.step(localX, localZ, localX + shoulderX[COLS / 2], localZ + shoulderZ[COLS / 2], bodyYaw, cfg.scaleLength, dt);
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
        bodyYaw = bodyYawDeg;
        lastAgeInTicks = ageInTicks;
        lastStepNanos = System.nanoTime();
        initialized = true;

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        train.reset(shoulderX[COLS / 2], shoulderZ[COLS / 2], bodyYaw, cfg.scaleLength);
        skyYaw.reset(bodyYaw);
        Wind wind = Wind.from(cfg, bodyYaw);
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                computeTarget(s, j, cfg, wind);
                bones[s][j].snapTo(target);
            }
        }

        terrain.reset();
        terrain.moveTo(null, x, y, z, skyBlend < 0.5f);
        bodyShield.reset();
        buildSurface(cfg, 1.0f); // Long enough for the body collision to settle at once
    }

    private void moveTo(double x, double y, double z, float bodyYawDeg) {
        previousX = x;
        previousY = y;
        previousZ = z;
        bodyYaw = bodyYawDeg;
        localX = (float) (x - originX);
        localY = (float) (y - originY);
        localZ = (float) (z - originZ);
        if (localX * localX + localY * localY + localZ * localZ <= REBASE_DISTANCE * REBASE_DISTANCE) {
            return;
        }
        train.translate(-localX, -localZ);
        for (Bone[] spine : bones) {
            for (Bone bone : spine) {
                bone.translate(-localX, -localY, -localZ);
            }
        }
        originX = x;
        originY = y;
        originZ = z;
        localX = localY = localZ = 0f;
    }

    /** On landing the train starts out below the airborne cape, so it settles instead of jumping. */
    private void startTrainFromBones() {
        for (int j = 1; j < JOINTS; j++) {
            train.x[j] = bones[MIDDLE_SPINE][j].x.value;
            train.z[j] = bones[MIDDLE_SPINE][j].z.value;
        }
    }

    private void stepBones(MonarchCapeConfig cfg, float dt) {
        Wind wind = Wind.from(cfg, bodyYaw);
        float maxLink = (8.4f * cfg.scaleLength / (JOINTS - 1)) * 1.18f;
        for (int s = 0; s < SPINES; s++) {
            boolean outer = s == 0 || s == SPINES - 1;
            for (int j = 0; j < JOINTS; j++) {
                Bone bone = bones[s][j];
                computeTarget(s, j, cfg, wind);
                if (j == 0) {
                    bone.snapTo(target);
                    continue;
                }
                // Softer towards the hem and the outer edges, so they follow through
                float stiffness = Mth.lerp(skyBlend, 15.0f - j * 1.9f, 11.5f - j * 1.65f) * (outer ? 0.85f : 1.0f);
                bone.step(target, stiffness, dt);
                bone.limitDistance(bones[s][j - 1], maxLink);
                bone.keepAbove(terrain.heightAt(bone.x.value - localX, bone.z.value - localZ) + localY);
            }
        }
    }

    /** Where a bone wants to be, stored in {@link #target}. */
    private void computeTarget(int s, int j, MonarchCapeConfig cfg, Wind wind) {
        if (j == 0) {
            int col = s * (COLS - 1) / (SPINES - 1);
            target.set(localX + shoulderX[col], localY + shoulderY[col], localZ + shoulderZ[col]);
            return;
        }
        groundTarget(s, j, cfg, wind, target);
        skyTarget(s, j, cfg, wind, blendTarget);
        blend(target, blendTarget, skyBlend);
        if (freefallBlend > 0.01f) {
            float[] rig = CapeRigs.FREEFALL[s][j];
            place(rig[0] * cfg.scaleWidth, rig[1] * cfg.scaleLength, rig[2], skyYaw.yaw[j], blendTarget);
            blend(target, blendTarget, freefallBlend);
        }
    }

    /** The train on the floor, or the shape blown around the body when the wind comes from behind or the side. */
    private void groundTarget(int s, int j, MonarchCapeConfig cfg, Wind wind, Vector3f out) {
        float[] rig = CapeRigs.GROUND[s][j];
        float[] forwardRig = CapeRigs.GROUND_FORWARD[s][j];
        float v = (float) j / (JOINTS - 1);
        float forward = wind.forward();
        float sideways = Math.abs(wind.side);

        float x = Mth.lerp(forward, rig[0], forwardRig[0]) * cfg.scaleWidth;
        float y = Mth.lerp(forward, rig[1], forwardRig[1]);
        float z = Mth.lerp(forward, rig[2], forwardRig[2]) * cfg.scaleLength;
        x -= wind.side * wind.power * (0.45f + 3.65f * v * v);
        z *= 1.0f - sideways * 0.45f * wind.blend();
        place(x, y, z, bodyYaw, blendTarget);

        float across = rig[0] * cfg.scaleWidth;
        float along = rig[2] * cfg.scaleLength - CapeRigs.GROUND[MIDDLE_SPINE][j][2] * cfg.scaleLength;
        out.set(train.x[j] + train.sideX[j] * across + train.sideZ[j] * along,
                localY + rig[1],
                train.z[j] + train.sideZ[j] * across - train.sideX[j] * along);
        blend(out, blendTarget, Mth.clamp(Math.max(forward, sideways * wind.blend() * 0.85f), 0.0f, 1.0f));
    }

    private void skyTarget(int s, int j, MonarchCapeConfig cfg, Wind wind, Vector3f out) {
        float[] calm = CapeRigs.SKY_CALM[s][j];
        float[] filled = CapeRigs.SKY[s][j];
        float[] forwardRig = CapeRigs.SKY_FORWARD[s][j];
        float v = (float) j / (JOINTS - 1);
        float forward = wind.forward();

        float x = Mth.lerp(forward, Mth.lerp(wind.blend(), calm[0], filled[0]), forwardRig[0]) * cfg.scaleWidth;
        float y = Mth.lerp(forward, Mth.lerp(wind.blend(), calm[1], filled[1]), forwardRig[1]);
        float z = Mth.lerp(forward, Mth.lerp(wind.blend(), calm[2], filled[2]), forwardRig[2]) * cfg.scaleLength;
        x -= wind.side * wind.power * (0.65f + 3.10f * v);
        z *= 1.0f - Math.abs(wind.side) * 0.55f * wind.blend();
        if (wind.gust() > 0.0f) {
            z += (wind.back >= 0 ? 1f : -1f) * wind.gust() * 1.25f * v;
            y = Math.min(1.32f, y + wind.gust() * 0.30f * v);
        }
        if (y < 1.40f) { // Below the collar, stretch the drop as well
            y = 1.43f + (y - 1.43f) * cfg.scaleLength;
        }

        place(x, y, z, skyYaw.yaw[j], out);
        // Air drag: the hem trails behind the flight path
        out.x += Mth.clamp(-velocityX * 0.22f * v, -2.5f, 2.5f);
        out.y += Mth.clamp(-velocityY * 0.30f * v, -2.2f, 2.8f);
        out.z += Mth.clamp(-velocityZ * 0.22f * v, -2.5f, 2.5f);
    }

    /** Converts a rig position (sideways, up, out of the back) to local space for a given heading. */
    private void place(float side, float up, float back, float yawDeg, Vector3f out) {
        float sin = Mth.sin(yawDeg * Mth.DEG_TO_RAD);
        float cos = Mth.cos(yawDeg * Mth.DEG_TO_RAD);
        out.set(localX + cos * side + sin * back, localY + up, localZ + sin * side - cos * back);
    }

    private static void blend(Vector3f from, Vector3f to, float t) {
        from.set(Mth.lerp(t, from.x, to.x), Mth.lerp(t, from.y, to.y), Mth.lerp(t, from.z, to.z));
    }

    private void buildSurface(MonarchCapeConfig cfg, float dt) {
        interpolateBones();
        computeNormals(); // Waves use the surface before collision; normals taken after it flip at every block edge
        addWaves(cfg);

        // The ground goes last because it is always in view
        terrain.holdBackAtWalls(rx, ry, rz, dt);
        bodyShield.resolve(rx, ry, rz, dt);
        terrain.liftOffGround(rx, ry, rz);
        computeNormals();
    }

    /** Lays a bicubic Catmull-Rom surface through the bones. */
    private void interpolateBones() {
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                Bone bone = bones[s][j];
                spinePoints[s][j].set(bone.x.value - localX, bone.y.value - localY, bone.z.value - localZ);
            }
        }
        for (int r = 0; r < ROWS; r++) {
            for (int s = 0; s < SPINES; s++) {
                interpolate(spinePoints[s], (float) r / (ROWS - 1), rowPoints[s]);
            }
            for (int c = 0; c < COLS; c++) {
                interpolate(rowPoints, (float) c / (COLS - 1), target);
                int i = idx(c, r);
                rx[i] = target.x;
                ry[i] = target.y;
                rz[i] = target.z;
            }
        }
    }

    private static void interpolate(Vector3f[] points, float t, Vector3f out) {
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

    /** Adds the vertical folds and two waves that travel from the shoulders to the hem. */
    private void addWaves(MonarchCapeConfig cfg) {
        float k1 = cfg.waveFrequency * Mth.TWO_PI;
        float k2 = k1 * 0.72f;
        float amplitude = cfg.waveAmplitude * (0.25f + cfg.windStrength * 0.75f);

        for (int r = 1; r < ROWS; r++) {
            float v = (float) r / (ROWS - 1);
            float foldDepth = cfg.pleatDepth * (float) Math.sin(Math.min(1.0, v * 1.3) * Math.PI * 0.5) * (0.025f + v * 0.068f);

            for (int c = 0; c < COLS; c++) {
                int i = idx(c, r);
                float u = ((float) c / (COLS - 1)) - 0.5f;

                // Cloth lying on the ground barely moves
                float clearance = Math.max(0f, ry[i] - terrain.heightAt(rx[i], rz[i]));
                float freedom = Mth.clamp(0.05f + clearance * 2.0f, 0.05f, 1.0f);
                float envelope = (float) Math.pow(v, 1.35) * freedom * amplitude;

                float fold = Mth.cos(u * Mth.PI * 14.0f) * foldDepth;
                float w1 = Mth.sin(v * k1 - waveTime * 4.4f + Math.abs(u) * 2.4f) * 0.24f;
                float w2 = Mth.cos(v * k2 - waveTime * 3.1f - u * 3.2f) * 0.13f;
                float offset = fold + (w1 + w2) * envelope;

                rx[i] += nx[i] * offset;
                ry[i] += ny[i] * offset;
                rz[i] += nz[i] * offset;
            }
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

    /** Fraction of the remaining distance to cover in one step, independent of the frame rate. */
    private static float easing(float rate, float dt) {
        return 1.0f - (float) Math.exp(-rate * dt);
    }
}
