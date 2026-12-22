package org.cube.converter.model.element;

import org.cube.converter.geometry.MeshExtrusion;
import org.cube.converter.model.element.BoneGeometry.TextureMesh;
import org.cube.converter.util.element.Position3V;
import org.joml.Vector3f;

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
        if (!vector(mesh.rotation()).isFinite()) throw new IllegalArgumentException("Non-finite texture mesh transform");
        var result = new ArrayList<Voxel>();
        MeshExtrusion.extrude(vector(mesh.position().subtract(mesh.localPivot())), vector(mesh.scale()),
                mesh.usePixelDepth(), width, height, columns, rows, alpha, limit,
                (x, y, z, w, h, d, u, v) -> result.add(new Voxel(new Position3V(x, y, z), new Position3V(w, h, d), u, v)));
        return result;
    }

    private static Vector3f vector(Position3V value) {
        return new Vector3f(value.getX(), value.getY(), value.getZ());
    }
}
