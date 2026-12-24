package com.monarchcape.physics;

import net.minecraft.util.Mth;
import org.joml.Vector3f;

/**
 * Walls and posts: blocks too high for the cape to get onto. A point that would get into one stops at the side it comes
 * from, and cloth that is pulled on goes along the wall and around its corners.
 *
 * All positions are relative to the player.
 */
final class WallCollider {
    /** Cloth this close to a wall is at it. */
    private static final double TOUCHING = 0.004;
    private static final double OUT_OF_REACH = 1.0e9;
    private static final double LONGEST_WAY = 0.3;
    /** More than cloth keeps, so that its shape draws it around corners instead of holding it there. */
    private static final float SHAPE_ROOM = 0.1f;

    private final GroundField ground;
    private final BlockTops blocks;
    private boolean present;
    private double playerX, playerY, playerZ;

    /** World position of the point that is being moved, and the wall that stopped it last. */
    private double x, y, z;
    private int wallX, wallZ;
    private final Vector3f spot = new Vector3f();

    WallCollider(GroundField ground, BlockTops blocks) {
        this.ground = ground;
        this.blocks = blocks;
    }

    /** @param hasTerrain whether there are any blocks at all */
    void moveTo(boolean hasTerrain, double x, double y, double z) {
        present = hasTerrain && ground.hasWalls();
        playerX = x;
        playerY = y;
        playerZ = z;
    }

    /** Whether there are walls anywhere near the cape. */
    boolean present() {
        return present;
    }

    boolean isInside(float x, float y, float z) {
        return isWall(Mth.floor(playerX + x), playerY + y, Mth.floor(playerZ + z));
    }

    boolean isNear(float x, float z, float distance) {
        int lowX = Mth.floor(playerX + x - distance), highX = Mth.floor(playerX + x + distance);
        int lowZ = Mth.floor(playerZ + z - distance), highZ = Mth.floor(playerZ + z + distance);
        return ground.isWall(lowX, lowZ) || ground.isWall(highX, lowZ) || ground.isWall(lowX, highZ) || ground.isWall(highX, highZ);
    }

    private boolean isWall(int x, double y, int z) {
        return ground.isWall(x, z) && blocks.top(x, Mth.floor(y), z) > y;
    }

    /** Whether a wall is in the way between two places. */
    boolean isBetween(float ax, float ay, float az, float bx, float by, float bz) {
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        int samples = Math.min(40, Mth.ceil(Mth.sqrt(dx * dx + dz * dz) / 0.25f));
        for (int s = 1; s < samples; s++) {
            float t = (float) s / samples;
            if (isInside(ax + dx * t, ay + dy * t, az + dz * t)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stops a point that would get into a wall at the side it comes from, so that it slides along there.
     *
     * @param point where it wants to go; replaced by where it gets to
     * @param room  how far it stays away from the wall
     * @return whether anything was in its way
     */
    boolean stop(Vector3f point, float fromX, float fromZ, float room) {
        x = playerX + point.x;
        y = playerY + point.y;
        z = playerZ + point.z;
        double startX = playerX + fromX, startZ = playerZ + fromZ;
        double free = freeWay(startX, startZ);
        boolean stopped = free < 1.0;
        if (stopped) {
            x = Mth.lerp(free, startX, x);
            z = Mth.lerp(free, startZ, z);
        }
        double touch = room - 0.25 * TOUCHING; // What just touches a wall is free to move along it
        for (int tries = 0; tries < 3 && findWall(touch); tries++) {
            stopped = true;
            if (!stopAtSide(startX, startZ, room) && !leaveOnNearestSide(room)) {
                break;
            }
        }
        if (stopped) {
            point.x = (float) (x - playerX);
            point.z = (float) (z - playerZ);
        }
        return stopped;
    }

    /** Part of the way at which the point meets a wall, or 1. Pulled hard, it would get past a whole post at once. */
    private double freeWay(double startX, double startZ) {
        int samples = Mth.ceil(Math.sqrt(Mth.square(x - startX) + Mth.square(z - startZ)) / LONGEST_WAY);
        for (int s = 1; s < samples; s++) {
            double t = (double) s / samples;
            if (isWall(Mth.floor(Mth.lerp(t, startX, x)), y, Mth.floor(Mth.lerp(t, startZ, z)))) {
                return t;
            }
        }
        return 1.0;
    }

    /** Finds the wall the point is in or closer to than allowed. */
    private boolean findWall(double room) {
        int blockX = Mth.floor(x), blockZ = Mth.floor(z);
        int nextX = Mth.floor(x - blockX < 0.5 ? x - room : x + room), nextZ = Mth.floor(z - blockZ < 0.5 ? z - room : z + room);
        for (int k = 0; k < 4; k++) {
            int atX = k % 2 == 0 ? blockX : nextX, atZ = k < 2 ? blockZ : nextZ;
            if (isWall(atX, y, atZ)) {
                wallX = atX;
                wallZ = atZ;
                return true;
            }
        }
        return false;
    }

    /** Puts the point back to the side of the wall that it reached last, if it comes from outside. */
    private boolean stopAtSide(double startX, double startZ, float room) {
        double lowX = wallX - room, highX = wallX + 1 + room, lowZ = wallZ - room, highZ = wallZ + 1 + room;
        double alongX = -1.0, alongZ = -1.0;
        if (startX <= lowX + TOUCHING && isOpen(-1, 0)) {
            alongX = way(startX, x, lowX);
        } else if (startX >= highX - TOUCHING && isOpen(1, 0)) {
            alongX = way(startX, x, highX);
        }
        if (startZ <= lowZ + TOUCHING && isOpen(0, -1)) {
            alongZ = way(startZ, z, lowZ);
        } else if (startZ >= highZ - TOUCHING && isOpen(0, 1)) {
            alongZ = way(startZ, z, highZ);
        }
        if (alongX < 0.0 && alongZ < 0.0) {
            return false;
        }
        if (alongX >= alongZ) {
            x = startX < wallX + 0.5 ? lowX : highX;
        } else {
            z = startZ < wallZ + 0.5 ? lowZ : highZ;
        }
        return true;
    }

    /** For a point that was inside already, because the wall is new or the cape was somewhere else. */
    private boolean leaveOnNearestSide(float room) {
        double lowX = wallX - room, highX = wallX + 1 + room, lowZ = wallZ - room, highZ = wallZ + 1 + room;
        double west = isOpen(-1, 0) ? x - lowX : OUT_OF_REACH, east = isOpen(1, 0) ? highX - x : OUT_OF_REACH;
        double north = isOpen(0, -1) ? z - lowZ : OUT_OF_REACH, south = isOpen(0, 1) ? highZ - z : OUT_OF_REACH;
        double nearest = Math.min(Math.min(west, east), Math.min(north, south));
        if (nearest == OUT_OF_REACH) {
            return false;
        }
        if (nearest == west || nearest == east) {
            x = nearest == west ? lowX : highX;
        } else {
            z = nearest == north ? lowZ : highZ;
        }
        return true;
    }

    /** Whether there is no other wall next to the one that was found. */
    private boolean isOpen(int towardsX, int towardsZ) {
        return !isWall(wallX + towardsX, y, wallZ + towardsZ);
    }

    /** Part of the way from one place to another at which a side is reached. */
    private static double way(double from, double to, double side) {
        return Math.abs(to - from) < 1.0e-9 ? 0.0 : Math.clamp((side - from) / (to - from), 0.0, 1.0);
    }

    /**
     * Like {@link #stop}, for cloth that is pulled around a corner. What the wall takes away of its way, it goes along the
     * wall instead, until it is level with the cloth that pulls it.
     */
    boolean pullAround(Vector3f point, float fromX, float fromZ, float leaderX, float leaderZ, float room) {
        float towardsX = point.x, towardsZ = point.z;
        if (!stop(point, fromX, fromZ, room)) {
            return false;
        }
        float lostX = Math.abs(towardsX - point.x), lostZ = Math.abs(towardsZ - point.z);
        float stoppedX = point.x, stoppedZ = point.z;
        boolean behind = isBetween(point.x, point.y, point.z, leaderX, point.y, leaderZ);
        if (lostZ > lostX) {
            float level = behind ? pastWall(leaderX, playerX, wallX, room) : leaderX;
            point.x += Mth.clamp(level - point.x, -lostZ, lostZ);
        } else {
            float level = behind ? pastWall(leaderZ, playerZ, wallZ, room) : leaderZ;
            point.z += Mth.clamp(level - point.z, -lostX, lostX);
        }
        stop(point, stoppedX, stoppedZ, room);
        return true;
    }

    /** Where cloth gets past a wall on the side closer to the cloth that pulls it, or level with that if it is past already. */
    private static float pastWall(float leader, double player, int wall, float room) {
        double low = wall - room - player, high = wall + 1 + room - player;
        return (float) (leader - low < high - leader ? Math.min(leader, low) : Math.max(leader, high));
    }

    /** Moves the shape of the cape out of walls, always towards its middle line, which goes around them. */
    void clear(float[] rx, float[] ry, float[] rz) {
        if (!present) {
            return;
        }
        int cols = ClothGrid.COLS, half = cols / 2;
        for (int middle = ClothGrid.BELOW_SHOULDERS + half; middle < rx.length; middle += cols) {
            clear(middle, middle - cols, rx, ry, rz);
            for (int c = 1; c <= half; c++) {
                clear(middle - c, middle - c + 1, rx, ry, rz);
                clear(middle + c, middle + c - 1, rx, ry, rz);
            }
        }
    }

    private void clear(int i, int from, float[] rx, float[] ry, float[] rz) {
        spot.set(rx[i], ry[i], rz[i]);
        if (stop(spot, rx[from], rz[from], SHAPE_ROOM)) {
            rx[i] = spot.x;
            rz[i] = spot.z;
        }
    }
}
