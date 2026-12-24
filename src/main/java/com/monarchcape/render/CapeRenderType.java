package com.monarchcape.render;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.monarchcape.MonarchCapeClient;
import com.monarchcape.compat.IrisIntegration;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Function;

/**
 * Same look as {@link RenderTypes#armorCutoutNoCull}, but made of triangles. Iris replaces the normals of quads with one
 * flat normal per quad, which shows every cell of the cloth; it leaves the smooth normals of triangles alone.
 * Shader packs may still shade each triangle flat, so with a pack the mesh is also split finer.
 */
public final class CapeRenderType {
    private static final Logger LOGGER = LoggerFactory.getLogger("monarchcape");

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
                    .withLocation(MonarchCapeClient.id("pipeline/cape"))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .withShaderDefine("ALPHA_CUTOUT", 0.1f)
                    .withShaderDefine("NO_OVERLAY")
                    .withShaderDefine("PER_FACE_LIGHTING")
                    .withCull(false)
                    .withColorTargetState(ColorTargetState.DEFAULT)
                    .build());

    private static final Function<Identifier, RenderType> TRIANGLES = Util.memoize(texture -> RenderType.create(
            "monarch_cape",
            RenderSetup.builder(PIPELINE)
                    .withTexture("Sampler0", texture)
                    .useLightmap()
                    .useOverlay()
                    .setLayeringTransform(LayeringTransform.VIEW_OFFSET_Z_LAYERING)
                    .affectsCrumbling()
                    .setOutline(RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                    .createRenderSetup()));

    private static final int DETAIL_WITH_SHADERS = 2;

    private static boolean irisInstalled = false;
    private static boolean useTriangles = true;

    private CapeRenderType() {}

    /** Has to run while the game starts, before pipelines are compiled and shader packs loaded. */
    public static void register() {
        irisInstalled = FabricLoader.getInstance().isModLoaded("iris");
        if (!irisInstalled) {
            return;
        }
        try {
            IrisIntegration.drawAsEntity(PIPELINE);
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("Iris did not accept the cape's render pipeline, shading will be less smooth", e);
            useTriangles = false;
        }
    }

    /** How many parts to split each cell of the cloth into, along both sides. */
    static int detail() {
        return irisInstalled && useTriangles && IrisIntegration.isShadingWithPack() ? DETAIL_WITH_SHADERS : 1;
    }

    static RenderType of(Identifier texture) {
        return useTriangles ? TRIANGLES.apply(texture) : RenderTypes.armorCutoutNoCull(texture);
    }
}
