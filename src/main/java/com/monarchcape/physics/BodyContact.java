package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import static com.monarchcape.physics.ClothGrid.BELOW_SHOULDERS;
import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;

/**
 * Keeps the cloth out of the player. Contact with every body part is worked out in the coordinates of that part, along the
 * whole way from the last step to this one, so cloth always stops at the side it comes from.
 */
final class BodyContact {
    private static final float ROOM = 0.02f;
    private static final float ROOM_FOR_FACES = 0.05f;
    /** A cape that comes down over the head after a fall slides off it instead of hanging there. */
    private static final float SHOULDERS = 1.45f;
    /** Cloth this close to the ground lies under the soles instead of touching the legs. */
    private static final float UNDER_SOLES = 0.14f;
    /** Cloth up to this height gets trodden down, by at most so much in one go. */
    private static final float STEP_HEIGHT = 0.55f;
    private static final float TREADING = 0.08f;
    /** Cloth further than this from the middle of the player is not below them. */
    private static final float FEET = 0.5f;
    /** Blocks that cloth can move against the player in one step. */
    private static final float FURTHEST_STEP = 0.45f;
    private static final float SPARE_ROOM = 0.14f;
    private static final float JUST_OUTSIDE = 1.0e-4f;

    private final ClothGrid grid;
    private final PlayerPath player;
    private final BodyShield body;
    private final GroundContact ground;
    private final WallContact walls;
    private final float[] x, y, z, fromX, fromY, fromZ;

    private int parts;
    private int lastParts;
    private boolean standing;
    /** From positions relative to the player to those of each part: after this frame, after the last one, and around a step. */
    private final Matrix4f[] toPart = newMatrices(), lastToPart = newMatrices();
    private final Matrix4f[] stepToPart = newMatrices(), beforeToPart = newMatrices(), fromPart = newMatrices();
    private final Matrix4f beforeFromPart = new Matrix4f();
    /** Middle of every body part, relative to the player, and the squared distance beyond which cloth cannot touch it. */
    private final Vector3f[] centre = ClothMath.newPoints(BodyShield.MAX_PARTS);
    private final float[] reach = new float[BodyShield.MAX_PARTS];
    /** A point before and after the step, as seen from a body part. */
    private final Vector3f was = new Vector3f(), now = new Vector3f();

    BodyContact(ClothGrid grid, PlayerPath player, BodyShield body, GroundContact ground, WallContact walls) {
        this.grid = grid;
        this.player = player;
        this.body = body;
        this.ground = ground;
        this.walls = walls;
        x = grid.x;
        y = grid.y;
        z = grid.z;
        fromX = grid.fromX;
        fromY = grid.fromY;
        fromZ = grid.fromZ;
    }

    private static Matrix4f[] newMatrices() {
        Matrix4f[] all = new Matrix4f[BodyShield.MAX_PARTS];
        for (int i = 0; i < all.length; i++) {
            all[i] = new Matrix4f();
        }
        return all;
    }

    /** @param fresh whether there was no frame before this one */
    void beginFrame(boolean standing, boolean fresh) {
        this.standing = standing;
        parts = body.parts();
        for (int p = 0; p < parts; p++) {
            body.toPart(p, toPart[p]);
        }
        if (fresh || parts != lastParts) {
            endFrame();
        }
    }

    void endFrame() {
        for (int p = 0; p < parts; p++) {
            lastToPart[p].set(toPart[p]);
        }
        lastParts = parts;
    }

    /** Moves on to a step, given as the parts of the frame at which it begins and ends. */
    void moveTo(float before, float after) {
        for (int p = 0; p < parts; p++) {
            lastToPart[p].lerp(toPart[p], before, beforeToPart[p]);
            lastToPart[p].lerp(toPart[p], after, stepToPart[p]);
            stepToPart[p].invert(fromPart[p]);
        }
    }

    /** Whether a place relative to the player is close enough to be worth a closer look. */
    static boolean isClose(float dx, float dy, float dz) {
        return dx * dx + dz * dz < 2.6f && dy > -0.6f && dy < 2.8f;
    }

    /** How close to each body part cloth has to be to touch it in this step. */
    void findReach() {
        float farthest = 0f;
        for (int i = COLS; i < COUNT; i++) {
            float dx = x[i] - player.x, dy = y[i] - player.y, dz = z[i] - player.z;
            if (isClose(dx, dy, dz)) {
                farthest = Math.max(farthest, Mth.square(dx - fromX[i] + player.beforeX) + Mth.square(dy - fromY[i] + player.beforeY)
                        + Mth.square(dz - fromZ[i] + player.beforeZ));
            }
        }
        for (int p = 0; p < parts; p++) {
            beforeToPart[p].invert(beforeFromPart).transformPosition(was.zero());
            fromPart[p].transformPosition(centre[p].zero());
            float[] half = body.halfSize(p);
            float step = Mth.sqrt(farthest) + 2f * centre[p].distance(was);
            float corner = Mth.sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2]);
            reach[p] = Mth.square(corner + Math.min(FURTHEST_STEP, SPARE_ROOM + step));
        }
    }

    /** Whether a place relative to the player, or the way it came, can be near a body part at all. */
    private boolean isNear(int p, float dx, float dy, float dz) {
        return centre[p].distanceSquared(dx, dy, dz) < reach[p];
    }

    /**
     * Keeps a vertex out of the player and under their feet.
     *
     * @param dx where it is relative to the player
     */
    void stop(int i, float dx, float dy, float dz) {
        float soles = Math.min(ground.heightAt(x[i], z[i]), player.y + TerrainCollider.MARGIN); // Next to a block the ground may be higher than the feet
        boolean low = y[i] < soles + UNDER_SOLES;
        if (standing && isBelow(dx, dy, dz)) {
            low = holdUnderFeet(i, soles, low);
        }
        if (i < BELOW_SHOULDERS) {
            return;
        }
        int row = i / COLS - ClothGrid.ROWS_ON_SHOULDERS;
        float room = ROOM + ROOM_FOR_FACES * Math.min(1f, row / 6f);
        boolean underFeet = standing && low;
        if (parts > BodyShield.TORSO) {
            stayOutsideTrunk(i, Math.min(1f, 0.6f + 0.1f * row));
        }
        for (int p = 0; p < parts; p++) {
            boolean touches = p == BodyShield.HEAD ? grid.shapeY[i] > player.endY + SHOULDERS : !underFeet || !body.isLeg(p);
            if (touches) {
                stopAt(p, i, room);
            }
        }
        if (!walls.isPressed(i)) {
            neverInside(i, underFeet);
        }
    }

    /** Whether a place is right below the player, or in the lower part of them. */
    private boolean isBelow(float dx, float dy, float dz) {
        if (parts <= BodyShield.TORSO || dx * dx + dz * dz > FEET * FEET) {
            return false;
        }
        stepToPart[BodyShield.TORSO].transformPosition(dx, dy, dz, now);
        float[] half = body.halfSize(BodyShield.TORSO);
        return Math.abs(now.x) < half[0] && Math.abs(now.z) < half[2] + 0.03f;
    }

    /**
     * Feet come down on cloth rather than push it along, and what they stand on neither slides nor rises.
     *
     * @return whether the cloth is below them
     */
    private boolean holdUnderFeet(int i, float soles, boolean low) {
        if (!low && Math.min(y[i], fromY[i] - player.beforeY + player.y) < soles + STEP_HEIGHT) {
            y[i] = Math.max(soles, y[i] - TREADING);
            low = true;
        }
        boolean wasLow = fromY[i] < Math.min(ground.heightAt(fromX[i], fromZ[i]), player.beforeY + TerrainCollider.MARGIN) + UNDER_SOLES;
        if (low || wasLow) {
            x[i] = fromX[i];
            z[i] = fromZ[i];
        }
        if (wasLow) {
            y[i] = Math.min(y[i], Math.max(fromY[i], ground.heightAt(x[i], z[i])));
        }
        return low || wasLow;
    }

    /** Keeps cloth out of an upright oval around chest and arms, so that it never catches between the two. */
    private void stayOutsideTrunk(int i, float share) {
        int torso = BodyShield.TORSO;
        stepToPart[torso].transformPosition(x[i] - player.x, y[i] - player.y, z[i] - player.z, now);
        float[] half = body.halfSize(torso);
        if (Math.abs(now.y) > half[1]) {
            return;
        }
        float wide = (2f * half[0] + 0.03f) * share, deep = (half[2] + 0.06f) * share;
        float inside = now.x * now.x / (wide * wide) + now.z * now.z / (deep * deep);
        if (inside >= 1f || inside < 1.0e-4f) {
            return;
        }
        // Straight back or ahead where the trunk is wide, sideways at the arms
        if (Math.abs(now.x) < 0.8f * wide) {
            beforeToPart[torso].transformPosition(fromX[i] - player.beforeX, fromY[i] - player.beforeY, fromZ[i] - player.beforeZ, was);
            now.z = Math.signum(was.z) * deep * Mth.sqrt(1f - now.x * now.x / (wide * wide));
        } else {
            float out = 1f / Mth.sqrt(inside);
            now.x *= out;
            now.z *= out;
        }
        fromPart[torso].transformPosition(now);
        x[i] = now.x + player.x;
        z[i] = now.z + player.z;
    }

    /** Cloth that would get into a part of the body stops at the side it comes from, and slides along there. */
    private void stopAt(int p, int i, float room) {
        float dx = x[i] - player.x, dy = y[i] - player.y, dz = z[i] - player.z;
        if (!isNear(p, dx, dy, dz)) {
            return;
        }
        stepToPart[p].transformPosition(dx, dy, dz, now);
        beforeToPart[p].transformPosition(fromX[i] - player.beforeX, fromY[i] - player.beforeY, fromZ[i] - player.beforeZ, was);
        if (stopsAt(p, i, room)) {
            x[i] = now.x + player.x;
            y[i] = now.y + player.y;
            z[i] = now.z + player.z;
        }
    }

    /** Cloth between two vertices stops as well, or they could slide past the player on different sides. */
    void stopEdges() {
        if (parts <= BodyShield.TORSO) {
            return;
        }
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            float dx = x[i] - player.x, dy = y[i] - player.y, dz = z[i] - player.z;
            if (dx * dx + dz * dz > 1.7f || dy < -0.6f || dy > 2f) {
                continue;
            }
            if (i % COLS < COLS - 1) {
                stopBetween(i, i + 1);
            }
            if (i < COUNT - COLS) {
                stopBetween(i, i + COLS);
            }
        }
    }

    private void stopBetween(int a, int b) {
        boolean underFeet = treadDown(a, b);
        for (int p = BodyShield.TORSO; p < parts; p++) {
            if (underFeet && body.isLeg(p)) {
                continue;
            }
            float dx = 0.5f * (x[a] + x[b]) - player.x, dy = 0.5f * (y[a] + y[b]) - player.y, dz = 0.5f * (z[a] + z[b]) - player.z;
            if (!isNear(p, dx, dy, dz)) {
                continue;
            }
            stepToPart[p].transformPosition(dx, dy, dz, now);
            beforeToPart[p].transformPosition(0.5f * (fromX[a] + fromX[b]) - player.beforeX, 0.5f * (fromY[a] + fromY[b]) - player.beforeY,
                    0.5f * (fromZ[a] + fromZ[b]) - player.beforeZ, was);
            if (stopsAt(p, a, 0f)) {
                grid.shift(a, now.x - dx, now.y - dy, now.z - dz);
                grid.shift(b, now.x - dx, now.y - dy, now.z - dz);
            }
        }
    }

    /** @return whether the cloth between two vertices is below the feet */
    private boolean treadDown(int a, int b) {
        float middleX = 0.5f * (x[a] + x[b]), middleZ = 0.5f * (z[a] + z[b]), height = 0.5f * (y[a] + y[b]) - player.y;
        if (!standing || height >= 1.5f || !isBelow(middleX - player.x, height, middleZ - player.z)) {
            return false;
        }
        float floor = Math.min(ground.heightAt(middleX, middleZ) - player.y, TerrainCollider.MARGIN);
        float heightBefore = 0.5f * (fromY[a] + fromY[b]) - player.beforeY;
        if (Math.min(height, heightBefore) >= floor + STEP_HEIGHT) {
            return false;
        }
        if (height > floor) {
            float down = Math.min(TREADING, height - floor);
            grid.shift(a, 0f, -down, 0f);
            grid.shift(b, 0f, -down, 0f);
        }
        return true;
    }

    /**
     * Moves the point {@link #now} to where a part stops it on its way from {@link #was}, and converts it back to a place
     * relative to the player.
     *
     * @param i vertex the point belongs to
     */
    private boolean stopsAt(int p, int i, float room) {
        float[] half = body.halfSize(p);
        float enters = 0f, leaves = 1f;
        int axis = -1;
        boolean inside = true;
        for (int k = 0; k < 3; k++) {
            float size = half[k] + room, from = was.get(k), way = now.get(k) - from;
            boolean between = Math.abs(from) < size;
            inside &= between;
            if (Math.abs(way) < 1.0e-7f) {
                if (!between) {
                    return false;
                }
                continue;
            }
            float in = ((way > 0f ? -size : size) - from) / way, out = ((way > 0f ? size : -size) - from) / way;
            if (in > enters) {
                enters = in;
                axis = k;
            }
            leaves = Math.min(leaves, out);
        }
        if (inside) {
            if (!getOut(p, i, room)) {
                return false;
            }
        } else if (axis < 0 || enters >= leaves) {
            return false;
        } else {
            putOutside(axis, was.get(axis), half[axis] + room);
        }
        fromPart[p].transformPosition(now);
        return true;
    }

    private void putOutside(int axis, float side, float size) {
        now.setComponent(axis, side < 0f ? -size - JUST_OUTSIDE : size + JUST_OUTSIDE);
    }

    /**
     * For cloth that was inside already. Squeezed between the player and a wall it has no room, and comes out on the side of
     * the wall, where it was before. Otherwise this only happens right after a teleport or a sudden pose.
     */
    private boolean getOut(int p, int i, float room) {
        float[] half = body.halfSize(p);
        float shallowest = Float.POSITIVE_INFINITY;
        int axis = 0;
        for (int k = 0; k < 3; k++) {
            float depth = half[k] + room - Math.abs(now.get(k));
            if (depth < 0f) {
                return false;
            }
            if (depth < shallowest) {
                shallowest = depth;
                axis = k;
            }
        }
        float side = now.get(axis);
        if (walls.isPressed(i)) {
            walls.keepPressed(i);
            walls.directionToWall(i, stepToPart[p], was);
            axis = Math.abs(was.x) > Math.abs(was.z) ? 0 : 2;
            side = was.get(axis);
        }
        putOutside(axis, side, half[axis] + room);
        return true;
    }

    /**
     * Getting out of the way of one part can lead into another. Cloth that has nowhere to go stays where it was next to the
     * part that is in its way, and moves along with it.
     */
    private void neverInside(int i, boolean underFeet) {
        for (int tries = 0; tries < 2; tries++) {
            int p = partAround(i, underFeet);
            if (p < 0) {
                return;
            }
            beforeToPart[p].transformPosition(fromX[i] - player.beforeX, fromY[i] - player.beforeY, fromZ[i] - player.beforeZ, was);
            fromPart[p].transformPosition(was);
            x[i] = was.x + player.x;
            y[i] = was.y + player.y;
            z[i] = was.z + player.z;
        }
    }

    /** The body part a vertex is in, or -1. */
    private int partAround(int i, boolean underFeet) {
        float dx = x[i] - player.x, dy = y[i] - player.y, dz = z[i] - player.z;
        for (int p = BodyShield.TORSO; p < parts; p++) {
            if (underFeet && body.isLeg(p) || !isNear(p, dx, dy, dz)) {
                continue;
            }
            stepToPart[p].transformPosition(dx, dy, dz, now);
            float[] half = body.halfSize(p);
            if (Math.abs(now.x) < half[0] && Math.abs(now.y) < half[1] && Math.abs(now.z) < half[2]) {
                return p;
            }
        }
        return -1;
    }
}
