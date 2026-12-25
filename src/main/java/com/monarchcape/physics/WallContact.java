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
    /** How far cloth below shoulders that are in a wall comes out of it, for each block that it hangs down. */
    private static final float LEAVING = 0.5f;

    private final ClothGrid grid;
    private final PlayerPath player;
    private final WallCollider walls;
    private final float[] x, y, z;
    /** First row of every column that is caught behind a wall. */
    private final int[] caught = new int[COLS];
    /** Where each vertex comes from: its place before the step, or where the cloth above it has drawn it since. */
    private final float[] cameFromX = new float[COUNT], cameFromZ = new float[COUNT];
    /** Direction towards the wall that presses each vertex against the player, and whether it did in this step. */
    private final float[] pressedX = new float[COUNT], pressedZ = new float[COUNT];
    private final boolean[] pressed = new boolean[COUNT];
    private final Vector3f point = new Vector3f(), from = new Vector3f(), leader = new Vector3f();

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
     * cloth above it, see {@link #dragAlong}.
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
        return !goesWithShoulders(i) && walls.isBetween(x[i] - player.endX, y[i] - player.endY, z[i] - player.endZ,
                grid.shapeX[i] - player.endX, grid.shapeY[i] - player.endY, grid.shapeZ[i] - player.endZ);
    }

    /**
     * Shoulders are wider than the space that a player takes up, so next to a wall the collar gets into it. The cloth on them and
     * what hangs from there goes along. Stopped by the wall, it would stay behind on the other side.
     */
    boolean goesWithShoulders(int i) {
        int above = i - COLS;
        return i < BELOW_SHOULDERS || walls.present() && walls.isInside(x[above] - player.endX, y[above] - player.endY, z[above] - player.endZ);
    }

    boolean isCaught(int i) {
        return i / COLS >= caught[i % COLS];
    }

    boolean arePresent() {
        return walls.present();
    }

    /** Forgets what pressed cloth in the last step and where it was drawn to. */
    void beginStep() {
        System.arraycopy(grid.fromX, 0, cameFromX, 0, COUNT);
        System.arraycopy(grid.fromZ, 0, cameFromZ, 0, COUNT);
        for (int i = 0; i < COUNT; i++) {
            if (!pressed[i]) { // Neither at a wall nor in the player
                pressedX[i] = pressedZ[i] = 0f;
            }
            pressed[i] = false;
        }
    }

    /**
     * Cloth behind a wall comes along like a rope, on the way that the cloth above it has taken: around the corner, never
     * through, and as fast as it is pulled. Everywhere else threads give at both ends; here that would only stretch them.
     *
     * @param longest the most that the thread from each vertex to the next row can measure
     */
    void dragAlong(float[] longest) {
        if (!walls.present()) {
            return;
        }
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            int above = i - COLS;
            point.set(x[i] - player.endX, y[i] - player.endY, z[i] - player.endZ);
            leader.set(x[above] - player.endX, y[above] - player.endY, z[above] - player.endZ);
            if (isCaught(i) || !goesWithShoulders(i) && walls.isBetween(point.x, point.y, point.z, leader.x, leader.y, leader.z)) {
                follow(i, longest[above]);
            }
        }
    }

    /** Draws the vertex at {@link #point} after its {@link #leader}. From then on a wall stops it at the side it was drawn to. */
    private void follow(int i, float longest) {
        from.set(cameFromX[i] - player.endX, 0f, cameFromZ[i] - player.endZ);
        if (walls.drawAfter(point, from, leader, longest, ROOM)) {
            x[i] = point.x + player.endX;
            y[i] = point.y + player.endY;
            z[i] = point.z + player.endZ;
        }
        cameFromX[i] = from.x + player.endX;
        cameFromZ[i] = from.z + player.endZ;
    }

    /** Stops a vertex, unless it is on the shoulders. */
    void stop(int i) {
        if (!walls.present() || i < BELOW_SHOULDERS) {
            return;
        }
        point.set(x[i] - player.endX, y[i] - player.endY, z[i] - player.endZ);
        if (goesWithShoulders(i)) {
            leaveWithShoulders(i);
            return;
        }
        if (!walls.stop(point, cameFromX[i] - player.endX, cameFromZ[i] - player.endZ, ROOM)) {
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

    /** What hangs from shoulders in a wall comes out of it row by row, or all of it would hang in there. */
    private void leaveWithShoulders(int i) {
        int above = i - COLS;
        leader.set(x[above] - player.endX, y[above] - player.endY, z[above] - player.endZ);
        float room = LEAVING * point.distance(leader) - walls.depthOf(leader);
        if (walls.stop(point, point.x, point.z, Math.min(room, ROOM))) {
            x[i] = point.x + player.endX;
            z[i] = point.z + player.endZ;
        }
    }

    /** A post fits between two vertices, and would catch the cloth there. */
    void stopEdges() {
        if (!walls.present()) {
            return;
        }
        for (int i = BELOW_SHOULDERS; i < COUNT; i++) {
            if (!walls.isNear(x[i] - player.endX, z[i] - player.endZ, NEAR) || goesWithShoulders(i)) {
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
        float fromX = 0.5f * (cameFromX[a] + cameFromX[b]) - player.endX, fromZ = 0.5f * (cameFromZ[a] + cameFromZ[b]) - player.endZ;
        point.set(middleX, 0.5f * (y[a] + y[b]) - player.endY, middleZ);
        if (walls.stop(point, fromX, fromZ, 0.5f * ROOM)) {
            grid.shift(a, point.x - middleX, 0f, point.z - middleZ);
            grid.shift(b, point.x - middleX, 0f, point.z - middleZ);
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
