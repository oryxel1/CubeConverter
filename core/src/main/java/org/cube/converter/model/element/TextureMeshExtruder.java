package org.cube.converter.model.element;

import org.cube.converter.model.element.BoneGeometry.TextureMesh;
import org.cube.converter.util.element.Position3V;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

/** Emits model-space boxes before rotation, with texel centers in atlas pixels. */
public final class TextureMeshExtruder {
    private TextureMeshExtruder() {}

    public record Voxel(Position3V origin, Position3V size, float u, float v) {}

    /** Alpha is unsigned (0..255). The limit applies to visible voxels across this call. */
    public static List<Voxel> extrude(TextureMesh mesh, float width, float height, int columns, int rows,
                                      IntBinaryOperator alpha, int limit) {
        if (columns <= 0 || rows <= 0 || limit < 0 || !(width > 0 && height > 0))
            throw new IllegalArgumentException("Invalid sprite dimensions or limit");
        float dx = width / columns;
        float dz = height / rows;
        float depth = Math.max(dx, dz) * (mesh.usePixelDepth() ? Math.max(columns, rows) / 16F : 1F);
        var size = mesh.scale().multiply(dx, depth, dz);
        var origin = mesh.position().subtract(mesh.localPivot());
        check(size);
        check(origin);
        check(mesh.rotation());
        var result = new ArrayList<Voxel>();
        for (int z = 0; z < rows; z++) {
            for (int x = 0; x < columns; x++) {
                if (alpha.applyAsInt(x, z) < 2) continue;
                if (result.size() >= limit) throw new IllegalArgumentException("Too many texture mesh voxels");
                var position = origin.add(x * size.getX(), 0, z * size.getZ());
                check(position);
                result.add(new Voxel(position, size.clone(), (x + .5F) * dx, (z + .5F) * dz));
            }
        }
        return result;
    }

    private static void check(Position3V vector) {
        if (!Float.isFinite(vector.getX()) || !Float.isFinite(vector.getY()) || !Float.isFinite(vector.getZ()))
            throw new IllegalArgumentException("Non-finite texture mesh transform");
    }
}
