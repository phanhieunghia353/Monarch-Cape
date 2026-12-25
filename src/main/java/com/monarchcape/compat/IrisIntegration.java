package com.monarchcape.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What shader packs are told about the cape. Works without Iris as well. */
public final class IrisIntegration {
    private static final Logger LOGGER = LoggerFactory.getLogger("monarchcape");

    private static boolean available = FabricLoader.getInstance().isModLoaded("iris");

    private IrisIntegration() {}

    /** The entity, block entity and item that are being submitted, as Iris stores them with every vertex of an entity. */
    public static long entityIds() {
        if (!available) {
            return 0L;
        }
        try {
            return IrisState.entityIds();
        } catch (LinkageError e) {
            LOGGER.warn("This version of Iris does not tell which entity is being drawn, shader packs will not recognize the cape", e);
            available = false;
            return 0L;
        }
    }

    /** Only loaded when Iris is installed. */
    private static final class IrisState {
        static long entityIds() {
            CapturedRenderingState state = CapturedRenderingState.INSTANCE;
            return state.getCurrentRenderedEntity() & 0xFFFFL
                    | (state.getCurrentRenderedBlockEntity() & 0xFFFFL) << 16
                    | (state.getCurrentRenderedItem() & 0xFFFFL) << 32;
        }
    }
}
