package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Arrays;

import static com.monarchcape.physics.ClothGrid.BELOW_SHOULDERS;
import static com.monarchcape.physics.ClothGrid.COLS;
import static com.monarchcape.physics.ClothGrid.COUNT;
import static com.monarchcape.physics.ClothGrid.ROWS;

/** Stops the cloth at walls and posts, and knows which cloth is caught behind one or squeezed between one and the player. */
final class WallContact {
    private static final float ROOM = 0.05f;
    private static final float NEAR = 0.4f;
    /** Cloth closer to its shape than this is not caught behind a wall. */
    private static final float CAUGHT = 0.25f;
    /** Blocks per second that tension can move cloth, and how much of the player's speed comes on top. */
    private static final float FASTEST_DRAG = 8f;
    private static final float DRAG_BY_PLAYER = 1.4f;

    private final ClothGrid grid;
    private final PlayerPath player;
    private final WallCollider walls;
    private final float[] x, y, z;
    /** First row of every column that is caught behind a wall. */
    private final int[] caught = new int[COLS];
    /** Direction towards the wall that presses each vertex against the player, and whether it did in this step. */
    private final float[] pressedX = new float[COUNT], pressedZ = new float[COUNT];
    private final boolean[] pressed = new boolean[COUNT];
    private final Vector3f point = new Vector3f();

    WallContact(ClothGrid grid, PlayerPath player, WallCollider walls) {
        this.grid = grid;
        this.player = player;
        this.walls = walls;
        x = grid.x;
        y = grid.y;
        z = grid.z;
    }

    /**
     * Cloth that a wall separates from its shape cannot be drawn there. From that row on down it is only dragged along by the
     * cloth above it, which pulls it around the wall and off.
     */
    void findCaught() {
        Arrays.fill(caught, ROWS);
        if (!walls.present()) {
            return;
        }
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            if (caught[i % COLS] == ROWS && isBehindWall(i)) {
                caught[i % COLS] = i / COLS;
            }
        }
        for (int c = 1; c < COLS; c++) {
            caught[c] = Math.min(caught[c], caught[c - 1] + 1);
        }
        for (int c = COLS - 2; c >= 0; c--) {
            caught[c] = Math.min(caught[c], caught[c + 1] + 1);
        }
    }

    private boolean isBehindWall(int i) {
        float away = Mth.square(grid.shapeX[i] - x[i]) + Mth.square(grid.shapeZ[i] - z[i]);
        return away > CAUGHT * CAUGHT && walls.isBetween(x[i] - player.endX, y[i] - player.endY, z[i] - player.endZ,
                grid.shapeX[i] - player.endX, grid.shapeY[i] - player.endY, grid.shapeZ[i] - player.endZ);
    }

    boolean isCaught(int i) {
        return i / COLS >= caught[i % COLS];
    }

    /** Stops a vertex. The collar and the rows next to it go where the shoulders go. */
    void stop(int i) {
        if (!walls.present() || i < BELOW_SHOULDERS) {
            return;
        }
        float fromX = grid.fromX[i] - player.endX, fromZ = grid.fromZ[i] - player.endZ;
        point.set(x[i] - player.endX, y[i] - player.endY, z[i] - player.endZ);
        boolean stopped = isCaught(i)
                ? walls.pullAround(point, fromX, fromZ, x[i - COLS] - player.endX, z[i - COLS] - player.endZ, ROOM)
                : walls.stop(point, fromX, fromZ, ROOM);
        if (!stopped) {
            return;
        }
        float dx = x[i] - player.endX - point.x, dz = z[i] - player.endZ - point.z, size = Mth.sqrt(dx * dx + dz * dz);
        if (size > 1.0e-4f) {
            pressedX[i] = dx / size;
            pressedZ[i] = dz / size;
        }
        pressed[i] = true;
        x[i] = point.x + player.endX;
        z[i] = point.z + player.endZ;
    }

    /** A post fits between two vertices, and would catch the cloth there. */
    void stopEdges() {
        if (!walls.present()) {
            return;
        }
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            if (!walls.isNear(x[i] - player.endX, z[i] - player.endZ, NEAR)) {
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
        float middleX = 0.5f * (x[a] + x[b]) - player.endX, middleZ = 0.5f * (z[a] + z[b]) - player.endZ;
        float fromX = 0.5f * (grid.fromX[a] + grid.fromX[b]) - player.endX, fromZ = 0.5f * (grid.fromZ[a] + grid.fromZ[b]) - player.endZ;
        point.set(middleX, 0.5f * (y[a] + y[b]) - player.endY, middleZ);
        if (walls.stop(point, fromX, fromZ, 0.5f * ROOM)) {
            grid.shift(a, point.x - middleX, 0f, point.z - middleZ);
            grid.shift(b, point.x - middleX, 0f, point.z - middleZ);
        }
    }

    /** Cloth that comes off a wall is under tension, but too heavy to be jerked away at once. */
    void limitSpeed(float dt, int steps) {
        if (!walls.present()) {
            return;
        }
        float longestWay = (FASTEST_DRAG + DRAG_BY_PLAYER * player.speed()) * dt / steps;
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            float dx = x[i] - grid.fromX[i], dy = y[i] - grid.fromY[i], dz = z[i] - grid.fromZ[i];
            float way = ClothMath.atMost(longestWay, dx, dy, dz);
            if (way < 1f) {
                x[i] = grid.fromX[i] + dx * way;
                y[i] = grid.fromY[i] + dy * way;
                z[i] = grid.fromZ[i] + dz * way;
            }
        }
    }

    /** Cloth that was neither at a wall nor in the player during the last step is free again. */
    void releasePressed() {
        for (int i = 0; i < COUNT; i++) {
            if (!pressed[i]) {
                pressedX[i] = pressedZ[i] = 0f;
            }
            pressed[i] = false;
        }
    }

    boolean isPressed(int i) {
        return pressedX[i] != 0f || pressedZ[i] != 0f;
    }

    void keepPressed(int i) {
        pressed[i] = true;
    }

    /** Direction towards the wall that presses a vertex, as seen from a body part. */
    void directionToWall(int i, Matrix4f toPart, Vector3f out) {
        toPart.transformDirection(pressedX[i], 0f, pressedZ[i], out);
    }
}
