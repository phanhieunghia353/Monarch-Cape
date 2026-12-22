package com.monarchcape.mixin;

import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.physics.CapeSimManager;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the pose chosen in the cape studio on top of the vanilla animation. */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin extends HumanoidModel<AvatarRenderState> {
    protected PlayerModelMixin(ModelPart root) {
        super(root);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
    private void monarchCape$applyHeroPose(AvatarRenderState state, CallbackInfo ci) {
        MonarchCapeConfig.HeroPose pose = CapeSimManager.activePose(state);
        if (pose == MonarchCapeConfig.HeroPose.NONE || state.isCrouching) {
            return;
        }
        if (state.swingAnimation <= 0.0f && !state.isUsingItem) {
            monarchCape$poseArms(pose, state.ageInTicks);
        }
        monarchCape$poseLegs(state);
    }

    @Unique
    private void monarchCape$poseArms(MonarchCapeConfig.HeroPose pose, float ageInTicks) {
        float armAngle = MonarchCapeConfig.get().skyArmAngle;
        float breath = Mth.sin(ageInTicks * 0.045f) * 0.03f;
        switch (pose) {
            case OUTSTRETCHED -> {
                float spread = armAngle + breath;
                monarchCape$rotate(rightArm, -0.20f, 0.20f, spread);
                monarchCape$rotate(leftArm, -0.20f, -0.20f, -spread);
            }
            case MONARCH_CROSSED -> {
                monarchCape$rotate(rightArm, -0.92f + breath * 0.4f, -0.56f, -0.34f);
                monarchCape$rotate(leftArm, -0.86f + breath * 0.4f, 0.56f, 0.34f);
            }
            case EMPEROR_BEHIND_BACK -> {
                monarchCape$rotate(rightArm, 0.50f, 0.44f, -0.35f);
                monarchCape$rotate(leftArm, 0.48f, -0.44f, 0.35f);
            }
            case HERO_HANDS_ON_HIPS -> {
                float elbow = 0.46f + breath * 0.3f;
                monarchCape$rotate(rightArm, -0.30f, 0.40f, elbow);
                monarchCape$rotate(leftArm, -0.30f, -0.40f, -elbow);
            }
            case DIVINE_ASCENSION -> {
                float raise = Math.min(2.35f, armAngle + 0.55f) + breath;
                monarchCape$rotate(rightArm, -0.36f, 0.25f, raise);
                monarchCape$rotate(leftArm, -0.36f, -0.25f, -raise);
            }
            case NONE -> {}
        }
    }

    /** One knee bent while flying, a slightly wider stance while standing still. */
    @Unique
    private void monarchCape$poseLegs(AvatarRenderState state) {
        if (CapeSimManager.isAirborne(state)) {
            float sway = Mth.cos(state.ageInTicks * 0.04f) * 0.025f;
            rightLeg.xRot = 0.35f + sway;
            rightLeg.zRot = 0.055f;
            leftLeg.xRot = 0.04f - sway;
            leftLeg.zRot = -0.045f;
        } else if (state.walkAnimationSpeed < 0.06f) {
            rightLeg.zRot = 0.065f;
            leftLeg.zRot = -0.065f;
        }
    }

    @Unique
    private static void monarchCape$rotate(ModelPart part, float x, float y, float z) {
        part.xRot = x;
        part.yRot = y;
        part.zRot = z;
    }
}
