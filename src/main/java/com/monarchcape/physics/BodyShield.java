package com.monarchcape.physics;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;

/**
 * Keeps the cloth behind the player's actual animated pose (swinging limbs, crouching, hero poses).
 *
 * The posed body parts become a depth field seen from behind (model space: +y down, +z out of the back). It gives, for
 * every position across the back, how far back the cloth has to be. Outside the silhouette the depth falls off along a
 * steep ramp instead of ending abruptly, so the push changes gradually as cloth or limbs move and never pops.
 */
public final class BodyShield {
    private static final float CELL = 0.06f;
    private static final float MIN_X = -1.8f;
    private static final float MIN_Y = -1.5f;
    private static final int GRID_W = 61;
    private static final int GRID_H = 64;
    private static final float SAMPLE_STEP = 0.045f;
    private static final float RAMP_FLAT = 0.07f;
    private static final float RAMP_SLOPE = 3.0f;
    private static final float EMPTY = -1000f;
    /** Cloth further back than HELD_DEPTH moves behind the body at once; from FREE_DEPTH on only the spring moves it. */
    private static final float HELD_DEPTH = -2.0f;
    private static final float FREE_DEPTH = -5.0f;
    private static final float SPRING = 20f;

    private final float[] depth = new float[GRID_W * GRID_H];
    private final Matrix4f modelToOrigin = new Matrix4f();
    private final Matrix4f originToModel = new Matrix4f();
    private final Vector3f tmp = new Vector3f();

    private final float[] mx = new float[CapeSimulation.NODE_COUNT];
    private final float[] my = new float[CapeSimulation.NODE_COUNT];
    private final float[] mz = new float[CapeSimulation.NODE_COUNT];
    private final float[] push = new float[CapeSimulation.NODE_COUNT];
    private final float[] pushSpeed = new float[CapeSimulation.NODE_COUNT];
    private final FaceSampler sampler = new FaceSampler();

    private boolean active = false;
    private boolean rampsBuilt = false;

    /** Starts a new pose. Matrices convert between model space and the entity-relative space the cloth lives in. */
    public void begin(Matrix4f modelToOrigin, Matrix4f originToModel) {
        this.modelToOrigin.set(modelToOrigin);
        this.originToModel.set(originToModel);
        Arrays.fill(depth, EMPTY);
        active = true;
        rampsBuilt = false;
    }

    /** Adds one posed body part. The box is in model pixels (1/16) local to the part, as in the vanilla player mesh. */
    public void addBox(Matrix4f partToModel, float x0, float y0, float z0, float x1, float y1, float z1, float inflate) {
        x0 = (x0 - inflate) / 16f; y0 = (y0 - inflate) / 16f; z0 = (z0 - inflate) / 16f;
        x1 = (x1 + inflate) / 16f; y1 = (y1 + inflate) / 16f; z1 = (z1 + inflate) / 16f;
        int nx = (int) Math.ceil((x1 - x0) / SAMPLE_STEP);
        int ny = (int) Math.ceil((y1 - y0) / SAMPLE_STEP);
        int nz = (int) Math.ceil((z1 - z0) / SAMPLE_STEP);
        for (int ix = 0; ix <= nx; ix++) {
            float x = x0 + (x1 - x0) * ix / nx;
            for (int iy = 0; iy <= ny; iy++) {
                float y = y0 + (y1 - y0) * iy / ny;
                boolean onSide = ix == 0 || ix == nx || iy == 0 || iy == ny;
                for (int iz = 0; iz <= nz; iz += onSide ? 1 : nz) {
                    addSample(partToModel, x, y, z0 + (z1 - z0) * iz / nz);
                }
            }
        }
    }

    private void addSample(Matrix4f partToModel, float x, float y, float z) {
        partToModel.transformPosition(x, y, z, tmp);
        float gx = (tmp.x - MIN_X) / CELL, gy = (tmp.y - MIN_Y) / CELL;
        int x0 = (int) Math.floor(gx), y0 = (int) Math.floor(gy);
        for (int ny = Math.max(0, y0); ny <= Math.min(GRID_H - 1, y0 + 1); ny++) {
            for (int nx = Math.max(0, x0); nx <= Math.min(GRID_W - 1, x0 + 1); nx++) {
                float dx = (nx - gx) * CELL, dy = (ny - gy) * CELL;
                float value = tmp.z - RAMP_SLOPE * Math.max(0f, (float) Math.sqrt(dx * dx + dy * dy) - RAMP_FLAT);
                int node = ny * GRID_W + nx;
                if (value > depth[node]) depth[node] = value;
            }
        }
    }

    /** Extends the silhouette outwards as a ramp, with a two-pass distance transform. */
    private void buildRamps() {
        float straight = RAMP_SLOPE * CELL, diagonal = straight * 1.4142f;
        for (int y = 0; y < GRID_H; y++) {
            for (int x = 0; x < GRID_W; x++) {
                int n = y * GRID_W + x;
                float v = depth[n];
                if (x > 0) v = Math.max(v, depth[n - 1] - straight);
                if (y > 0) {
                    v = Math.max(v, depth[n - GRID_W] - straight);
                    if (x > 0) v = Math.max(v, depth[n - GRID_W - 1] - diagonal);
                    if (x < GRID_W - 1) v = Math.max(v, depth[n - GRID_W + 1] - diagonal);
                }
                depth[n] = v;
            }
        }
        for (int y = GRID_H - 1; y >= 0; y--) {
            for (int x = GRID_W - 1; x >= 0; x--) {
                int n = y * GRID_W + x;
                float v = depth[n];
                if (x < GRID_W - 1) v = Math.max(v, depth[n + 1] - straight);
                if (y < GRID_H - 1) {
                    v = Math.max(v, depth[n + GRID_W] - straight);
                    if (x < GRID_W - 1) v = Math.max(v, depth[n + GRID_W + 1] - diagonal);
                    if (x > 0) v = Math.max(v, depth[n + GRID_W - 1] - diagonal);
                }
                depth[n] = v;
            }
        }
        rampsBuilt = true;
    }

    private float depthAt(float x, float y) {
        float gx = (x - MIN_X) / CELL, gy = (y - MIN_Y) / CELL;
        int x0 = (int) Math.floor(gx), y0 = (int) Math.floor(gy);
        if (x0 < 0 || y0 < 0 || x0 >= GRID_W - 1 || y0 >= GRID_H - 1) {
            return Float.NEGATIVE_INFINITY;
        }
        float fx = gx - x0, fy = gy - y0;
        int n = y0 * GRID_W + x0;
        return (depth[n] * (1 - fx) + depth[n + 1] * fx) * (1 - fy) + (depth[n + GRID_W] * (1 - fx) + depth[n + GRID_W + 1] * fx) * fy;
    }

    /** Forgets the current pushes, for when the cloth restarts from its rest shape. */
    void reset() {
        Arrays.fill(push, 0f);
        Arrays.fill(pushSpeed, 0f);
    }

    /**
     * Moves the cloth behind the body. Cloth that was blown far in front is brought around by a critically damped
     * spring, because moving it all the way back in one frame would look like it exploded.
     */
    void resolve(float[] rx, float[] ry, float[] rz, float dt) {
        if (!active) {
            return;
        }
        if (!rampsBuilt) {
            buildRamps();
        }
        for (int i = 0; i < mx.length; i++) {
            originToModel.transformPosition(rx[i], ry[i], rz[i], tmp);
            mx[i] = tmp.x;
            my[i] = tmp.y;
            mz[i] = tmp.z;
        }
        float[] required = sampler.maxOverFaces(mx, my, this::depthAt);
        float decay = (float) Math.exp(-SPRING * dt);
        for (int i = CapeSimulation.COLS; i < mx.length; i++) { // Row 0 is pinned to the shoulders
            float target = Math.max(0f, required[i] - mz[i]);
            float offset = push[i] - target;
            float impulse = (pushSpeed[i] + SPRING * offset) * dt;
            push[i] = target + (offset + impulse) * decay;
            pushSpeed[i] = (pushSpeed[i] - SPRING * impulse) * decay;

            // Close to the body the distance is short, so follow swinging limbs at once instead of lagging into them
            float t = Math.clamp((mz[i] - FREE_DEPTH) / (HELD_DEPTH - FREE_DEPTH), 0f, 1f);
            float move = Math.max(push[i], target * t * t * (3f - 2f * t));
            if (move > 1.0e-4f) {
                modelToOrigin.transformPosition(mx[i], my[i], mz[i] + move, tmp);
                rx[i] = tmp.x;
                ry[i] = tmp.y;
                rz[i] = tmp.z;
            }
        }
    }
}
