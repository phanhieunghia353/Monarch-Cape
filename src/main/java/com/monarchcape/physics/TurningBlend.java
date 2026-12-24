package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Arrays;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;

/**
 * Takes the cape from one shape to another by turning it link by link, starting at the collar.
 *
 * Moving every point in a straight line would squeeze the cape together half way between two shapes that lie far apart.
 * Turned links keep their length and width, and a cape that has to show its other side rolls over instead of passing
 * through itself.
 */
final class TurningBlend {
    private static final int MIDDLE = SPINES / 2;
    /** Radians per second, and per second squared. */
    private static final float FASTEST_TURN = 2.1f;
    private static final float QUICKENING = 5f;

    /** How far every joint has gone from the first shape to the second. */
    private final float[] weight = new float[JOINTS];
    private final float[] speed = new float[JOINTS];
    /** Axis times angle that turns the first shape into the second. */
    private final Vector3f[] turn = ClothMath.newPoints(JOINTS);
    private final Vector3f middle = new Vector3f(), lastFrom = new Vector3f(), lastTo = new Vector3f();
    private final Vector3f along = new Vector3f(), across = new Vector3f(), up = new Vector3f();
    private final Vector3f linkFrom = new Vector3f(), linkTo = new Vector3f(), inFrom = new Vector3f(), inTo = new Vector3f();
    private final Vector3f other = new Vector3f();
    private final Matrix3f axes = new Matrix3f();
    private final Quaternionf from = new Quaternionf(), to = new Quaternionf(), between = new Quaternionf();
    private final Quaternionf turned = new Quaternionf(), relative = new Quaternionf();
    private boolean fresh = true;
    private final boolean opensLate;

    /** @param opensLate whether the cape keeps its width until it has turned half way */
    TurningBlend(boolean opensLate) {
        this.opensLate = opensLate;
    }

    void reset() {
        fresh = true;
    }

    /**
     * Replaces the first shape by the one in between.
     *
     * @param wanted 0 to 1 for each joint, how much of the second shape there should be. It gets there in its own time.
     */
    void blend(Vector3f[][] shape, Vector3f[][] second, float[] wanted, float dt) {
        if (fresh) {
            System.arraycopy(wanted, 0, weight, 0, JOINTS);
            Arrays.fill(speed, 0f);
        }
        middle.set(shape[MIDDLE][0]);
        lastFrom.set(middle);
        lastTo.set(second[MIDDLE][0]);
        from.identity();
        to.identity();
        for (int j = 1; j < JOINTS; j++) {
            linkFrom.set(shape[MIDDLE][j]).sub(lastFrom);
            linkTo.set(second[MIDDLE][j]).sub(lastTo);
            lastFrom.set(shape[MIDDLE][j]);
            lastTo.set(second[MIDDLE][j]);
            facing(shape, j, linkFrom, from);
            facing(second, j, linkTo, to);
            findTurn(j);
            advance(j, wanted[j], dt);

            float w = weight[j];
            float wide = opensLate ? ClothMath.smooth(2f * w - 1f) : w;
            float angle = turn[j].length();
            if (angle > 1.0e-5f) {
                turned.rotationAxis(angle * w, turn[j].x / angle, turn[j].y / angle, turn[j].z / angle).mul(from, between);
            } else {
                between.set(from);
            }
            from.transformInverse(linkFrom);
            to.transformInverse(linkTo);
            linkFrom.lerp(linkTo, w);
            between.transform(linkFrom);
            middle.add(linkFrom);
            // Cloth that has not been lifted yet lies where it lay
            float lies = 1f - Math.min(1f, 5f * w), there = Math.max(0f, 5f * w - 4f);
            middle.lerp(lastFrom, lies);
            middle.lerp(lastTo, there);
            for (int s = 0; s < SPINES; s++) {
                from.transformInverse(shape[s][j].sub(lastFrom, inFrom));
                to.transformInverse(second[s][j].sub(lastTo, inTo));
                between.transform(inFrom.lerp(inTo, wide));
                shape[s][j].set(middle).add(inFrom);
            }
        }
        fresh = false;
    }

    /** Rotation of the cloth at a joint: x across, z along the cape. Kept from the joint before where it says nothing. */
    private void facing(Vector3f[][] shape, int j, Vector3f link, Quaternionf out) {
        across.set(shape[SPINES - 1][j]).sub(shape[0][j]);
        along.set(link);
        if (along.lengthSquared() < 1.0e-6f || across.lengthSquared() < 1.0e-6f) {
            return;
        }
        along.normalize();
        across.fma(-across.dot(along), along);
        if (across.lengthSquared() < 1.0e-4f) {
            return;
        }
        across.normalize();
        along.cross(across, up);
        axes.set(across, up, along);
        out.setFromNormalized(axes);
    }

    /** Half a turn can go either way. A joint goes on in the direction it has started, or follows the one before it. */
    private void findTurn(int j) {
        to.mul(from.conjugate(relative), relative);
        if (relative.w < 0f) {
            relative.set(-relative.x, -relative.y, -relative.z, -relative.w);
        }
        float sin = Mth.sqrt(relative.x * relative.x + relative.y * relative.y + relative.z * relative.z);
        float angle = 2f * (float) Math.atan2(sin, relative.w);
        boolean started = !fresh && weight[j] > 0.02f && weight[j] < 0.98f;
        Vector3f likely = started || j == 1 ? turn[j] : turn[j - 1];
        up.set(likely);
        if (sin < 1.0e-5f) {
            turn[j].zero();
            return;
        }
        turn[j].set(relative.x, relative.y, relative.z).mul(angle / sin);
        if (angle > 1.2f) {
            turn[j].mul((angle - Mth.TWO_PI) / angle, other);
            if (other.distanceSquared(up) < turn[j].distanceSquared(up) - 0.5f) {
                turn[j].set(other);
            }
        }
    }

    private void advance(int j, float wanted, float dt) {
        float angle = Math.max(0.6f, turn[j].length());
        float left = wanted - weight[j];
        float most = Math.min(FASTEST_TURN / angle, Mth.sqrt(2f * QUICKENING / angle * Math.abs(left)));
        float aim = Mth.clamp(left * 12f, -most, most);
        speed[j] += Mth.clamp(aim - speed[j], -QUICKENING / angle * dt, QUICKENING / angle * dt);
        if (Math.abs(aim) < Math.abs(speed[j])) { // Stops in time
            speed[j] = aim;
        }
        weight[j] = Mth.clamp(weight[j] + speed[j] * dt, 0f, 1f);
    }
}
