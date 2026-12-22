package com.monarchcape.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.monarchcape.physics.CapeSimManager;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.gui.pip.GuiEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the inventory-style player preview, which must not advance the cape worn by the player in the world. */
@Mixin(GuiEntityRenderer.class)
public class GuiEntityRendererMixin {
    private static final String RENDER_TO_TEXTURE =
            "renderToTexture(Lnet/minecraft/client/renderer/state/gui/pip/GuiEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V";

    @Inject(method = RENDER_TO_TEXTURE, at = @At("HEAD"))
    private void monarchCape$beginPreview(GuiEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
        CapeSimManager.setRenderingPreview(true);
    }

    @Inject(method = RENDER_TO_TEXTURE, at = @At("RETURN"))
    private void monarchCape$endPreview(GuiEntityRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CallbackInfo ci) {
        CapeSimManager.setRenderingPreview(false);
    }
}
