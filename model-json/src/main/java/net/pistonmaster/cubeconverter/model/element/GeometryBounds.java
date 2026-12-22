package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.util.element.Vec3;

/** Axis-aligned authored cube bounds in model pixels, before rotations and animation. */
public record GeometryBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    public static GeometryBounds box(Vec3 origin, Vec3 size, Vec3 inflate) {
        var low = origin.subtract(inflate);
        var high = origin.add(size).add(inflate);
        return new GeometryBounds(low.getX(), low.getY(), low.getZ(), high.getX(), high.getY(), high.getZ());
    }

    public GeometryBounds union(GeometryBounds other) {
        return new GeometryBounds(Math.min(minX, other.minX), Math.min(minY, other.minY), Math.min(minZ, other.minZ),
                Math.max(maxX, other.maxX), Math.max(maxY, other.maxY), Math.max(maxZ, other.maxZ));
    }

    /** Returns null for an empty selection. Pass a single bone for a per-bone query. */
    public static GeometryBounds cubes(Iterable<Bone> bones) {
        GeometryBounds bounds = null;
        for (var bone : bones) {
            for (var cube : bone.getCubes().values()) {
                float amount = cube.getInflate();
                var next = box(cube.getPosition(), cube.getSize(), new Vec3(amount, amount, amount));
                bounds = bounds == null ? next : bounds.union(next);
            }
        }
        return bounds;
    }
}
