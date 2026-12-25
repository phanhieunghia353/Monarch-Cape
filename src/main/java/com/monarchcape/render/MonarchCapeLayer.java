package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.compat.IrisIntegration;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.physics.CapeAnimator;
import com.monarchcape.physics.CapeSimManager;
import com.monarchcape.util.Colors;
import net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhases;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Moves the cape of a player on and submits it for drawing. */
public class MonarchCapeLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static final float RIM_SHADE = 0.85f;
    /** Distance in blocks up to which the cape is drawn as fine as it can be, and up to which a little coarser. */
    private static final float CLOSE = 14f;
    private static final float FAR = 36f;

    private final RenderLayerParent<AvatarRenderState, PlayerModel> renderer;

    public MonarchCapeLayer(RenderLayerParent<AvatarRenderState, PlayerModel> renderer) {
        super(renderer);
        this.renderer = renderer;
    }

    @Override
    public void submit(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int packedLight,
            AvatarRenderState state,
            float yRot,
            float xRot
    ) {
        if (!CapeSimManager.shouldRenderFor(state)) {
            return;
        }

        // The cloth lives relative to the player's feet in world axes, the layer draws in model space
        PoseStack root = new PoseStack();
        if (renderer instanceof AvatarRendererTransformAccess access) {
            access.monarchCape$applyRootTransform(state, root);
        }
        Matrix4f playerToModel = new Matrix4f(root.last().pose()).invert();
        CapeAnimator cape = CapeSimManager.animatorFor(state);
        moveOn(cape, state, root, playerToModel);

        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        Matrix4f toView = new Matrix4f(poseStack.last().pose()).mul(playerToModel);
        CapeVertices.Look look = new CapeVertices.Look(cfg.outerColor, cfg.innerColor, Colors.shade(cfg.outerColor, RIM_SHADE), packedLight, IrisIntegration.entityIds());
        collector.submitCustom(SubmitRenderPhases.SOLID, new CapeRenderer.Submit(
                cape, CapeRenderer.meshOf(cape), toView, CapeSimManager.isInMenu(state),
                RenderTypes.armorCutoutNoCull(MonarchTextureManager.getOuterTexture()),
                RenderTypes.armorCutoutNoCull(MonarchTextureManager.getInnerTexture()),
                look, detailAt(toView)));
    }

    private void moveOn(CapeAnimator cape, AvatarRenderState state, PoseStack root, Matrix4f playerToModel) {
        double clock = CapeSimManager.clockFor(state);
        if (!cape.isNewFrame(clock)) {
            return;
        }
        PlayerModel model = getParentModel();
        boolean armored = !state.headEquipment.isEmpty() || !state.chestEquipment.isEmpty()
                || !state.legsEquipment.isEmpty() || !state.feetEquipment.isEmpty();
        CapeFitting.captureBodyPose(cape.bodyShield(), model, armored, playerToModel);
        CapeFitting.anchorToShoulders(cape, model.body, !state.chestEquipment.isEmpty(), root);
        cape.advance(CapeSimManager.blocks(), state.x, state.y, state.z, state.bodyRot, clock,
                CapeSimManager.isAirborne(state), CapeSimManager.freefallIntensity(state));
    }

    /** Into how many parts to split each cell of the cloth, along both sides. */
    private static int detailAt(Matrix4f toView) {
        float distance = toView.getTranslation(new Vector3f()).length() / toView.getScale(new Vector3f()).x;
        return distance < CLOSE ? 3 : distance < FAR ? 2 : 1;
    }
}
