package com.monarchcape.render;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;

/**
 * Where the parts of a vertex are, in bytes from its start, or -1 for parts that a format does not have. The game's format
 * for entities gets more of them while a shader pack is in use.
 */
record VertexLayout(
        VertexFormat format, int size,
        int position, int color, int uv, int overlay, int light, int normal,
        int entityIds, int textureCentre, int tangent
) {
    static VertexLayout of(VertexFormat format) {
        return new VertexLayout(format, format.getVertexSize(),
                offset(format, "Position"), offset(format, "Color"), offset(format, "UV0"), offset(format, "UV1"),
                offset(format, "UV2"), offset(format, "Normal"),
                offset(format, "iris_Entity"), offset(format, "mc_midTexCoord"), offset(format, "at_tangent"));
    }

    private static int offset(VertexFormat format, String name) {
        for (VertexFormatElement element : format.getElements()) {
            if (element.name().equals(name)) {
                return element.offset();
            }
        }
        return -1;
    }
}
