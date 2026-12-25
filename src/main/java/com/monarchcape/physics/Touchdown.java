package com.monarchcape.physics;

import net.minecraft.util.Mth;

import static com.monarchcape.physics.CapeSimulation.COLS;
import static com.monarchcape.physics.CapeSimulation.NODE_COUNT;
import static com.monarchcape.physics.CapeSimulation.ROWS;
import static com.monarchcape.physics.ClothMath.distance;
import static com.monarchcape.physics.ClothMath.easing;
import static com.monarchcape.physics.ClothMath.smooth;

/**
 * Where a flying cape meets the ground. Close above it most of the cape would hang below, so what reaches the ground runs on
 * along it and the cape keeps its length. Pushed straight up instead, the cloth would pile up in one spot.
 *
 * A cape can lie down forwards or backwards, but not along its own width: that would put all columns on top of each other.
 * So all of it is taken along in one direction, and on the ground every row is laid out straight across that.
 */
final class Touchdown {
    /** How far the cape has to lean over to the other side, as a sine, before it lies down on that side. */
    private static final float TIPS_OVER = 0.35f;
    private static final float TURNING_RATE = 6f;
    /** How much further one column can be taken along than the next, for each block between them. */
    private static final float MOST_SLANT = 0.4f;
    /** Height above the ground at which the cloth hangs freely. */
    private static final float OFF_GROUND = 0.2f;
    /** How far a row on the ground can lead along the cape instead of across it, as a sine. */
    private static final float MOST_SKEW = 0.7f;
    private static final int MIDDLE = COLS / 2;

    private final TerrainCollider terrain;
    /** Heading in which the cape lies down, whose direction is (sin, -cos), and the side of the cape this is on, 1 or -1. */
    private float heading, side;
    private float sin, cos;
    /** How far each vertex is taken along. */
    private final float[] taken = new float[NODE_COUNT];
    /** For the vertices of a row: whether they lie, 0 to 1, where they are along and across that heading, and where they lie. */
    private final float[] lies = new float[COLS], ahead = new float[COLS], aside = new float[COLS];
    private final float[] laidAhead = new float[COLS], laidAside = new float[COLS];

    Touchdown(TerrainCollider terrain) {
        this.terrain = terrain;
    }

    void reset() {
        side = 0f;
    }

    /**
     * @param away   heading in which the cape leads away from the player
     * @param weight 0 to 1, how much of the cape is in the air
     */
    void lay(float[] rx, float[] ry, float[] rz, float away, float weight, float dt) {
        aim(rx, rz, away, dt);
        boolean touches = false;
        for (int c = 0; c < COLS; c++) {
            touches |= runOn(c, rx, ry, rz);
        }
        if (!touches) {
            return;
        }
        takeNeighboursAlong(rx, ry, rz);
        for (int first = COLS; first < NODE_COUNT; first += COLS) {
            layRow(first, rx, ry, rz, weight);
        }
    }

    /** Works out on which side the cape lies down: away from the player, but at least as much across the rows as along them. */
    private void aim(float[] rx, float[] rz, float away, float dt) {
        float acrossX = 0f, acrossZ = 0f;
        for (int i = COLS * (ROWS / 3); i < NODE_COUNT; i += COLS) {
            acrossX += rx[i + COLS - 1] - rx[i];
            acrossZ += rz[i + COLS - 1] - rz[i];
        }
        float outwards = (float) Math.atan2(acrossZ, acrossX); // At right angles to the rows, out of the back of a straight cape
        float off = TrainLinks.wrap(away - outwards);
        boolean fresh = side == 0f;
        if (fresh || Mth.cos(off) * side < -TIPS_OVER) {
            side = Mth.cos(off) < 0f ? -1f : 1f;
        }
        float straight = side > 0f ? outwards : outwards + Mth.PI;
        float aim = straight + Mth.clamp(TrainLinks.wrap(away - straight), -0.25f * Mth.PI, 0.25f * Mth.PI);
        heading = fresh ? aim : heading + TrainLinks.wrap(aim - heading) * easing(TURNING_RATE, dt);
        sin = Mth.sin(heading);
        cos = Mth.cos(heading);
    }

    /** @return whether the column reaches the ground */
    private boolean runOn(int c, float[] rx, float[] ry, float[] rz) {
        float y = ry[c], on = 0f;
        boolean reached = false;
        taken[c] = 0f;
        for (int i = c + COLS; i < NODE_COUNT; i += COLS) {
            int above = i - COLS;
            float floor = terrain.drapedHeightAt(rx[i] + sin * on, rz[i] - cos * on);
            if (!reached && ry[i] >= floor) {
                y = ry[i];
            } else {
                reached = true;
                float dx = rx[i] - rx[above], dz = rz[i] - rz[above], length = distance(rx, ry, rz, i, above);
                float down = Mth.clamp(y - Math.max(floor, ry[i]), -length, length);
                float ahead = dx * sin - dz * cos, aside = dx * cos + dz * sin;
                on += Mth.sqrt(Math.max(0f, length * length - down * down - aside * aside)) - ahead;
                y = Math.max(y - down, terrain.drapedHeightAt(rx[i] + sin * on, rz[i] - cos * on));
            }
            taken[i] = on;
        }
        return reached;
    }

    /** The columns are woven together, so one that reaches the ground earlier takes those beside it along. */
    private void takeNeighboursAlong(float[] rx, float[] ry, float[] rz) {
        for (int i = COLS + 1; i < NODE_COUNT; i++) {
            if (i % COLS > 0) {
                taken[i] = Math.max(taken[i], taken[i - 1] - MOST_SLANT * distance(rx, ry, rz, i, i - 1));
            }
        }
        for (int i = NODE_COUNT - 2; i >= COLS; i--) {
            if (i % COLS < COLS - 1) {
                taken[i] = Math.max(taken[i], taken[i + 1] - MOST_SLANT * distance(rx, ry, rz, i, i + 1));
            }
        }
    }

    private void layRow(int first, float[] rx, float[] ry, float[] rz, float weight) {
        for (int c = 0; c < COLS; c++) {
            int i = first + c;
            float x = rx[i] + sin * taken[i], z = rz[i] - cos * taken[i];
            lies[c] = 1f - smooth((ry[i] - terrain.drapedHeightAt(x, z)) / OFF_GROUND);
            ahead[c] = x * sin - z * cos;
            aside[c] = x * cos + z * sin;
        }
        spreadOut(first, rx, ry, rz);
        for (int c = 0; c < COLS; c++) {
            int i = first + c;
            float along = Mth.lerp(lies[c], ahead[c], laidAhead[c]), across = Mth.lerp(lies[c], aside[c], laidAside[c]);
            rx[i] = Mth.lerp(weight, rx[i], along * sin + across * cos);
            rz[i] = Mth.lerp(weight, rz[i], across * sin - along * cos);
            ry[i] += weight * Math.max(0f, terrain.drapedHeightAt(rx[i], rz[i]) - ry[i]);
        }
    }

    /** Works out where a row lies: as wide as its cloth is, not in curves that would lead it back over itself. */
    private void spreadOut(int first, float[] rx, float[] ry, float[] rz) {
        laidAhead[MIDDLE] = laidAside[MIDDLE] = 0f;
        for (int to = -1; to <= 1; to += 2) {
            for (int c = MIDDLE + to; c >= 0 && c < COLS; c += to) {
                float cloth = distance(rx, ry, rz, first + c, first + c - to), most = MOST_SKEW * cloth;
                float skew = Mth.clamp(ahead[c] - ahead[c - to], -most, most);
                laidAhead[c] = laidAhead[c - to] + skew;
                laidAside[c] = laidAside[c - to] + side * to * Mth.sqrt(cloth * cloth - skew * skew);
            }
        }
        float moveAhead = 0f, moveAside = 0f, lying = 1.0e-4f;
        for (int c = 0; c < COLS; c++) {
            moveAhead += lies[c] * (ahead[c] - laidAhead[c]);
            moveAside += lies[c] * (aside[c] - laidAside[c]);
            lying += lies[c];
        }
        for (int c = 0; c < COLS; c++) {
            laidAhead[c] += moveAhead / lying;
            laidAside[c] += moveAside / lying;
        }
    }
}
