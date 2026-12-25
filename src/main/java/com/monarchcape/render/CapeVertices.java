package com.monarchcape.render;

import com.monarchcape.physics.CapeAnimator;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * The vertices of one cape as the graphics card reads them: the outer side row by row, the inner side in the same order, then
 * the rim between them, once along its outer edge and once along its inner one.
 */
final class CapeVertices implements AutoCloseable {
    /** What stays the same for the whole cape. */
    record Look(int outerColor, int innerColor, int rimColor, int light, long entityIds) {}

    private static final float HALF_THICKNESS = 0.009f;
    private static final Matrix3f UPRIGHT = new Matrix3f();
    private static final float SAME = 1.0e-4f;
    /** Fourth byte of a tangent, -1: seen with the normal towards the viewer, the texture runs right and down. */
    private static final int MIRRORED = 0x81 << 24;

    private final VertexLayout layout;
    private final SurfaceRefiner refiner;
    private final int[] rim;
    private final int side;
    private final ByteBuffer bytes;
    private final float[] x, y, z, nx, ny, nz;
    /** Packed normals or tangents of one side. */
    private final int[] packed;

    CapeVertices(VertexLayout layout, SurfaceRefiner refiner) {
        this.layout = layout;
        this.refiner = refiner;
        rim = refiner.rim();
        side = refiner.cols * refiner.rows;
        bytes = MemoryUtil.memCalloc((side + rim.length) * 2 * layout.size());
        x = new float[side];
        y = new float[side];
        z = new float[side];
        nx = new float[side];
        ny = new float[side];
        nz = new float[side];
        packed = new int[side];
    }

    VertexLayout layout() {
        return layout;
    }

    ByteBuffer bytes() {
        return bytes;
    }

    void writeLook(Look look) {
        for (int i = 0; i < side; i++) {
            float u = (float) (i % refiner.cols) / (refiner.cols - 1), v = (float) (i / refiner.cols) / (refiner.rows - 1);
            writeLook(i, u, v, look.outerColor, look);
            writeLook(side + i, 1f - u, v, look.innerColor, look); // Mirrored, so that a picture reads the right way round
        }
        for (int k = 0; k < rim.length; k++) {
            float u = (float) (rim[k] % refiner.cols) / (refiner.cols - 1), v = (float) (rim[k] / refiner.cols) / (refiner.rows - 1);
            writeLook(2 * side + k, u, v, look.rimColor, look);
            writeLook(2 * side + rim.length + k, u, v, look.rimColor, look);
        }
    }

    private void writeLook(int vertex, float u, float v, int color, Look look) {
        int at = vertex * layout.size();
        bytes.putInt(at + layout.color(), Integer.reverseBytes(Integer.rotateLeft(color, 8)));
        bytes.putFloat(at + layout.uv(), u).putFloat(at + layout.uv() + 4, v);
        bytes.putInt(at + layout.overlay(), OverlayTexture.NO_OVERLAY);
        bytes.putInt(at + layout.light(), look.light);
        if (layout.entityIds() >= 0) {
            bytes.putLong(at + layout.entityIds(), look.entityIds);
        }
        if (layout.textureCentre() >= 0) {
            bytes.putFloat(at + layout.textureCentre(), 0.5f).putFloat(at + layout.textureCentre() + 4, 0.5f);
        }
    }

    /** Writes normals, and the direction in which the texture runs across the cape for the relief of shader packs. */
    void writeShading(CapeAnimator.Surface surface, Matrix3f toView) {
        refiner.smooth(surface.nx, nx);
        refiner.smooth(surface.ny, ny);
        refiner.smooth(surface.nz, nz);
        turn(toView, nx, ny, nz);
        normalize(nx, ny, nz);
        writeDirections(layout.normal(), nx, ny, nz, 0);
        if (layout.tangent() >= 0) {
            refinePlaces(surface, toView);
            findTangents();
            writeDirections(layout.tangent(), x, y, z, MIRRORED);
        }
    }

    /** Replaces the places by the directions across the cape. */
    private void findTangents() {
        for (int row = 0; row < side; row += refiner.cols) {
            float lastX = x[row], lastY = y[row], lastZ = z[row];
            for (int i = row; i < row + refiner.cols; i++) {
                int right = Math.min(i + 1, row + refiner.cols - 1);
                float tx = x[right] - lastX, ty = y[right] - lastY, tz = z[right] - lastZ;
                float along = tx * nx[i] + ty * ny[i] + tz * nz[i];
                lastX = x[i];
                lastY = y[i];
                lastZ = z[i];
                x[i] = tx - along * nx[i];
                y[i] = ty - along * ny[i];
                z[i] = tz - along * nz[i];
            }
        }
        normalize(x, y, z);
    }

    private static void normalize(float[] xs, float[] ys, float[] zs) {
        for (int i = 0; i < xs.length; i++) {
            float size = 1f / (Mth.sqrt(xs[i] * xs[i] + ys[i] * ys[i] + zs[i] * zs[i]) + 1.0e-9f);
            xs[i] *= size;
            ys[i] *= size;
            zs[i] *= size;
        }
    }

    /** Writes a direction for every vertex of the outer side and the opposite one for the inner side. */
    private void writeDirections(int part, float[] xs, float[] ys, float[] zs, int lastByte) {
        pack(xs, ys, zs, 127f, lastByte);
        writePacked(part);
        pack(xs, ys, zs, -127f, lastByte);
        writePacked(part + side * layout.size());
        copyToRim(part, 0);
    }

    private void pack(float[] xs, float[] ys, float[] zs, float scale, int lastByte) {
        for (int i = 0; i < packed.length; i++) {
            packed[i] = round(xs[i] * scale) | round(ys[i] * scale) << 8 | round(zs[i] * scale) << 16 | lastByte;
        }
    }

    private static int round(float value) {
        return (int) (value + 128.5f) - 128 & 0xFF;
    }

    private void writePacked(int at) {
        int size = layout.size();
        for (int i = 0; i < packed.length; i++) {
            bytes.putInt(at + i * size, packed[i]);
        }
    }

    void writePlaces(CapeAnimator.Surface surface, Matrix3f toView) {
        refinePlaces(surface, toView);
        writePlaces(layout.position(), HALF_THICKNESS);
        writePlaces(layout.position() + side * layout.size(), -HALF_THICKNESS);
        for (int part = 0; part < 3 * Float.BYTES; part += Float.BYTES) {
            copyToRim(layout.position() + part, side * layout.size());
        }
    }

    private void writePlaces(int at, float thickness) {
        int size = layout.size();
        for (int i = 0; i < side; i++) {
            int vertex = at + i * size;
            bytes.putFloat(vertex, x[i] + nx[i] * thickness);
            bytes.putFloat(vertex + 4, y[i] + ny[i] * thickness);
            bytes.putFloat(vertex + 8, z[i] + nz[i] * thickness);
        }
    }

    private void refinePlaces(CapeAnimator.Surface surface, Matrix3f toView) {
        refiner.smooth(surface.x, x);
        refiner.smooth(surface.y, y);
        refiner.smooth(surface.z, z);
        refiner.keepAbove(surface.lowest, y);
        turn(toView, x, y, z);
    }

    /** In the world nothing has to be turned, only in menus. */
    private static void turn(Matrix3f toView, float[] xs, float[] ys, float[] zs) {
        if (toView.equals(UPRIGHT, SAME)) {
            return;
        }
        Vector3f point = new Vector3f();
        for (int i = 0; i < xs.length; i++) {
            toView.transform(xs[i], ys[i], zs[i], point);
            xs[i] = point.x;
            ys[i] = point.y;
            zs[i] = point.z;
        }
    }

    /**
     * The rim is lit like the outer side.
     *
     * @param part  offset of four bytes of a vertex
     * @param other distance between the vertices that the outer and the inner edge of the rim get them from
     */
    private void copyToRim(int part, int other) {
        int size = layout.size(), outerEdge = 2 * side * size + part, innerEdge = outerEdge + rim.length * size;
        for (int k = 0; k < rim.length; k++) {
            int from = rim[k] * size + part;
            bytes.putInt(outerEdge + k * size, bytes.getInt(from));
            bytes.putInt(innerEdge + k * size, bytes.getInt(from + other));
        }
    }

    @Override
    public void close() {
        MemoryUtil.memFree(bytes);
    }
}
