package com.monarchcape.physics;

import net.minecraft.util.Mth;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.BELOW_SHOULDERS;
import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;
import static com.monarchcape.physics.ClothGrid.ROWS;
import static com.monarchcape.physics.ClothGrid.down;
import static com.monarchcape.physics.ClothGrid.left;
import static com.monarchcape.physics.ClothGrid.right;
import static com.monarchcape.physics.ClothGrid.sumOfNeighbours;

/**
 * The cloth itself. The shapes worked out by {@link CapeSimulation} only pull at it; it has weight, so it follows them
 * smoothly even when they change at once, and there are places it never goes: through the player, the ground, a wall or
 * itself. Where the player stands on it, it stays.
 *
 * Every step starts from cloth that touches nothing it should not, and no thread can move further than contact is checked
 * for. So nothing ever has to be pushed back out of a wrong place, which is where a cape used to pop.
 */
final class CapeCloth {
    private static final float LONGEST_STEP = 1f / 70f;
    private static final int MOST_STEPS = 6;
    private static final int PASSES = 4;
    /** Passes in which layers of cloth push each other apart. */
    private static final int LAYER_PASSES = 2;
    /** How fast cloth closes in on its shape: per second for small distances, and at most in blocks per second. */
    private static final float PULL = 7f;
    private static final float FASTEST_PULL = 3.5f;
    /** Blocks per second that the shape may move against the player with the cloth keeping up at once. */
    private static final float FASTEST_SHAPE = 26f;
    /** Blocks per second squared. The lower, the heavier the cloth. */
    private static final float STRENGTH = 60f;
    private static final float RESPONSE = 60f;
    /** Blocks per second at which cloth sinks that nothing but the cloth above it holds. */
    private static final float SINKING = 3f;
    private static final float SMOOTHING = 0.3f;
    /** Of cloth that no shape pulls at. Along the cape it is the part of the way to go in a step, across it the weight against staying. */
    private static final float STIFFNESS = 0.15f;
    private static final float ROW_STIFFNESS = 4f;
    private static final int ROWS_TURNING_ALONG = 14;
    /** Blocks per step beyond which cloth is on its way somewhere and does not tremble. */
    private static final float LARGEST_TREMBLE = 0.03f;

    private static final float WIDTH_RATE = 1.6f;
    private static final float MOST_STRETCH = 1.06f;
    private static final float MOST_SQUEEZE = 0.6f;
    private static final float SHARPEST_BEND = 0.75f;

    /** Cylinder that cloth goes around, and how far ahead it aims, as an angle of 50 degrees. */
    private static final float PLAYER_RADIUS = 0.42f;
    private static final float WAY_COS = 0.643f;
    private static final float WAY_SIN = 0.766f;
    private static final float SECONDS_TO_FORGET_WAY = 0.3f;

    private final ClothGrid grid = new ClothGrid();
    private final ClothSize size;
    private final PlayerPath player = new PlayerPath();
    private final LayerContact layers = new LayerContact(grid);
    private final GroundContact ground;
    private final WallContact walls;
    private final BodyContact body;

    private final float[] x = grid.x, y = grid.y, z = grid.z;
    private final float[] shapeX = grid.shapeX, shapeY = grid.shapeY, shapeZ = grid.shapeZ;
    private final float[] lastShapeX = grid.lastShapeX, lastShapeY = grid.lastShapeY, lastShapeZ = grid.lastShapeZ;
    /** Seen from the player. How flying drags the cape along is part of its shape already. */
    private final float[] vx = new float[COUNT], vy = new float[COUNT], vz = new float[COUNT];
    /** Length of the thread to the next column and to the next row. */
    private final float[] across = new float[COUNT], along = new float[COUNT];
    /** Lengths between which the threads do not pull. They never pull against the shape. */
    private final float[] narrowest = new float[COUNT], widest = new float[COUNT], shortest = new float[COUNT], longest = new float[COUNT];
    /** Where each vertex would have got to in this step with nothing in its way. */
    private final float[] freeX = new float[COUNT], freeY = new float[COUNT], freeZ = new float[COUNT];
    /** How far each vertex has turned with the shoulders in this step. */
    private final float[] turnedX = new float[COUNT], turnedZ = new float[COUNT];
    /** How far each vertex is from its shape, or has been moved by contact. */
    private final float[] awayX = new float[COUNT], awayY = new float[COUNT], awayZ = new float[COUNT];
    /** While a row is straightened, how much of each place comes from the next one. */
    private final float[] towardsNext = new float[COLS];
    /** How far each vertex moved in the last step, and how freely it moves, 0 to 1. */
    private final float[] movedX = new float[COUNT], movedY = new float[COUNT], movedZ = new float[COUNT], freedom = new float[COUNT];

    private float lastYaw;
    /** Which way cloth goes around the player: 1 or -1, or 0 while none has to. */
    private float around;
    private float sinceBehind;
    private boolean fresh = true;

    CapeCloth(TerrainCollider terrain, BodyShield shield, ClothSize size) {
        this.size = size;
        ground = new GroundContact(grid, player, terrain);
        walls = new WallContact(grid, player, terrain.walls());
        body = new BodyContact(grid, player, shield, ground, walls);
    }

    void reset() {
        fresh = true;
    }

    void translate(float dx, float dy, float dz) {
        grid.translate(dx, dy, dz);
        player.translate(dx, dy, dz);
    }

    /**
     * Moves the cloth on by one frame.
     *
     * @param rx       the shape that pulls at the cloth, relative to the player; replaced by where the cloth is
     * @param playerX  where the player is, in the coordinates of the cloth
     * @param standing whether the player stands on the ground
     */
    void step(float[] rx, float[] ry, float[] rz, float playerX, float playerY, float playerZ, float bodyYaw, boolean standing, float dt) {
        for (int i = 0; i < COUNT; i++) {
            shapeX[i] = rx[i] + playerX;
            shapeY[i] = ry[i] + playerY;
            shapeZ[i] = rz[i] + playerZ;
        }
        player.setEnd(playerX, playerY, playerZ);
        body.beginFrame(standing, fresh);
        if (fresh) {
            settle(bodyYaw);
        }
        player.measureSpeed(dt);
        walls.findCaught();
        followWidth(dt);
        findWayAround(dt);

        int steps = Mth.clamp(Mth.ceil(dt / LONGEST_STEP), 1, MOST_STEPS);
        float turn = Mth.wrapDegrees(bodyYaw - lastYaw) * Mth.DEG_TO_RAD / steps;
        for (int s = 1; s <= steps; s++) {
            float before = (float) (s - 1) / steps, after = (float) s / steps;
            player.moveTo(before, after);
            body.moveTo(before, after, turn);
            grid.remember();
            pull(after, dt, steps);
            turnWithShoulders(turn);
            smooth(after);
            grid.updateNormals();
            layers.beginStep(across, along);
            holdInPlace();
            calm();
            loseSpeed(steps / dt);
        }

        lastYaw = bodyYaw;
        player.startAtEnd();
        body.endFrame();
        grid.rememberShape();
        for (int i = 0; i < COUNT; i++) {
            rx[i] = x[i] - playerX;
            ry[i] = y[i] - playerY;
            rz[i] = z[i] - playerZ;
        }
    }

    private void settle(float bodyYaw) {
        grid.settle();
        player.startAtEnd();
        lastYaw = bodyYaw;
        Arrays.fill(vx, 0f);
        Arrays.fill(vy, 0f);
        Arrays.fill(vz, 0f);
        Arrays.fill(freedom, 1f);
        for (int i = 0; i < COUNT; i++) {
            across[i] = grid.shapeDistance(i, right(i));
            along[i] = grid.shapeDistance(i, down(i));
        }
        around = 0f;
        fresh = false;
    }

    /** The shapes are not all equally wide. The cloth gathers and opens in its own time. */
    private void followWidth(float dt) {
        float rate = ClothMath.easing(WIDTH_RATE, dt);
        for (int i = 0; i < COUNT; i++) {
            float width = across[i], length = along[i];
            if (!walls.isCaught(i)) { // Otherwise its shape is somewhere else
                width = grid.shapeDistance(i, right(i));
                length = grid.shapeDistance(i, down(i));
                across[i] += (width - across[i]) * rate;
                along[i] += (length - along[i]) * rate;
            }
            // Always a little longer than in the shape. Without that slack, cloth that has to lead around an edge would tremble
            widest[i] = MOST_STRETCH * Math.max(width, Math.min(size.widest[i] / MOST_STRETCH, across[i]));
            narrowest[i] = MOST_SQUEEZE * Math.min(across[i], width);
            longest[i] = MOST_STRETCH * Math.max(length, Math.min(size.longest[i] / MOST_STRETCH, along[i]));
            shortest[i] = MOST_SQUEEZE * Math.min(along[i], length);
        }
    }

    /** Speeds the cloth up towards its shape, no more than its weight allows. */
    private void pull(float t, float dt, int steps) {
        float h = Math.min(dt, steps * LONGEST_STEP) / steps, step = dt / steps;
        float ease = ClothMath.easing(RESPONSE, h), most = STRENGTH * h;
        for (int i = 0; i < COLS; i++) {
            x[i] = Mth.lerp(t, lastShapeX[i], shapeX[i]);
            y[i] = Mth.lerp(t, lastShapeY[i], shapeY[i]);
            z[i] = Mth.lerp(t, lastShapeZ[i], shapeZ[i]);
        }
        for (int i = COLS; i < COUNT; i++) {
            if (walls.isCaught(i)) {
                speedUp(i, -player.speedX - vx[i], -SINKING - player.speedY - vy[i], -player.speedZ - vz[i], most);
            } else {
                pullToShape(i, t, dt, step, ease, most);
            }
            x[i] += (player.speedX + vx[i]) * step;
            y[i] += (player.speedY + vy[i]) * step;
            z[i] += (player.speedZ + vz[i]) * step;
            freeX[i] = x[i];
            freeY[i] = y[i];
            freeZ[i] = z[i];
        }
    }

    private void pullToShape(int i, float t, float dt, float step, float ease, float most) {
        float goalX = Mth.lerp(t, lastShapeX[i], shapeX[i]), goalY = Mth.lerp(t, lastShapeY[i], shapeY[i]), goalZ = Mth.lerp(t, lastShapeZ[i], shapeZ[i]);
        float px = player.beforeX, py = player.beforeY, pz = player.beforeZ;
        if (around != 0f && isBehindPlayer(i, goalX - px, goalY - py, goalZ - pz, px, py, pz)) {
            float ax = x[i] - px, az = z[i] - pz, distance = Mth.sqrt(ax * ax + az * az);
            float size = Math.max(PLAYER_RADIUS, distance) / Math.max(1.0e-3f, distance);
            goalX = px + (ax * WAY_COS - az * WAY_SIN * around) * size;
            goalZ = pz + (az * WAY_COS + ax * WAY_SIN * around) * size;
        }
        // The cloth keeps up with a shape that moves, and closes in on it on top of that
        float shapeVx = (shapeX[i] - lastShapeX[i]) / dt - player.speedX;
        float shapeVy = (shapeY[i] - lastShapeY[i]) / dt - player.speedY;
        float shapeVz = (shapeZ[i] - lastShapeZ[i]) / dt - player.speedZ;
        float keep = ClothMath.atMost(FASTEST_SHAPE, shapeVx, shapeVy, shapeVz);
        float dx = (goalX - x[i] - (player.speedX + shapeVx * keep) * step) * PULL;
        float dy = (goalY - y[i] - (player.speedY + shapeVy * keep) * step) * PULL;
        float dz = (goalZ - z[i] - (player.speedZ + shapeVz * keep) * step) * PULL;
        float pull = ClothMath.atMost(FASTEST_PULL, dx, dy, dz);
        speedUp(i, (shapeVx * keep + dx * pull - vx[i]) * ease, (shapeVy * keep + dy * pull - vy[i]) * ease, (shapeVz * keep + dz * pull - vz[i]) * ease, most);
    }

    /** Changes the speed of a vertex as far as its weight allows. */
    private void speedUp(int i, float dvx, float dvy, float dvz, float most) {
        float weight = ClothMath.atMost(most, dvx, dvy, dvz);
        vx[i] += dvx * weight;
        vy[i] += dvy * weight;
        vz[i] += dvz * weight;
    }

    /** Whatever holds cloth back takes speed from it and never gives it any, so it does not spring back. */
    private void loseSpeed(float perSecond) {
        for (int i = COLS; i < COUNT; i++) {
            float dx = (x[i] - freeX[i] - turnedX[i]) * perSecond, dy = (y[i] - freeY[i]) * perSecond, dz = (z[i] - freeZ[i] - turnedZ[i]) * perSecond;
            float square = dx * dx + dy * dy + dz * dz;
            if (square > 1.0e-8f) {
                float share = Mth.clamp(-(vx[i] * dx + vy[i] * dy + vz[i] * dz) / square, 0f, 1f);
                vx[i] += dx * share;
                vy[i] += dy * share;
                vz[i] += dz * share;
            }
        }
    }

    /**
     * Whether the player stands in the way between the cloth and its shape.
     *
     * @param gx where the cloth should go, relative to the player
     * @param px where the player is
     */
    private boolean isBehindPlayer(int i, float gx, float gy, float gz, float px, float py, float pz) {
        float ax = x[i] - px, ay = y[i] - py, az = z[i] - pz;
        if (i < BELOW_SHOULDERS || ax * ax + az * az > 2f || Math.max(ay, gy) < 0f || Math.min(ay, gy) > 1.95f) {
            return false;
        }
        float wx = gx - ax, wz = gz - az, square = wx * wx + wz * wz;
        if (square < 0.09f || ax * gx + az * gz > 0f) {
            return false;
        }
        float t = -(ax * wx + az * wz) / square;
        if (t <= 0f || t >= 1f) {
            return false;
        }
        float cx = ax + wx * t, cz = az + wz * t;
        return cx * cx + cz * cz < 0.25f * PLAYER_RADIUS * PLAYER_RADIUS;
    }

    /** Cloth on the wrong side of the player goes around, all of it the same way. */
    private void findWayAround(float dt) {
        float px = player.endX, py = player.endY, pz = player.endZ;
        float toLeft = 0f;
        boolean anyBehind = false;
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            float gx = shapeX[i] - px, gy = shapeY[i] - py, gz = shapeZ[i] - pz;
            if (isBehindPlayer(i, gx, gy, gz, px, py, pz)) {
                toLeft += (x[i] - px) * gz - (z[i] - pz) * gx;
                anyBehind = true;
            }
        }
        sinceBehind = anyBehind ? 0f : sinceBehind + dt;
        if (anyBehind && around == 0f) {
            around = toLeft >= 0f ? 1f : -1f;
        } else if (sinceBehind > SECONDS_TO_FORGET_WAY) {
            around = 0f;
        }
    }

    /** The collar sits on the shoulders. Cloth close to it turns with the player instead of winding around them. */
    private void turnWithShoulders(float turn) {
        Arrays.fill(turnedX, 0f);
        Arrays.fill(turnedZ, 0f);
        if (Math.abs(turn) < 1.0e-5f) {
            return;
        }
        for (int i = COLS; i < COLS * ROWS_TURNING_ALONG; i++) {
            float dx = x[i] - player.x, dz = z[i] - player.z;
            float share = 1f - (float) (i / COLS) / ROWS_TURNING_ALONG;
            share *= Mth.clamp(1.8f - Mth.sqrt(dx * dx + dz * dz), 0f, 1f) * Mth.clamp((y[i] - player.y) / 0.3f, 0f, 1f);
            float sin = Mth.sin(turn * share), cos = Mth.cos(turn * share);
            turnedX[i] = dx * cos - dz * sin - dx;
            turnedZ[i] = dz * cos + dx * sin - dz;
            x[i] += turnedX[i];
            z[i] += turnedZ[i];
        }
    }

    /** Cloth that is held away from its shape takes the cloth around it along. */
    private void smooth(float t) {
        for (int i = 0; i < COUNT; i++) {
            awayX[i] = x[i] - Mth.lerp(t, lastShapeX[i], shapeX[i]);
            awayY[i] = y[i] - Mth.lerp(t, lastShapeY[i], shapeY[i]);
            awayZ[i] = z[i] - Mth.lerp(t, lastShapeZ[i], shapeZ[i]);
        }
        for (int i = COLS; i < COUNT; i++) {
            if (walls.isCaught(i)) {
                stiffen(i);
                continue;
            }
            if (walls.isCaught(down(i)) || walls.isCaught(left(i)) || walls.isCaught(right(i))) {
                continue;
            }
            x[i] += SMOOTHING * (0.25f * sumOfNeighbours(awayX, i) - awayX[i]);
            y[i] += SMOOTHING * (0.25f * sumOfNeighbours(awayY, i) - awayY[i]);
            z[i] += SMOOTHING * (0.25f * sumOfNeighbours(awayZ, i) - awayZ[i]);
        }
    }

    /** Cloth that no shape pulls at only has its own stiffness to keep it flat. It moves towards the line between the rows next to it. */
    private void stiffen(int i) {
        int up = i - COLS, down = down(i);
        if (down != i) {
            x[i] += STIFFNESS * (0.5f * (x[up] + x[down]) - x[i]);
            y[i] += STIFFNESS * (0.5f * (y[up] + y[down]) - y[i]);
            z[i] += STIFFNESS * (0.5f * (z[up] + z[down]) - z[i]);
        }
    }

    /**
     * Across the cape, the columns of cloth that is only dragged along keep their order: every row comes to lie on a smooth
     * curve between the edges of what is caught. Squeezed together at a post, it would crumple into itself otherwise.
     */
    private void straightenRows() {
        if (!walls.arePresent()) {
            return;
        }
        for (int row = ClothGrid.ROWS_ON_SHOULDERS; row < ROWS; row++) {
            int c = 1;
            while (c < COLS - 1) {
                int first = c;
                while (c < COLS - 1 && walls.isCaught(row * COLS + c)) {
                    c++;
                }
                straighten(x, row * COLS + first, c - first);
                straighten(y, row * COLS + first, c - first);
                straighten(z, row * COLS + first, c - first);
                c++;
            }
        }
    }

    /**
     * Moves a run of vertices in between their neighbours, all of them at once. The ones before and after it stay, so the row
     * gets smooth but not narrower.
     */
    private void straighten(float[] places, int first, int count) {
        for (int k = 0; k < count; k++) {
            float share = ROW_STIFFNESS / (1f + 2f * ROW_STIFFNESS - (k == 0 ? 0f : ROW_STIFFNESS * towardsNext[k - 1]));
            places[first + k] = share * (places[first + k] / ROW_STIFFNESS + places[first + k - 1]);
            towardsNext[k] = share;
        }
        for (int k = count - 1; k >= 0; k--) {
            places[first + k] += towardsNext[k] * places[first + k + 1];
        }
    }

    /** Friction inside the cloth. What moves to and fro in every step is held back more and more, anything else is free. */
    private void calm() {
        for (int i = COLS; i < COUNT; i++) {
            float dx = x[i] - grid.fromX[i], dy = y[i] - grid.fromY[i], dz = z[i] - grid.fromZ[i];
            boolean fast = dx * dx + dy * dy + dz * dz > LARGEST_TREMBLE * LARGEST_TREMBLE;
            boolean trembles = dx * movedX[i] + dy * movedY[i] + dz * movedZ[i] < 0f;
            freedom[i] = fast ? 1f : trembles ? freedom[i] * 0.5f : Math.min(1f, freedom[i] * 1.1f + 0.01f);
            movedX[i] = dx;
            movedY[i] = dy;
            movedZ[i] = dz;
            x[i] = grid.fromX[i] + dx * freedom[i];
            y[i] = grid.fromY[i] + dy * freedom[i];
            z[i] = grid.fromZ[i] + dz * freedom[i];
        }
    }

    /** Threads and contact depend on each other, so they take turns. Contact has the last word. */
    private void holdInPlace() {
        body.findReach();
        walls.beginStep();
        for (int pass = 1; pass <= PASSES; pass++) {
            holdTogether(pass % 2 == 0);
            if (pass <= LAYER_PASSES) {
                layers.keepApart();
            }
            straightenRows();
            body.stopEdges();
            walls.stopEdges();
            ground.stopEdges();
            walls.dragAlong(longest);
            if (pass < PASSES) {
                touchAndTakeAlong();
            } else {
                touch(true);
                ground.stopEdges();
            }
        }
    }

    private void holdTogether(boolean upwards) {
        for (int k = 0; k < ROWS; k++) {
            int row = upwards ? ROWS - 1 - k : k;
            for (int c = 0; c < COLS; c++) {
                holdTogether(row, upwards ? COLS - 1 - c : c);
            }
        }
    }

    private void holdTogether(int row, int col) {
        int i = row * COLS + col;
        if (col < COLS - 1 && row > 0) {
            thread(i, i + 1, narrowest[i], widest[i], 0.5f, 0.5f);
        }
        if (row < ROWS - 1 && !walls.isCaught(i + COLS)) {
            float gives = row == 0 ? 0f : 0.35f;
            thread(i, i + COLS, shortest[i], longest[i], gives, 1f - gives);
        }
        if (row < ROWS - 2 && row > 0) {
            unbend(i, i + COLS, i + 2 * COLS, along[i] + along[i + COLS]);
        }
        if (col < COLS - 2 && row > 0) {
            unbend(i, i + 1, i + 2, across[i] + across[i + 1]);
        }
    }

    /** Keeps the distance of two vertices between two lengths, each of them moving by its own part. */
    private void thread(int a, int b, float shortest, float longest, float moveA, float moveB) {
        float dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
        float square = dx * dx + dy * dy + dz * dz;
        if (square <= longest * longest && square >= shortest * shortest || square < 1.0e-12f) {
            return;
        }
        float distance = Mth.sqrt(square);
        float change = (distance > longest ? distance - longest : 0.3f * (distance - shortest)) / distance;
        x[a] += dx * change * moveA;
        y[a] += dy * change * moveA;
        z[a] += dz * change * moveA;
        x[b] -= dx * change * moveB;
        y[b] -= dy * change * moveB;
        z[b] -= dz * change * moveB;
    }

    /** Cloth has no sharp corners: the middle one of three vertices moves in between the others when they come too close. */
    private void unbend(int a, int middle, int b, float length) {
        float dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
        float square = dx * dx + dy * dy + dz * dz, shortest = length * SHARPEST_BEND;
        if (square >= shortest * shortest || square < 1.0e-12f) {
            return;
        }
        float strength = 0.5f * (1f - Mth.sqrt(square) / shortest);
        float mx = (0.5f * (x[a] + x[b]) - x[middle]) * strength;
        float my = (0.5f * (y[a] + y[b]) - y[middle]) * strength;
        float mz = (0.5f * (z[a] + z[b]) - z[middle]) * strength;
        x[middle] += mx;
        y[middle] += my;
        z[middle] += mz;
        x[a] -= 0.5f * mx;
        y[a] -= 0.5f * my;
        z[a] -= 0.5f * mz;
        x[b] -= 0.5f * mx;
        y[b] -= 0.5f * my;
        z[b] -= 0.5f * mz;
    }

    /** Cloth next to a spot that is held back is held back with it, or every vertex would stop at its own corner. */
    private void touchAndTakeAlong() {
        System.arraycopy(x, 0, awayX, 0, COUNT);
        System.arraycopy(y, 0, awayY, 0, COUNT);
        System.arraycopy(z, 0, awayZ, 0, COUNT);
        touch(false);
        int first = COUNT, last = 0;
        for (int i = 0; i < COUNT; i++) {
            awayX[i] = x[i] - awayX[i];
            awayY[i] = y[i] - awayY[i];
            awayZ[i] = z[i] - awayZ[i];
            if (awayX[i] != 0f || awayY[i] != 0f || awayZ[i] != 0f) {
                first = Math.min(first, i);
                last = i;
            }
        }
        for (int i = Math.max(COLS, first - COLS); i <= Math.min(COUNT - 1, last + COLS); i++) {
            float dx = 0.25f * sumOfNeighbours(awayX, i), dy = 0.25f * sumOfNeighbours(awayY, i), dz = 0.25f * sumOfNeighbours(awayZ, i);
            if (dx * dx + dy * dy + dz * dz > awayX[i] * awayX[i] + awayY[i] * awayY[i] + awayZ[i] * awayZ[i]) {
                x[i] += dx - awayX[i];
                y[i] += dy - awayY[i];
                z[i] += dz - awayZ[i];
            }
        }
    }

    /** @param last whether this is the last pass, after which nothing may be left in a wrong place anywhere */
    private void touch(boolean last) {
        for (int i = COLS; i < COUNT; i++) {
            float dx = x[i] - player.x, dy = y[i] - player.y, dz = z[i] - player.z;
            boolean close = BodyContact.isClose(dx, dy, dz);
            if (!close && !last && !walls.arePresent()) {
                continue;
            }
            walls.stop(i);
            if (close) {
                body.stop(i, dx, dy, dz);
                walls.stop(i);
            }
            if ((close || last) && ground.keepOut(i)) {
                walls.stop(i);
            }
        }
    }
}
