package com.monarchcape.physics;

import net.minecraft.util.Mth;

/** Keeps the cloth on top of the ground and out of the sides of low blocks. */
final class GroundContact {
    private static final float LEDGE = 0.35f;
    /** How deep cloth can be in the ground and still go straight up. */
    private static final float SHALLOW = 0.12f;
    private static final float PROBE = 0.04f;
    private static final float STEEPEST_SIDE = 8f;
    /** Blocks per step that cloth moves out of a block that has appeared around it. */
    private static final float WAY_OUT = 0.25f;

    private final ClothGrid grid;
    private final PlayerPath player;
    private final TerrainCollider terrain;
    private final float[] x, y, z;

    GroundContact(ClothGrid grid, PlayerPath player, TerrainCollider terrain) {
        this.grid = grid;
        this.player = player;
        this.terrain = terrain;
        x = grid.x;
        y = grid.y;
        z = grid.z;
    }

    /** Height of the ground at a place in the coordinates of the cloth. */
    float heightAt(float x, float z) {
        return player.endY + terrain.heightAt(x - player.endX, z - player.endZ);
    }

    private float heightBelow(int i) {
        return heightAt(x[i], z[i]);
    }

    private boolean isInsideBlock(float x, float y, float z) {
        return terrain.isInsideBlock(x - player.endX, y - player.endY, z - player.endZ);
    }

    /** Cloth that comes against the side of a block slides along it. */
    void stopAtBlock(int i) {
        if (!terrain.isUneven() || !isInsideBlock(x[i], y[i], z[i])) {
            return;
        }
        float fromX = grid.fromX[i], fromZ = grid.fromZ[i];
        if (!isInsideBlock(fromX, y[i], z[i])) {
            x[i] = fromX;
        } else if (!isInsideBlock(x[i], y[i], fromZ)) {
            z[i] = fromZ;
        } else if (!isInsideBlock(fromX, y[i], fromZ)) {
            x[i] = fromX;
            z[i] = fromZ;
        } else {
            moveToShape(i);
        }
    }

    private void moveToShape(int i) {
        float dx = grid.shapeX[i] - x[i], dy = grid.shapeY[i] - y[i], dz = grid.shapeZ[i] - z[i];
        float way = ClothMath.atMost(WAY_OUT, dx, dy, dz);
        x[i] += dx * way;
        y[i] += dy * way;
        z[i] += dz * way;
    }

    /** @return whether the cloth had to be raised */
    boolean keepAbove(int i) {
        float floor = heightBelow(i);
        if (y[i] >= floor) {
            return false;
        }
        if (floor - y[i] > LEDGE && heightAt(grid.fromX[i], grid.fromZ[i]) < floor - LEDGE) {
            x[i] = grid.fromX[i];
            z[i] = grid.fromZ[i];
            floor = heightBelow(i);
        }
        if (terrain.isUneven() && floor - y[i] > SHALLOW) {
            pushOffSide(i, floor - y[i]);
            floor = Math.min(heightBelow(i), y[i] + SHALLOW); // The rest in the next steps
        }
        y[i] = Math.max(y[i], floor);
        return true;
    }

    /** The sides of blocks are steep ramps, which push cloth away from the block rather than up to its top. */
    private void pushOffSide(int i, float depth) {
        float px = x[i] - player.endX, pz = z[i] - player.endZ;
        float slopeX = slope(terrain.heightAt(px + PROBE, pz) - terrain.heightAt(px - PROBE, pz));
        float slopeZ = slope(terrain.heightAt(px, pz + PROBE) - terrain.heightAt(px, pz - PROBE));
        float pushed = depth / (1f + slopeX * slopeX + slopeZ * slopeZ);
        if (!(pushed < 100f)) { // Also true if there is no ground on one side
            return;
        }
        x[i] -= slopeX * pushed;
        z[i] -= slopeZ * pushed;
        y[i] += pushed;
    }

    private static float slope(float rise) {
        return Mth.clamp(rise / (2f * PROBE), -STEEPEST_SIDE, STEEPEST_SIDE);
    }
}
