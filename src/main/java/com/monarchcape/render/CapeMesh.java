package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.monarchcape.physics.CapeSimulation;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A copy of the cloth in model space for one submitted frame. Geometry is drawn after the frame has been submitted, when
 * the simulation may already have moved on, so the mesh must not share arrays with it.
 */
final class CapeMesh {
    private static final float HALF_THICKNESS = 0.009f;
    /** Which corners of a cell to send, in order. */
    private static final int[] AS_QUAD = {0, 1, 2, 3};
    /** Both triangles end in the same corner: some shader packs take the normal of a whole triangle from its last one. */
    private static final int[] AS_TRIANGLES = {1, 2, 0, 2, 3, 0};

    private final int cols;
    private final int rows;
    private final int[] cornerOrder;

    private final float[] x;
    private final float[] y;
    private final float[] z;
    private final float[] nx;
    private final float[] ny;
    private final float[] nz;

    /** @param detail how many parts to split each cell of the cloth into, along both sides */
    CapeMesh(CapeSimulation sim, Matrix4f toModel, PrimitiveTopology topology, int detail) {
        cols = (CapeSimulation.COLS - 1) * detail + 1;
        rows = (CapeSimulation.ROWS - 1) * detail + 1;
        cornerOrder = topology == PrimitiveTopology.TRIANGLES ? AS_TRIANGLES : AS_QUAD;
        x = new float[cols * rows];
        y = new float[cols * rows];
        z = new float[cols * rows];
        nx = new float[cols * rows];
        ny = new float[cols * rows];
        nz = new float[cols * rows];

        Matrix3f normalToModel = toModel.normal(new Matrix3f());
        Vector3f v = new Vector3f();
        for (int row = 0; row < rows; row++) {
            int r = Math.min(row / detail, CapeSimulation.ROWS - 2);
            float down = (float) row / detail - r;
            for (int col = 0; col < cols; col++) {
                int c = Math.min(col / detail, CapeSimulation.COLS - 2);
                float across = (float) col / detail - c;
                int cell = CapeSimulation.idx(c, r);
                int i = row * cols + col;

                sample(sim.rx, sim.ry, sim.rz, cell, across, down, v);
                toModel.transformPosition(v);
                x[i] = v.x;
                y[i] = v.y;
                z[i] = v.z;

                sample(sim.nx, sim.ny, sim.nz, cell, across, down, v);
                normalToModel.transform(v);
                float length = v.length();
                if (length > 1.0e-5f) {
                    v.div(length);
                } else {
                    v.set(0.0f, 0.0f, 1.0f);
                }
                nx[i] = v.x;
                ny[i] = v.y;
                nz[i] = v.z;
            }
        }
    }

    private static void sample(float[] xs, float[] ys, float[] zs, int cell, float across, float down, Vector3f out) {
        out.set(sample(xs, cell, across, down), sample(ys, cell, across, down), sample(zs, cell, across, down));
    }

    private static float sample(float[] values, int cell, float across, float down) {
        int below = cell + CapeSimulation.COLS;
        return Mth.lerp(down,
                Mth.lerp(across, values[cell], values[cell + 1]),
                Mth.lerp(across, values[below], values[below + 1]));
    }

    /** Draws the outer side, plus the rim that closes the gap between both sides. */
    void drawOuter(PoseStack.Pose pose, VertexConsumer consumer, int color, int rimColor, int light) {
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                for (int corner : cornerOrder) {
                    int col = corner == 1 || corner == 2 ? c + 1 : c;
                    int row = corner >= 2 ? r + 1 : r;
                    vertex(pose, consumer, col, row, u(col), HALF_THICKNESS, 1.0f, color, light);
                }
            }
            rim(pose, consumer, 0, r, 0, r + 1, rimColor, light);
            rim(pose, consumer, cols - 1, r + 1, cols - 1, r, rimColor, light);
        }
        for (int c = 0; c < cols - 1; c++) {
            rim(pose, consumer, c, rows - 1, c + 1, rows - 1, rimColor, light);
        }
    }

    /** Draws the inner side with opposite winding and a mirrored texture. */
    void drawInner(PoseStack.Pose pose, VertexConsumer consumer, int color, int light) {
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                for (int corner : cornerOrder) {
                    int col = corner >= 2 ? c + 1 : c;
                    int row = corner == 1 || corner == 2 ? r + 1 : r;
                    vertex(pose, consumer, col, row, 1.0f - u(col), -HALF_THICKNESS, -1.0f, color, light);
                }
            }
        }
    }

    private void rim(PoseStack.Pose pose, VertexConsumer consumer, int c0, int r0, int c1, int r1, int color, int light) {
        for (int corner : cornerOrder) {
            int col = corner >= 2 ? c1 : c0;
            int row = corner >= 2 ? r1 : r0;
            float offset = corner == 1 || corner == 2 ? -HALF_THICKNESS : HALF_THICKNESS;
            vertex(pose, consumer, col, row, u(col), offset, 1.0f, color, light);
        }
    }

    private void vertex(
            PoseStack.Pose pose, VertexConsumer consumer,
            int col, int row, float u, float offset, float normalSign,
            int color, int light
    ) {
        int i = row * cols + col;
        consumer.addVertex(pose, x[i] + nx[i] * offset, y[i] + ny[i] * offset, z[i] + nz[i] * offset)
                .setColor(color)
                .setUv(u, (float) row / (rows - 1))
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx[i] * normalSign, ny[i] * normalSign, nz[i] * normalSign);
    }

    private float u(int col) {
        return (float) col / (cols - 1);
    }
}
