package com.monarchcape.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.config.MonarchCapeConfig;
import com.monarchcape.render.AvatarRendererTransformAccess;
import com.monarchcape.render.MonarchCapeLayer;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.entity.ClientAvatarEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin<AvatarlikeEntity extends Avatar & ClientAvatarEntity>
        extends LivingEntityRenderer<AvatarlikeEntity, AvatarRenderState, PlayerModel>
        implements AvatarRendererTransformAccess {

    protected AvatarRendererMixin(EntityRendererProvider.Context context, PlayerModel model, float shadowRadius) {
        super(context, model, shadowRadius);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void monarchCape$addCapeLayer(EntityRendererProvider.Context context, boolean slim, CallbackInfo ci) {
        this.addLayer(new MonarchCapeLayer(this));
    }

    @Override
    public void monarchCape$applyRootTransform(AvatarRenderState state, PoseStack poseStack) {
        float s = state.scale;
        poseStack.scale(s, s, s);
        this.setupRotations(state, poseStack, state.bodyRot, s);
        poseStack.scale(-1.0F, -1.0F, 1.0F);
        this.scale(state, poseStack);
        poseStack.translate(0.0F, -1.501F, 0.0F);
    }

    @Override
    protected AABB getBoundingBoxForCulling(AvatarlikeEntity entity, float partialTick) {
        AABB box = super.getBoundingBoxForCulling(entity, partialTick);
        // The cape reaches far beyond the player and must not vanish when the player leaves the screen
        return MonarchCapeConfig.get().enabled ? box.inflate(12.0D, 8.0D, 12.0D) : box;
    }
}
