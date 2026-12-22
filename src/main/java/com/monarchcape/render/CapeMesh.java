package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.monarchcape.physics.CapeSimulation;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * A copy of the cloth in model space for one submitted frame. Geometry is drawn after the frame has been submitted, when
 * the simulation may already have moved on, so the mesh must not share arrays with it.
 */
final class CapeMesh {
    private static final int COLS = CapeSimulation.COLS;
    private static final int ROWS = CapeSimulation.ROWS;
    private static final float HALF_THICKNESS = 0.009f;

    private final float[] x = new float[CapeSimulation.NODE_COUNT];
    private final float[] y = new float[CapeSimulation.NODE_COUNT];
    private final float[] z = new float[CapeSimulation.NODE_COUNT];
    private final float[] nx = new float[CapeSimulation.NODE_COUNT];
    private final float[] ny = new float[CapeSimulation.NODE_COUNT];
    private final float[] nz = new float[CapeSimulation.NODE_COUNT];

    CapeMesh(CapeSimulation sim, Matrix4f toModel) {
        Matrix3f normalToModel = toModel.normal(new Matrix3f());
        Vector3f v = new Vector3f();
        for (int i = 0; i < x.length; i++) {
            toModel.transformPosition(sim.rx[i], sim.ry[i], sim.rz[i], v);
            x[i] = v.x;
            y[i] = v.y;
            z[i] = v.z;

            normalToModel.transform(sim.nx[i], sim.ny[i], sim.nz[i], v);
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

    /** Draws the outer side, plus the rim that closes the gap between both sides. */
    void drawOuter(PoseStack.Pose pose, VertexConsumer consumer, int color, int rimColor, int light) {
        for (int r = 0; r < ROWS - 1; r++) {
            for (int c = 0; c < COLS - 1; c++) {
                outer(pose, consumer, c, r, color, light);
                outer(pose, consumer, c + 1, r, color, light);
                outer(pose, consumer, c + 1, r + 1, color, light);
                outer(pose, consumer, c, r + 1, color, light);
            }
            rim(pose, consumer, 0, r, 0, r + 1, rimColor, light);
            rim(pose, consumer, COLS - 1, r + 1, COLS - 1, r, rimColor, light);
        }
        for (int c = 0; c < COLS - 1; c++) {
            rim(pose, consumer, c, ROWS - 1, c + 1, ROWS - 1, rimColor, light);
        }
    }

    /** Draws the inner side with opposite winding and a mirrored texture. */
    void drawInner(PoseStack.Pose pose, VertexConsumer consumer, int color, int light) {
        for (int r = 0; r < ROWS - 1; r++) {
            for (int c = 0; c < COLS - 1; c++) {
                inner(pose, consumer, c, r, color, light);
                inner(pose, consumer, c, r + 1, color, light);
                inner(pose, consumer, c + 1, r + 1, color, light);
                inner(pose, consumer, c + 1, r, color, light);
            }
        }
    }

    private void rim(PoseStack.Pose pose, VertexConsumer consumer, int c0, int r0, int c1, int r1, int color, int light) {
        vertex(pose, consumer, c0, r0, u(c0), HALF_THICKNESS, 1.0f, color, light);
        vertex(pose, consumer, c0, r0, u(c0), -HALF_THICKNESS, 1.0f, color, light);
        vertex(pose, consumer, c1, r1, u(c1), -HALF_THICKNESS, 1.0f, color, light);
        vertex(pose, consumer, c1, r1, u(c1), HALF_THICKNESS, 1.0f, color, light);
    }

    private void outer(PoseStack.Pose pose, VertexConsumer consumer, int col, int row, int color, int light) {
        vertex(pose, consumer, col, row, u(col), HALF_THICKNESS, 1.0f, color, light);
    }

    private void inner(PoseStack.Pose pose, VertexConsumer consumer, int col, int row, int color, int light) {
        vertex(pose, consumer, col, row, 1.0f - u(col), -HALF_THICKNESS, -1.0f, color, light);
    }

    private void vertex(
            PoseStack.Pose pose, VertexConsumer consumer,
            int col, int row, float u, float offset, float normalSign,
            int color, int light
    ) {
        int i = CapeSimulation.idx(col, row);
        consumer.addVertex(pose, x[i] + nx[i] * offset, y[i] + ny[i] * offset, z[i] + nz[i] * offset)
                .setColor(color)
                .setUv(u, (float) row / (ROWS - 1))
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx[i] * normalSign, ny[i] * normalSign, nz[i] * normalSign);
    }

    private static float u(int col) {
        return (float) col / (COLS - 1);
    }
}
