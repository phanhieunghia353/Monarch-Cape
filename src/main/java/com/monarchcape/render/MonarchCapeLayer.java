package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.physics.BodyShield;
import com.monarchcape.physics.CapeSimManager;
import com.monarchcape.physics.CapeSimulation;
import com.monarchcape.util.Colors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Steps the cape simulation for a player and submits the resulting mesh, one pass per side. */
public class MonarchCapeLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    /** A chestplate is one pixel thicker than the body. */
    private static final float ARMOR_THICKNESS = 0.0625f;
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

        CapeSimulation sim = CapeSimManager.simFor(state);
        float clock = CapeSimManager.clockFor(state);
        if (sim.needsStep(clock)) {
            captureBodyPose(sim.bodyShield, state, modelToPlayer, playerToModel);
        }
        anchorToShoulders(sim, state, root);
        sim.update(
                Minecraft.getInstance().level,
                state.x, state.y, state.z,
                state.bodyRot,
                clock,
                CapeSimManager.isAirborne(state),
                CapeSimManager.freefallIntensity(state)
        );

        CapeMesh mesh = new CapeMesh(sim, playerToModel);
        MonarchCapeConfig cfg = MonarchCapeConfig.get();
        int outerColor = cfg.outerColor;
        int innerColor = cfg.innerColor;
        int rimColor = Colors.shade(outerColor, RIM_SHADE);
        collector.submitCustomGeometry(
                poseStack,
                RenderTypes.armorCutoutNoCull(MonarchTextureManager.getOuterTexture()),
                (pose, consumer) -> mesh.drawOuter(pose, consumer, outerColor, rimColor, packedLight));
        collector.submitCustomGeometry(
                poseStack,
                RenderTypes.armorCutoutNoCull(MonarchTextureManager.getInnerTexture()),
                (pose, consumer) -> mesh.drawInner(pose, consumer, innerColor, packedLight));
    }

    /** Pins the top row of the cloth to a shallow arc across the upper back. */
    private void anchorToShoulders(CapeSimulation sim, AvatarRenderState state, PoseStack root) {
        root.pushPose();
        this.getParentModel().body.translateAndRotate(root);
        Matrix4f bodyToPlayer = root.last().pose();
        float halfWidth = Mth.lerp(sim.skyBlend(), 0.42f, 0.48f);
        float armor = state.chestEquipment.isEmpty() ? 0.0f : ARMOR_THICKNESS;

        Vector3f anchor = new Vector3f();
        for (int c = 0; c < CapeSimulation.COLS; c++) {
            float u = ((float) c / (CapeSimulation.COLS - 1)) - 0.5f;
            float x = u * (halfWidth * 2.0f);
            float y = -0.015f + Math.abs(u) * 0.035f;
            float z = 0.142f - (0.25f - u * u) * 0.035f + armor;
            bodyToPlayer.transformPosition(x, y, z, anchor);
            sim.setShoulderAnchor(c, anchor.x, anchor.y, anchor.z);
        }
        root.popPose();
    }

    /** Hands the already animated body parts (swinging legs, crouching, hero poses) to the cloth collision. */
    private void captureBodyPose(BodyShield shield, AvatarRenderState state, Matrix4f modelToPlayer, Matrix4f playerToModel) {
        boolean armored = !state.headEquipment.isEmpty() || !state.chestEquipment.isEmpty()
                || !state.legsEquipment.isEmpty() || !state.feetEquipment.isEmpty();
        // Pixels added around each part: the skin's outer layer is 0.25-0.5, armor is 1
        float inflate = armored ? 1.3f : 0.6f;
        PlayerModel model = this.getParentModel();
        shield.begin(modelToPlayer, playerToModel);
        // The head stops short of the neck: the collar is pinned right under it and would otherwise be pushed out
        addPart(shield, model.head, -4, -8, -4, 4, -1.0f - inflate, 4, inflate);
        addPart(shield, model.body, -4, 0, -2, 4, 12, 2, inflate);
        addPart(shield, model.rightArm, -3, -2, -2, 1, 10, 2, inflate);
        addPart(shield, model.leftArm, -1, -2, -2, 3, 10, 2, inflate);
        addPart(shield, model.rightLeg, -2, 0, -2, 2, 12, 2, inflate);
        addPart(shield, model.leftLeg, -2, 0, -2, 2, 12, 2, inflate);
    }

    private static void addPart(BodyShield shield, ModelPart part, float x0, float y0, float z0, float x1, float y1, float z1, float inflate) {
        PoseStack partPose = new PoseStack();
        part.translateAndRotate(partPose);
        shield.addBox(partPose.last().pose(), x0, y0, z0, x1, y1, z1, inflate);
    }
}
