package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.geometry.PoseTransforms;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class BoneTransforms {
    private BoneTransforms() {}

    /** Java export space (reflected X). Missing parents end a chain. */
    public static Matrix4d javaPose(Bone bone, final Map<String, Bone> bones) {
        final Set<Bone> visited = new HashSet<>();
        Matrix4d pose = null;
        while (bone != null) {
            if (!visited.add(bone)) {
                throw new IllegalArgumentException("Cyclic bone hierarchy at " + bone.getName());
            }
            if (!bone.getRotation().isZero()) {
                final Vec3 pivot = bone.getPivot();
                final Matrix4d local = rotateJava(new Matrix4d().translate(-pivot.getX(), pivot.getY(), pivot.getZ()), bone.getRotation())
                        .translate(pivot.getX(), -pivot.getY(), -pivot.getZ());
                pose = pose == null ? local : local.mul(pose);
            }
            final String name = bone.getParent();
            bone = name == null || name.isEmpty() ? null : bones.get(name);
        }
        return pose == null ? new Matrix4d() : pose;
    }

    public static Matrix4d rotateJava(final Matrix4d matrix, final Vec3 angles) {
        // Java applies X, then Y, then Z. Use Java axis signs before composing.
        return matrix.rotateZYX(Math.toRadians(angles.getZ()), Math.toRadians(-angles.getY()), Math.toRadians(-angles.getX()));
    }

    /** Append local translation, ZYX rotation in radians and scale to the supplied parent. */
    public static Matrix4f compose(Matrix4f parent, float x, float y, float z, float rx, float ry, float rz,
                                   float sx, float sy, float sz, boolean entityRelative) {
        return PoseTransforms.compose(parent, x, y, z, rx, ry, rz, sx, sy, sz, entityRelative);
    }

    /** Pivot-relative attachment in Y-down renderer coordinates. Returns null for a collapsed scale-free axis. */
    public record Attachment(float x, float y, float z, float rotationX, float rotationY, float rotationZ,
                             boolean ignoreScale) {
        public Matrix4f transform(Matrix4fc bone) {
            return new PoseTransforms.Attachment(x, y, z, rotationX, rotationY, rotationZ, ignoreScale).transform(bone);
        }
    }

    public static Attachment resolve(Vec3 pivot, BoneGeometry.Locator locator, boolean modern) {
        var offset = locator.offset().subtract(pivot);
        var rotation = modern ? locator.rotation() : Vec3.zero();
        return new Attachment(offset.getX(), -offset.getY(), offset.getZ(), rotation.getX(), rotation.getY(),
                rotation.getZ(), locator.ignoreInheritedScale());
    }
}
