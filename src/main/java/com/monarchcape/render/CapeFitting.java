package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.physics.BodyShield;
import com.monarchcape.physics.CapeSimulation;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Fits the cape to a posed player model: where it is pinned and which body parts it has to stay clear of. */
public final class CapeFitting {
    /** A chestplate is one pixel thicker than the body. */
    private static final float ARMOR_THICKNESS = 0.0625f;

    private CapeFitting() {}

    /**
     * Pins the top row of the cloth to a shallow arc across the upper back.
     *
     * @param root transform from model space to the player's feet
     */
    public static void anchorToShoulders(CapeSimulation sim, ModelPart body, boolean chestplate, PoseStack root) {
        root.pushPose();
        body.translateAndRotate(root);
        Matrix4f bodyToPlayer = root.last().pose();
        float halfWidth = Mth.lerp(sim.skyBlend(), 0.42f, 0.48f);
        float armor = chestplate ? ARMOR_THICKNESS : 0.0f;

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
    public static void captureBodyPose(BodyShield shield, HumanoidModel<?> model, boolean armored, Matrix4f playerToModel) {
        // Pixels added around each part: the skin's outer layer is 0.25-0.5, armor is 1
        float inflate = armored ? 1.3f : 0.6f;
        shield.begin(playerToModel);
        // The head stops short of the neck: the collar is pinned right under it and would otherwise be pushed out
        addPart(shield, model.head, -4, -8, -4, 4, -1.0f - inflate, 4, inflate);
        addPart(shield, model.body, -4, 0, -2, 4, 12, 2, inflate);
        addPart(shield, model.rightArm, -3, -2, -2, 1, 10, 2, inflate);
        addPart(shield, model.leftArm, -1, -2, -2, 3, 10, 2, inflate);
        addPart(shield, model.rightLeg, -2, 0, -2, 2, 12, 2, inflate);
        addPart(shield, model.leftLeg, -2, 0, -2, 2, 12, 2, inflate);
        shield.addBox(betweenLegs(model.rightLeg, model.leftLeg), -4, 0, -2, 4, 12, 2, inflate);
    }

    /** Cloth that gets between the legs would be cut in two as soon as the player goes on, so it never does. */
    private static Matrix4f betweenLegs(ModelPart right, ModelPart left) {
        return new Matrix4f().translate((right.x + left.x) / 32f, (right.y + left.y) / 32f, (right.z + left.z) / 32f)
                .rotateZYX(0.5f * (right.zRot + left.zRot), 0.5f * (right.yRot + left.yRot), 0.5f * (right.xRot + left.xRot));
    }

    private static void addPart(BodyShield shield, ModelPart part, float x0, float y0, float z0, float x1, float y1, float z1, float inflate) {
        PoseStack partPose = new PoseStack();
        part.translateAndRotate(partPose);
        shield.addBox(partPose.last().pose(), x0, y0, z0, x1, y1, z1, inflate);
    }
}
