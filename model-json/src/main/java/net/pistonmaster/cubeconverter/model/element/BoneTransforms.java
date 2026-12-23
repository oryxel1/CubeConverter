package net.pistonmaster.cubeconverter.model.element;

import net.pistonmaster.cubeconverter.geometry.PoseTransforms;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.LinkedHashMap;
import java.util.Map;

public final class BoneTransforms {
    private BoneTransforms() {}

    public record NamedAttachment(String bone, Attachment attachment) {}

    /** Resolve each locator in its owning bone's local space. Ambiguous names cannot be bound. */
    public static Map<String, NamedAttachment> locators(Iterable<Bone> bones, boolean modern) {
        var result = new LinkedHashMap<String, NamedAttachment>();
        for (var bone : bones) {
            bone.getGeometry().locators().forEach((name, locator) -> {
                var value = new NamedAttachment(bone.getName(), resolve(bone.getPivot(), locator, modern));
                if (result.putIfAbsent(name, value) != null)
                    throw new IllegalArgumentException("Duplicate model locator: " + name);
            });
        }
        return Map.copyOf(result);
    }

    /** Java export space (reflected X). Missing parents end a chain. */
    public static Matrix4d javaPose(Bone start, final Map<String, Bone> bones) {
        Matrix4d pose = null;
        for (var bone : new BoneHierarchy(bones).ancestorsInclusive(start)) {
            if (!bone.getRotation().isZero()) {
                final Vec3 pivot = bone.getPivot();
                final Matrix4d local = rotateJava(new Matrix4d().translate(-pivot.getX(), pivot.getY(), pivot.getZ()), bone.getRotation())
                        .translate(pivot.getX(), -pivot.getY(), -pivot.getZ());
                pose = pose == null ? local : local.mul(pose);
            }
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
