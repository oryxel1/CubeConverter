package net.pistonmaster.cubeconverter.geometry;

import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.function.IntBinaryOperator;

/** Emit visible voxels directly to the host without allocating intermediate models. */
public final class MeshExtrusion {
    private MeshExtrusion() {}

    @FunctionalInterface
    public interface Sink {
        void voxel(float x, float y, float z, float width, float height, float depth, float u, float v);
    }

    public static void extrude(Vector3fc origin, Vector3fc scale, boolean usePixelDepth,
                               float width, float height, int columns, int rows,
                               IntBinaryOperator alpha, int limit, Sink sink) {
        if (columns <= 0 || rows <= 0 || limit < 0 || !(width > 0 && height > 0))
            throw new IllegalArgumentException("Invalid sprite dimensions or limit");
        float dx = width / columns;
        float dz = height / rows;
        float depth = Math.max(dx, dz) * (usePixelDepth ? Math.max(columns, rows) / 16F : 1F);
        var size = new Vector3f(scale).mul(dx, depth, dz);
        if (!size.isFinite() || !origin.isFinite()) throw new IllegalArgumentException("Non-finite texture mesh transform");
        int count = 0;
        for (int z = 0; z < rows; z++) {
            for (int x = 0; x < columns; x++) {
                if (alpha.applyAsInt(x, z) < 2) continue;
                if (count++ >= limit) throw new IllegalArgumentException("Too many texture mesh voxels");
                float px = origin.x() + x * size.x;
                float pz = origin.z() + z * size.z;
                if (!Float.isFinite(px) || !Float.isFinite(pz)) throw new IllegalArgumentException("Non-finite voxel");
                sink.voxel(px, origin.y(), pz, size.x, size.y, size.z, (x + .5F) * dx, (z + .5F) * dz);
            }
        }
    }
}
