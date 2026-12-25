package com.monarchcape.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.monarchcape.physics.CapeAnimator;
import net.fabricmc.fabric.api.client.rendering.v1.FeatureRendererRegistry;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureRendererType;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws capes from their own buffers. Handed to the game vertex by vertex, as other models are, a cape this large would cost
 * more time than everything else in the picture, once for every pass of a shader pack.
 */
public final class CapeRenderer implements FeatureRenderer<CapeRenderer.Submit> {
    private static final FeatureRendererType<Submit> TYPE = FeatureRendererType.create("Monarch Cape");

    /**
     * @param toView from positions relative to the player to those the scene is drawn in
     * @param inMenu whether the cape is lit as it is turned on the screen instead of in the world
     */
    record Submit(
            CapeAnimator cape, CapeMesh mesh, Matrix4f toView, boolean inMenu,
            RenderType outer, RenderType inner, CapeVertices.Look look, int detail
    ) implements SubmitNode {
        @Override
        public FeatureRendererType<Submit> featureType() {
            return TYPE;
        }
    }

    private record Draw(PreparedRenderType type, StagedVertexBuffer.ExecuteInfo geometry) {}

    private static final int TICKS_UNTIL_RELEASE = 100;
    private static final Map<CapeAnimator, CapeMesh> MESHES = new IdentityHashMap<>();

    /** What to draw for each group of capes, in the order in which the groups were prepared. */
    private final List<List<Draw>> groups = new ArrayList<>();

    private CapeRenderer() {}

    public static void register() {
        FeatureRendererRegistry.register(TYPE, CapeRenderer::new);
    }

    static CapeMesh meshOf(CapeAnimator cape) {
        return MESHES.computeIfAbsent(cape, key -> new CapeMesh());
    }

    /** Runs once per client tick and frees the buffers of capes that have not been drawn for a while. */
    public static void releaseUnused() {
        MESHES.values().removeIf(mesh -> {
            boolean unused = mesh.countTick() > TICKS_UNTIL_RELEASE;
            if (unused) {
                mesh.close();
            }
            return unused;
        });
    }

    @Override
    public void prepareGroup(FeatureFrameContext context, List<Submit> submits, boolean ordered) {
        List<Draw> draws = new ArrayList<>(2 * submits.size());
        for (Submit submit : submits) {
            CapeMesh mesh = submit.mesh;
            Matrix4f toView = submit.toView;
            Matrix3f turn = new Matrix3f();
            if (submit.inMenu) { // The mesh gets turned itself, or the light would turn with it
                toView.get3x3(turn);
                toView = new Matrix4f().setTranslation(toView.getTranslation(new Vector3f()));
            }
            mesh.update(submit.cape, turn, submit.outer.format(), submit.look, submit.detail);
            Matrix4fStack modelView = RenderSystem.getModelViewStack();
            modelView.pushMatrix();
            modelView.mul(beforeLayering(toView));
            draws.add(new Draw(submit.outer.prepare(), mesh.indices().outer(mesh.buffer())));
            draws.add(new Draw(submit.inner.prepare(), mesh.indices().inner(mesh.buffer())));
            modelView.popMatrix();
        }
        groups.add(draws);
    }

    /**
     * The render type moves what it draws a little towards the camera, by scaling it, and does so after this matrix. Around the
     * player instead of the camera that would do nothing, so their place is scaled here.
     */
    private static Matrix4f beforeLayering(Matrix4f toView) {
        Matrix4f layering = new Matrix4f();
        RenderSystem.getProjectionType().applyLayeringTransform(layering, 1f);
        Vector3f place = layering.transformDirection(toView.getTranslation(new Vector3f()));
        return new Matrix4f(toView).setTranslation(place);
    }

    @Override
    public void executeGroup(FeatureFrameContext context, OitStage stage, RenderPass pass, int group, List<Submit> submits, boolean ordered) {
        for (Draw draw : groups.get(group)) {
            if (stage == null) {
                draw.type.drawFromBuffer(draw.geometry, pass);
            } else {
                draw.type.drawFromBufferOit(draw.geometry, stage, pass);
            }
        }
    }

    @Override
    public void finishExecute(FeatureFrameContext context) {
        groups.clear();
    }
}
