package org.cube.converter.model.element;

import org.cube.converter.util.element.Position3V;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class BoneTransforms {
    private BoneTransforms() {}

    /** Java export space (reflected X). Missing parents end a chain. */
    public static Matrix4d javaPose(Parent bone, final Map<String, Parent> bones) {
        final Set<Parent> visited = new HashSet<>();
        Matrix4d pose = null;
        while (bone != null) {
            if (!visited.add(bone)) {
                throw new IllegalArgumentException("Cyclic bone hierarchy at " + bone.getName());
            }
            if (!bone.getRotation().isZero()) {
                final Position3V pivot = bone.getPivot();
                final Matrix4d local = rotateJava(new Matrix4d().translate(-pivot.getX(), pivot.getY(), pivot.getZ()), bone.getRotation())
                        .translate(pivot.getX(), -pivot.getY(), -pivot.getZ());
                pose = pose == null ? local : local.mul(pose);
            }
            final String name = bone.getParent();
            bone = name == null || name.isEmpty() ? null : bones.get(name);
        }
        return pose == null ? new Matrix4d() : pose;
    }

    public static Matrix4d rotateJava(final Matrix4d matrix, final Position3V angles) {
        // Java applies X, then Y, then Z. Use Java axis signs before composing.
        return matrix.rotateZYX(Math.toRadians(angles.getZ()), Math.toRadians(-angles.getY()), Math.toRadians(-angles.getX()));
    }

    /** Append local translation, ZYX rotation in radians and scale to the supplied parent. */
    public static Matrix4f compose(Matrix4f parent, float x, float y, float z, float rx, float ry, float rz,
                                   float sx, float sy, float sz, boolean entityRelative) {
        parent.translate(x, y, z);
        if (entityRelative) parent.translation(parent.m30(), parent.m31(), parent.m32());
        return parent.rotateZYX(rz, ry, rx).scale(sx, sy, sz);
    }

    /** Pivot-relative attachment in Y-down renderer coordinates. Returns null for a collapsed scale-free axis. */
    public record Attachment(float x, float y, float z, float rotationX, float rotationY, float rotationZ,
                             boolean ignoreScale) {
        public Matrix4f transform(Matrix4fc bone) {
            var result = new Matrix4f(bone).translate(x, y, z).rotateZYX((float) Math.toRadians(rotationZ),
                    (float) Math.toRadians(rotationY), (float) Math.toRadians(rotationX));
            if (!ignoreScale) return result;
            var scale = result.getScale(new Vector3f());
            if (!scale.isFinite() || scale.x == 0 || scale.y == 0 || scale.z == 0) return null;
            return result.scale(1 / scale.x, 1 / scale.y, 1 / scale.z);
        }
    }

    public static Attachment resolve(Position3V pivot, BoneGeometry.Locator locator, boolean modern) {
        var offset = locator.offset().subtract(pivot);
        var rotation = modern ? locator.rotation() : Position3V.zero();
        return new Attachment(offset.getX(), -offset.getY(), offset.getZ(), rotation.getX(), rotation.getY(),
                rotation.getZ(), locator.ignoreInheritedScale());
    }
}
