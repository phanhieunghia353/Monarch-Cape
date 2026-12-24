package com.monarchcape.compat;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.irisshaders.iris.api.v0.IrisApi;
import net.irisshaders.iris.api.v0.IrisProgram;
import net.irisshaders.iris.api.v0.IrisShadowProgram;

/** Only touch this class when Iris is installed. */
public final class IrisIntegration {
    private IrisIntegration() {}

    /** Whether the scene is being drawn with a shader pack, not counting its shadow pass. */
    public static boolean isShadingWithPack() {
        IrisApi iris = IrisApi.getInstance();
        return iris.isShaderPackInUse() && !iris.isRenderingShadowPass();
    }

    /** Tells shader packs to draw a custom pipeline like any other entity. */
    public static void drawAsEntity(RenderPipeline pipeline) {
        IrisApi iris = IrisApi.getInstance();
        iris.assignPipeline(pipeline, IrisProgram.ENTITIES);
        iris.assignPipelineShadow(pipeline, IrisShadowProgram.SHADOW_ENTITIES);
    }
}
