package com.monarchcape.physics;

/** Keeps the cloth on top of the ground and out of the sides of low blocks. */
final class GroundContact {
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

    /** @return whether the cloth had to move */
    boolean keepOut(int i) {
        return terrain.clearVertex(i, x, y, z, grid.shapeY, player.endX, player.endY, player.endZ);
    }

    /** The edge of a block fits between two vertices, and would come through the cloth there. */
    void stopEdges() {
        terrain.clearThreads(x, y, z, grid.shapeY, player.endX, player.endY, player.endZ);
    }
}
