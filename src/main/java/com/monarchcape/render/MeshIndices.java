package com.monarchcape.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The triangles between {@link CapeVertices}: the outer side first, then the rim, then the inner side. They are the same for
 * every cape of the same detail, so they stay on the graphics card.
 */
final class MeshIndices {
    /** Both triangles of a cell end in the same corner: some shader packs take the normal of a whole triangle from its last one. */
    private static final int[] CORNERS = {1, 2, 0, 2, 3, 0};

    private static final Map<SurfaceRefiner, MeshIndices> KNOWN = new IdentityHashMap<>();

    private final GpuBuffer buffer;
    private final int outerCount, innerCount;

    private MeshIndices(SurfaceRefiner refiner) {
        int cols = refiner.cols, rows = refiner.rows;
        int[] rim = refiner.rim();
        int cells = (cols - 1) * (rows - 1), side = cols * rows;
        outerCount = (cells + rim.length - 1) * CORNERS.length;
        innerCount = cells * CORNERS.length;
        ByteBuffer indices = MemoryUtil.memAlloc((outerCount + innerCount) * Short.BYTES);
        putSide(indices, refiner, 0, 1, cols);
        for (int k = 0; k < rim.length - 1; k++) {
            int outer = 2 * side + k, inner = outer + rim.length;
            putCell(indices, outer, inner, inner + 1, outer + 1);
        }
        putSide(indices, refiner, side, cols, 1);
        indices.flip();
        buffer = RenderSystem.getDevice().createBuffer(() -> "Monarch Cape indices", GpuBuffer.USAGE_INDEX, indices);
        MemoryUtil.memFree(indices);
    }

    static MeshIndices of(SurfaceRefiner refiner) {
        return KNOWN.computeIfAbsent(refiner, MeshIndices::new);
    }

    /**
     * @param first  first vertex of the side
     * @param second from the first corner of a cell to the second, which tells the side it is seen from
     * @param fourth the same to the fourth corner
     */
    private static void putSide(ByteBuffer indices, SurfaceRefiner refiner, int first, int second, int fourth) {
        for (int r = 0; r < refiner.rows - 1; r++) {
            for (int c = 0; c < refiner.cols - 1; c++) {
                int i = first + r * refiner.cols + c;
                putCell(indices, i, i + second, i + refiner.cols + 1, i + fourth);
            }
        }
    }

    private static void putCell(ByteBuffer indices, int... corners) {
        for (int corner : CORNERS) {
            indices.putShort((short) corners[corner]);
        }
    }

    StagedVertexBuffer.ExecuteInfo outer(GpuBuffer vertices) {
        return new StagedVertexBuffer.ExecuteInfo(vertices, buffer, IndexType.SHORT, 0, 0, outerCount, PrimitiveTopology.TRIANGLES);
    }

    StagedVertexBuffer.ExecuteInfo inner(GpuBuffer vertices) {
        return new StagedVertexBuffer.ExecuteInfo(vertices, buffer, IndexType.SHORT, 0, outerCount, innerCount, PrimitiveTopology.TRIANGLES);
    }
}
