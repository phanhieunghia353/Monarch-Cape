package com.monarchcape.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.monarchcape.physics.CapeAnimator;
import org.joml.Matrix3f;

/**
 * The cape of one player on the graphics card. It is written once per displayed frame, relative to the player, and all
 * passes of that frame draw the same copy.
 */
final class CapeMesh implements AutoCloseable {
    /** The graphics card may still be reading the copies of the last frames. */
    private static final int COPIES = 3;
    private static final float SAME = 1.0e-4f;

    private final GpuBuffer[] copies = new GpuBuffer[COPIES];
    private int current;
    private CapeVertices vertices;
    private MeshIndices indices;

    private int frame = -1, step = -1;
    private int detail;
    private CapeVertices.Look look;
    private final Matrix3f toView = new Matrix3f();
    private int ticksSinceUse;

    /**
     * Brings the mesh up to date, unless it already is.
     *
     * @param newToView turns and scales the cape from the world's axes to those it is lit in
     */
    void update(CapeAnimator cape, Matrix3f newToView, VertexFormat format, CapeVertices.Look newLook, int newDetail) {
        ticksSinceUse = 0;
        boolean sameFrame = cape.frame() == frame;
        boolean sameView = newToView.equals(toView, SAME);
        // The passes of a frame may see the cape from different distances, but share its mesh
        boolean fits = vertices != null && vertices.layout().format().equals(format) && (detail == newDetail || sameFrame);
        boolean sameLook = fits && newLook.equals(look);
        if (sameFrame && sameView && sameLook) {
            return;
        }
        if (!fits) {
            allocate(format, newDetail);
        }
        if (!sameLook) {
            look = newLook;
            vertices.writeLook(look);
        }
        toView.set(newToView);
        if (!fits || !sameView || cape.step() != step) { // Between two steps the light on the cape hardly changes
            vertices.writeShading(cape.shown, toView);
        }
        vertices.writePlaces(cape.shown, toView);
        frame = cape.frame();
        step = cape.step();
        upload();
    }

    private void allocate(VertexFormat format, int newDetail) {
        close();
        detail = newDetail;
        SurfaceRefiner refiner = SurfaceRefiner.of(detail);
        indices = MeshIndices.of(refiner);
        vertices = new CapeVertices(VertexLayout.of(format), refiner);
        for (int k = 0; k < COPIES; k++) {
            copies[k] = RenderSystem.getDevice().createBuffer(() -> "Monarch Cape", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, vertices.bytes().capacity());
        }
    }

    private void upload() {
        current = (current + 1) % COPIES;
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(copies[current].slice(), vertices.bytes());
    }

    MeshIndices indices() {
        return indices;
    }

    GpuBuffer buffer() {
        return copies[current];
    }

    int countTick() {
        return ++ticksSinceUse;
    }

    @Override
    public void close() {
        if (vertices == null) {
            return;
        }
        vertices.close();
        vertices = null;
        for (GpuBuffer copy : copies) {
            copy.close();
        }
    }
}
