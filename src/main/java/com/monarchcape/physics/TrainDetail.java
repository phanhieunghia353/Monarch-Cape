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
    private final Vector3f[] row = newPoints(SPINES);
    private final Vector3f coarse = new Vector3f(), fine = new Vector3f();
    /** Row of each column, with a fraction, at which the cape is folded over. */
    private final float[] foldRow = new float[COLS];

    TrainDetail(GroundTrain train) {
        this.train = train;
    }

    /** @param weight 0 to 1, how much of the cape lies on the ground */
    void addTo(float[] rx, float[] ry, float[] rz, MonarchCapeConfig cfg, float weight, float dt) {
        boolean lies = weight >= LEAST_WEIGHT;
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                float[] rig = CapeRigs.GROUND[s][j];
                flatJoints[s][j].set(rig[0] * cfg.scaleWidth, rig[1], rig[2] * cfg.scaleLength);
            }
        }
        if (lies) {
            layFlat();
            findFoldRows();
        }
        for (int r = 1; r < ROWS; r++) {
            interpolate(flatJoints[SPINES / 2], (float) r / (ROWS - 1), coarse);
            float behind = coarse.z, belowCollar = CapeSimulation.belowCollar(r);
            gathering[r] = weight * belowCollar * train.gatheringAt(behind);
            float onFloor = Mth.clamp(behind - 0.8f, 0f, 1f); // Next to the back a hump would go through the player
            slack[r] = weight * onFloor * Mth.sqrt(train.slackAt(behind));
            if (lies) {
                aimRow(r, belowCollar * train.stackedHeightAt(behind), weight);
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

    private void layFlat() {
        for (int s = 0; s < SPINES; s++) {
            for (int j = 0; j < JOINTS; j++) {
                Vector3f joint = flatJoints[s][j];
                train.place(joint.x, joint.y, joint.z, trainJoints[s][j]);
            }
        }
        for (int r = 0; r < ROWS; r++) {
            for (int s = 0; s < SPINES; s++) {
                interpolate(flatJoints[s], (float) r / (ROWS - 1), row[s]);
            }
            for (int c = 0; c < COLS; c++) {
                interpolate(row, (float) c / (COLS - 1), coarse);
                int i = idx(c, r);
                flatX[i] = coarse.x;
                flatY[i] = coarse.y;
                flatZ[i] = coarse.z;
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

    /** @param raised height of the row where it lies on top of another part of the train */
    private void aimRow(int r, float raised, float weight) {
        for (int s = 0; s < SPINES; s++) {
            interpolate(trainJoints[s], (float) r / (ROWS - 1), row[s]);
        }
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
            interpolate(row, (float) c / (COLS - 1), coarse);
            offsets.aim(i, fine.x - coarse.x, fine.y - coarse.y + raised, fine.z - coarse.z, weight);
        }
    }
}
