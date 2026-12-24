package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.physics.CapeSimManager;
import com.monarchcape.physics.CapeSimulation;
import com.monarchcape.util.Colors;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.joml.Matrix4f;

/** Steps the cape simulation for a player and submits the resulting mesh, one pass per side. */
public class MonarchCapeLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    private static final float RIM_SHADE = 0.85f;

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
        Matrix4f modelToPlayer = new Matrix4f(root.last().pose());
        Matrix4f playerToModel = new Matrix4f(modelToPlayer).invert();

        PlayerModel model = this.getParentModel();
        CapeSimulation sim = CapeSimManager.simFor(state);
        float clock = CapeSimManager.clockFor(state);
        if (sim.needsStep(clock)) {
            boolean armored = !state.headEquipment.isEmpty() || !state.chestEquipment.isEmpty()
                    || !state.legsEquipment.isEmpty() || !state.feetEquipment.isEmpty();
            CapeFitting.captureBodyPose(sim.bodyShield, model, armored, playerToModel);
        }
        CapeFitting.anchorToShoulders(sim, model.body, !state.chestEquipment.isEmpty(), root);
        sim.update(
                CapeSimManager.blocks(),
                state.x, state.y, state.z,
                state.bodyRot,
                clock,
                CapeSimManager.isAirborne(state),
                CapeSimManager.freefallIntensity(state)
        );

        RenderType outerType = CapeRenderType.of(MonarchTextureManager.getOuterTexture());
        RenderType innerType = CapeRenderType.of(MonarchTextureManager.getInnerTexture());
        CapeMesh mesh = new CapeMesh(sim, playerToModel, outerType.primitiveTopology(), CapeRenderType.detail());
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        int outerColor = cfg.outerColor;
        int innerColor = cfg.innerColor;
        int rimColor = Colors.shade(outerColor, RIM_SHADE);
        collector.submitCustomGeometry(
                poseStack,
                outerType,
                (pose, consumer) -> mesh.drawOuter(pose, consumer, outerColor, rimColor, packedLight));
        collector.submitCustomGeometry(
                poseStack,
                innerType,
                (pose, consumer) -> mesh.drawInner(pose, consumer, innerColor, packedLight));
    }
}
