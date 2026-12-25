package com.monarchcape.physics;

import com.monarchcape.config.MonarchCapeConfig;
import net.minecraft.util.Mth;
import org.joml.Vector3f;

import static com.monarchcape.physics.CapeRigs.JOINTS;
import static com.monarchcape.physics.CapeRigs.SPINES;
import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.NODE_COUNT;
import static com.monarchcape.physics.CapeSimulation.ROWS;
import static com.monarchcape.physics.CapeSimulation.idx;
import static com.monarchcape.physics.ClothMath.interpolate;
import static com.monarchcape.physics.ClothMath.newPoints;

/**
 * The fine shape of the train. Five joints are too few for its tight turns next to the player. The bones carry the motion;
 * this adds the difference between the chain and the coarse curve through its five joints.
 */
final class TrainDetail {
    /** The train follows rough ground about as softly as the bones do, or it would jerk at every edge. */
    private static final float STIFFNESS = 17f;
    private static final float LEAST_WEIGHT = 0.01f;
    /** Around a fold the rows move closer together, because the loop is narrower than two of them. */
    private static final float ROWS_AT_FOLD = 5f;
    private static final float CLOSENESS_AT_FOLD = 0.7f;

    /** How much each row is bunched up where the train turns around the player, and how much spare cloth it has, 0 to 1. */
    final float[] gathering = new float[ROWS];
    final float[] slack = new float[ROWS];
    /** 0 to 1, how much of the waves is left at each vertex. A tight loop has no room for them. */
    final float[] smoothness = new float[NODE_COUNT];

    private final GroundTrain train;
    private final SoftOffsets offsets = new SoftOffsets(NODE_COUNT);
    /** The joints of the cape stretched out straight on flat ground, and where the train takes them. */
    private final Vector3f[][] flatJoints = newPoints(SPINES, JOINTS), trainJoints = newPoints(SPINES, JOINTS);
    /** The vertices of the straight cape. */
    private final float[] flatX = new float[NODE_COUNT], flatY = new float[NODE_COUNT], flatZ = new float[NODE_COUNT];
    private final SpineCurves curves = new SpineCurves();
    /** The vertices of a row on the curve through the joints of the train. */
    private final float[] coarseX = new float[COLS], coarseY = new float[COLS], coarseZ = new float[COLS];
    private final Vector3f middle = new Vector3f(), fine = new Vector3f();
    /** Row of each column, with a fraction, at which the cape is folded over. */
    private final float[] foldRow = new float[COLS];

    TrainDetail(GroundTrain train) {
        this.train = train;
    }

    /** @param weight 0 to 1, how much of the cape lies on the ground */
    void addTo(float[] rx, float[] ry, float[] rz, MonarchCapeConfig cfg, float weight, float dt) {
        boolean lies = weight >= LEAST_WEIGHT;
        measure(cfg);
        if (lies) {
            placeJoints();
            findFoldRows();
        }
        for (int r = 1; r < ROWS; r++) {
            interpolate(flatJoints[SPINES / 2], (float) r / (ROWS - 1), middle);
            float behind = middle.z;
            gathering[r] = weight * CapeSimulation.belowCollar(r) * train.gatheringAt(behind);
            float onFloor = Mth.clamp(behind - 0.8f, 0f, 1f); // Next to the back a hump would go through the player
            slack[r] = weight * onFloor * Mth.sqrt(train.slackAt(behind));
            if (lies) {
                aimRow(r, weight);
            } else {
                offsets.fade(idx(0, r), idx(COLS, r));
            }
        }
        offsets.step(STIFFNESS, dt);
        for (int i = COLS; i < NODE_COUNT; i++) {
            rx[i] += offsets.x[i];
            ry[i] += offsets.y[i];
            rz[i] += offsets.z[i];
        }
    }

    /** Lays out the straight cape. It only changes with the settings. */
    private void measure(MonarchCapeConfig cfg) {
        boolean changed = false;
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                float[] rig = CapeRigs.GROUND[s][j];
                Vector3f joint = flatJoints[s][j];
                float x = rig[0] * cfg.scaleWidth, z = CapeRigs.behind(rig, cfg.scaleLength);
                changed |= joint.x != x || joint.y != rig[1] || joint.z != z;
                joint.set(x, rig[1], z);
            }
        }
        for (int r = 0; r < ROWS && changed; r++) {
            curves.layRow(flatJoints, r, flatX, flatY, flatZ, idx(0, r));
        }
    }

    private void placeJoints() {
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                Vector3f joint = flatJoints[s][j];
                train.place(joint.x, joint.y, joint.z, trainJoints[s][j]);
            }
        }
    }

    private void findFoldRows() {
        for (int c = 0; c < COLS && train.looped() > 0f; c++) {
            foldRow[c] = rowBehind(c, train.foldBehind());
        }
    }

    /** Row, with a fraction, of a column at a distance behind the player on the straight cape. */
    private float rowBehind(int col, float behind) {
        int r = 1;
        while (r < ROWS - 1 && flatZ[idx(col, r)] < behind) {
            r++;
        }
        float from = flatZ[idx(col, r - 1)], to = flatZ[idx(col, r)];
        return r - 1 + Mth.clamp((behind - from) / Math.max(1.0e-4f, to - from), 0f, 1f);
    }

    private void aimRow(int r, float weight) {
        curves.layRow(trainJoints, r, coarseX, coarseY, coarseZ, 0);
        float looped = train.looped();
        for (int c = 0; c < COLS; c++) {
            int i = idx(c, r);
            float position = r;
            smoothness[i] = 1f;
            if (looped > 0f) {
                float away = r - foldRow[c];
                float close = looped * (float) Math.exp(-away * away / (ROWS_AT_FOLD * ROWS_AT_FOLD));
                position = Mth.clamp(r - away * CLOSENESS_AT_FOLD * close, 0f, ROWS - 1);
                smoothness[i] = 1f - 0.9f * close;
            }
            int above = Math.min(ROWS - 2, (int) position), a = idx(c, above), b = a + COLS;
            float t = position - above;
            train.place(Mth.lerp(t, flatX[a], flatX[b]), Mth.lerp(t, flatY[a], flatY[b]), Mth.lerp(t, flatZ[a], flatZ[b]), fine);
            offsets.aim(i, fine.x - coarseX[c], fine.y - coarseY[c], fine.z - coarseZ[c], weight);
        }
    }
}
