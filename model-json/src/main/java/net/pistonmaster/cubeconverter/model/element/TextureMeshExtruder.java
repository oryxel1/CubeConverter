package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.geometry.MeshExtrusion;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry.TextureMesh;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

/** Emits model-space boxes before rotation, with texel centers in atlas pixels. */
public final class TextureMeshExtruder {
    private TextureMeshExtruder() {}

    public record Voxel(Vec3 origin, Vec3 size, float u, float v) {}

    /** Alpha is unsigned (0..255). The limit applies to visible voxels across this call. */
    public static List<Voxel> extrude(TextureMesh mesh, float width, float height, int columns, int rows,
                                      IntBinaryOperator alpha, int limit) {
        if (!vector(mesh.rotation()).isFinite()) throw new IllegalArgumentException("Non-finite texture mesh transform");
        var result = new ArrayList<Voxel>();
        MeshExtrusion.extrude(vector(mesh.position().subtract(mesh.localPivot())), vector(mesh.scale()),
                mesh.usePixelDepth(), width, height, columns, rows, alpha, limit,
                (x, y, z, w, h, d, u, v) -> result.add(new Voxel(new Vec3(x, y, z), new Vec3(w, h, d), u, v)));
        return result;
    }

    private static Vector3f vector(Vec3 value) {
        return new Vector3f(value.getX(), value.getY(), value.getZ());
    }
}
