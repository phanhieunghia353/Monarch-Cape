package com.monarchcape.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/** Implemented by the player renderer: applies the transform from model space to the player's position in the world. */
public interface AvatarRendererTransformAccess {
    void monarchCape$applyRootTransform(AvatarRenderState state, PoseStack poseStack);
}
