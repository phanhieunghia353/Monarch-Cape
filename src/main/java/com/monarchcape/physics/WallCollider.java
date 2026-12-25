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
    /** Blocks between the places on the way of a point that are checked for walls. */
    private static final double LONGEST_WAY = 0.3;

    private final GroundField ground;
    private final BlockTops blocks;
    private boolean present;
    private double playerX, playerY, playerZ;

    /** World position of the point that is being moved, and the wall that stopped it last. */
    private double x, y, z;
    private int wallX, wallZ;
    private final Vector3f corner = new Vector3f();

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

    /** Whether a wall is in the way between two places, however little of it. */
    boolean isBetween(float ax, float ay, float az, float bx, float by, float bz) {
        double startX = playerX + ax, startZ = playerZ + az, endX = playerX + bx, endZ = playerZ + bz;
        int highX = Mth.floor(Math.max(startX, endX)), highZ = Mth.floor(Math.max(startZ, endZ));
        for (int blockZ = Mth.floor(Math.min(startZ, endZ)); blockZ <= highZ; blockZ++) {
            for (int blockX = Mth.floor(Math.min(startX, endX)); blockX <= highX; blockX++) {
                if (ground.isWall(blockX, blockZ) && crosses(blockX, blockZ, startX, startZ, endX, endZ, ay, by)) {
                    wallX = blockX;
                    wallZ = blockZ;
                    return true;
                }
            }
        }
        return false;
    }

    private boolean crosses(int blockX, int blockZ, double startX, double startZ, double endX, double endZ, float startY, float endY) {
        double west = wayTo(startX, endX, blockX), east = wayTo(startX, endX, blockX + 1);
        double north = wayTo(startZ, endZ, blockZ), south = wayTo(startZ, endZ, blockZ + 1);
        double in = Math.max(0.0, Math.max(Math.min(west, east), Math.min(north, south)));
        double out = Math.min(1.0, Math.min(Math.max(west, east), Math.max(north, south)));
        return in < out && isWall(blockX, playerY + Mth.lerp(0.5 * (in + out), startY, endY), blockZ);
    }

    /** Part of the way from one place to another at which a side is reached; below 0 or above 1 if it is not on that way. */
    private static double wayTo(double from, double to, double side) {
        double way = to - from;
        return (side - from) / (Math.abs(way) < 1.0e-9 ? 1.0e-9 : way);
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

    /** How far it is from a point in a wall to the nearest side where the wall ends. */
    float depthOf(Vector3f point) {
        x = playerX + point.x;
        y = playerY + point.y;
        z = playerZ + point.z;
        return findWall(0.0) && leaveOnNearestSide(0f) ? (float) (Math.abs(x - playerX - point.x) + Math.abs(z - playerZ - point.z)) : 0f;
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
     * Draws a point after the one it hangs from until the thread between them is no longer than it can be. With a wall in
     * between, the thread leads around its corner, and the point follows it there.
     *
     * @param from where the point comes from, see {@link #stop}; replaced by the last place on its way if that was free
     * @return whether it had to move
     */
    boolean drawAfter(Vector3f point, Vector3f from, Vector3f leader, float longest, float room) {
        boolean blocked = isBetween(point.x, point.y, point.z, leader.x, leader.y, leader.z);
        if (!blocked || !findCorner(point, leader, room)) {
            boolean moved = drawTowards(leader, point, longest);
            if (moved && !blocked && !isInside(point.x, point.y, point.z)) {
                from.set(point);
            }
            return moved;
        }
        from.set(corner);
        float before = flatDistance(point, corner.x, corner.z), after = flatDistance(leader, corner.x, corner.z);
        corner.y = Mth.lerp(before / (before + after), point.y, leader.y);
        float beyond = corner.distance(leader);
        if (beyond < longest) {
            return drawTowards(corner, point, longest - beyond);
        }
        drawTowards(leader, point.set(corner), longest);
        return true;
    }

    private static boolean drawTowards(Vector3f place, Vector3f point, float longest) {
        float distance = point.distance(place);
        if (distance <= longest) {
            return false;
        }
        point.lerp(place, 1f - longest / distance);
        return true;
    }

    private static float flatDistance(Vector3f from, float x, float z) {
        return Mth.sqrt(Mth.square(from.x - x) + Mth.square(from.z - z));
    }

    /** Finds the corner of the wall in between that the thread gets to first on the shortest way around it. */
    private boolean findCorner(Vector3f point, Vector3f leader, float room) {
        float shortest = Float.MAX_VALUE;
        y = playerY + point.y;
        for (int k = 0; k < 4; k++) {
            int sideX = k % 2 == 0 ? -1 : 1, sideZ = k < 2 ? -1 : 1;
            float cornerX = (float) (wallX + 0.5 + sideX * (0.5 + room) - playerX), cornerZ = (float) (wallZ + 0.5 + sideZ * (0.5 + room) - playerZ);
            boolean inSight = (point.x - cornerX) * sideX > -room || (point.z - cornerZ) * sideZ > -room;
            float way = flatDistance(point, cornerX, cornerZ) + flatDistance(leader, cornerX, cornerZ);
            if (inSight && way < shortest && isOpen(sideX, 0) && isOpen(0, sideZ) && isOpen(sideX, sideZ)) {
                shortest = way;
                corner.set(cornerX, 0f, cornerZ);
            }
        }
        return shortest < Float.MAX_VALUE;
    }
}
