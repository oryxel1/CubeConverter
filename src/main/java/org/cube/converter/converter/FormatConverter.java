package org.cube.converter.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.legacy.RotationUtil;
import org.cube.converter.util.math.Pair;
import org.cube.converter.util.math.matrix.MatrixUtil;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.*;

public class FormatConverter {
    public static List<JavaItemModel> geometryToMultiItemModel(final String texture, final BedrockGeometryModel geometry) {
        final List<JavaItemModel> models = new ArrayList<>();

        for (final Parent old : geometry.getParents()) {
            final Parent parent = javaCopy(old, geometry);

            final List<Pair<Position3V, Position3V>> rotations = new ArrayList<>();
            final Set<Parent> visited = new HashSet<>();
            Parent next = old;
            while (next != null) {
                if (!visited.add(next)) {
                    throw new IllegalArgumentException("Cyclic bone hierarchy at " + next.getName());
                }
                rotations.add(new Pair<>(next.getPivot(), next.getRotation()));

                final String name = next.getParent();
                next = null;
                if (name != null && !name.isEmpty()) {
                    for (final Parent other : geometry.getParents()) {
                        if (other.getName().equals(name)) {
                            next = other;
                            break;
                        }
                    }
                } else {
                    break;
                }
            }

            Collections.reverse(rotations);

            PolygonExporter.append(parent, geometry.getTextureSize(), true);
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                if (cube.getUvMap().getUvMap().values().stream().noneMatch(Objects::nonNull)) {
                    continue;
                }
                cube.inflate();
                // Keep model-space positions when possible. For distant cubes,
                // move the center into the transform before applying rotations.
                final Position3V position = cube.getPosition();
                final Position3V size = cube.getSize();
                final Position3V from = position.asJavaPosition(size);
                final Position3V offset;
                float scale = 1;
                if (from.getJavaOverlap().isZero() && from.add(size).getJavaOverlap().isZero()) {
                    offset = Position3V.zero();
                } else {
                    final Position3V half = size.multiply(0.5F, 0.5F, 0.5F);
                    offset = position.add(half);
                    // Centered elements have 24 horizontal units and 16 below Y=0.
                    scale = Math.max(1, Math.max(Math.abs(half.getY()) / 16,
                            Math.max(Math.abs(half.getX()), Math.abs(half.getZ())) / 24));
                    if (scale > 1) {
                        scale = Math.nextUp(scale);
                        size.scale(1 / scale);
                    }
                    position.set(-size.getX() / 2, -size.getY() / 2, -size.getZ() / 2);
                }
                final JavaItemModel model = new JavaItemModel(texture, geometry.getTextureSize(), MatrixUtil.toTransform(rotations, cube, offset, scale));
                cube.getRotation().set(0, 0, 0);
                cube.getPivot().setX(-cube.getPivot().getX());

                final Parent newParent = new Parent(parent.getName(), Position3V.zero(), Position3V.zero());
                cube.setParent(newParent.getName());
                newParent.getCubes().put(1, cube);
                model.getParents().add(newParent);

                copyDisplay(geometry, model);
                models.add(model);
            }
        }

        return models;
    }

    public static JavaItemModel geometryToItemModel(String texture, final BedrockGeometryModel geometry, final RotationType type) {
        final Map<Direction, String> map = new HashMap<>();

        for (Direction direction : Direction.values()) {
            map.put(direction, texture);
        }

        return geometryToItemModel(map, geometry, type);
    }

    public static JavaItemModel geometryToItemModel(final Map<Direction, String> textureMap, final BedrockGeometryModel geometry, final RotationType type) {
        float scale = 1;

        final Map<String, Parent> bones = new HashMap<>();
        for (final Parent bone : geometry.getParents()) {
            bones.putIfAbsent(bone.getName(), bone);
        }

        final List<Parent> parents = new ArrayList<>();
        for (final Parent old : geometry.getParents()) {
            final Parent parent = javaCopy(old, geometry);
            final Matrix4d pose = bonePose(old, bones);

            PolygonExporter.append(parent, geometry.getTextureSize(), false);
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                cube.inflate();
                if (pose != null) {
                    applyBonePose(cube, pose);
                }
                cube.getPivot().setX(-cube.getPivot().getX());

                if (type != RotationType.POST_1_21_6 && type != RotationType.PRE_1_21_6 && type != RotationType.POST_1_21_11) {
                    RotationUtil.doHackyRotationIfPossible(cube, type == RotationType.HACKY_PRE_1_21_6);
                }

                if (type != RotationType.POST_1_21_11) {
                    convertTo1Axis(cube);
                    cube.clampToJavaLimitedAngle(type == RotationType.PRE_1_21_6 || type == RotationType.HACKY_PRE_1_21_6);
                } else {
                    cube.getRotation().setX(-cube.getRotation().getX());
                    cube.getRotation().setY(-cube.getRotation().getY());
                }

                if (cube.getUvMap().getUvMap().values().stream().anyMatch(Objects::nonNull)) {
                    final Position3V from = cube.getPosition();
                    scale = Math.min(scale, Math.min(fit(from), fit(from.add(cube.getSize()))));
                }
            }

            parents.add(parent);
        }

        final JavaItemModel model = new JavaItemModel(textureMap, geometry.getTextureSize());
        model.getParents().addAll(parents);
        copyDisplay(geometry, model);

        // Position and size round independently before the client adds them.
        // Leave room for that last addition at the inclusive coordinate limit.
        scale(model, scale < 1 ? Math.nextDown(scale) : scale);
        return model;
    }

    private static void copyDisplay(final BedrockGeometryModel source, final JavaItemModel target) {
        source.getItemDisplayTransforms().forEach((context, transform) -> {
            switch (context) {
                case "firstperson_righthand", "firstperson_lefthand", "thirdperson_righthand", "thirdperson_lefthand",
                     "head", "gui", "ground", "fixed" -> target.getDisplay().add(context, transform.toJava());
            }
        });
    }

    private static Parent javaCopy(final Parent source, final BedrockGeometryModel geometry) {
        final Parent copy = source.clone();
        if (source.getGeometry().neverRender()) copy.getCubes().clear();
        for (final Cube cube : copy.getCubes().values()) {
            cube.getUvMap().resizeBox(cube.getSize());
            if (cube.isMirror()) cube.getUvMap().mirrorForJava();
        }
        if (!source.getGeometry().neverRender()) TextureMeshExporter.append(copy, geometry);
        return copy;
    }

    private static Matrix4d bonePose(Parent bone, final Map<String, Parent> bones) {
        final Set<Parent> visited = new HashSet<>();
        Matrix4d pose = null;
        while (bone != null) {
            if (!visited.add(bone)) {
                throw new IllegalArgumentException("Cyclic bone hierarchy at " + bone.getName());
            }
            if (!bone.getRotation().isZero()) {
                final Position3V pivot = bone.getPivot();
                final Matrix4d local = rotate(new Matrix4d().translate(-pivot.getX(), pivot.getY(), pivot.getZ()), bone.getRotation())
                        .translate(pivot.getX(), -pivot.getY(), -pivot.getZ());
                pose = pose == null ? local : local.mul(pose);
            }
            final String name = bone.getParent();
            bone = name == null || name.isEmpty() ? null : bones.get(name);
        }
        return pose;
    }

    private static Matrix4d rotate(final Matrix4d matrix, final Position3V angles) {
        // Java applies X, then Y, then Z. Use Java axis signs before composing.
        return matrix.rotateZYX(Math.toRadians(angles.getZ()), Math.toRadians(-angles.getY()), Math.toRadians(-angles.getX()));
    }

    private static void applyBonePose(final Cube cube, final Matrix4d pose) {
        // Move the pivot and unrotated box together. The element rotation then
        // applies the local cube rotation followed by all ancestor rotations.
        final Position3V pivot = cube.getPivot();
        final Vector3d moved = pose.transformPosition(-pivot.getX(), pivot.getY(), pivot.getZ(), new Vector3d());
        final Position3V target = new Position3V((float) -moved.x, (float) moved.y, (float) moved.z);
        cube.getPosition().set(cube.getPosition().add(target.subtract(pivot)));
        pivot.set(target);

        final Matrix4d rotation = rotate(new Matrix4d(pose), cube.getRotation());
        final double cosY = Math.hypot(rotation.m00(), rotation.m01());
        final double y = Math.atan2(-rotation.m02(), cosY);
        // At +/-90 degrees only the combined X/Z rotation is observable.
        final double x = cosY < 1E-10 ? 0 : Math.atan2(rotation.m12(), rotation.m22());
        final double z = cosY < 1E-10 ? Math.atan2(-rotation.m10(), rotation.m11()) : Math.atan2(rotation.m01(), rotation.m00());
        cube.getRotation().set((float) -Math.toDegrees(x), (float) -Math.toDegrees(y), (float) Math.toDegrees(z));
    }

    private static void scale(final JavaItemModel model, final float scale) {
        model.setScale(1 / scale);

        for (final Parent parent : model.getParents()) {
            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                scale(entry.getValue(), scale);
            }
        }
    }

    private static void scale(final Cube cube, final float scale) {
        cube.getPosition().scale(scale);
        cube.getSize().scale(scale);
        cube.getPivot().scale(scale);
    }

    private static float fit(final Position3V point) {
        // Java adds (8, 0, 8) after scaling. Both horizontal axes have 24 units
        // in either direction, while Y has 16 below the origin and 32 above it.
        final float horizontal = Math.max(Math.abs(point.getX()), Math.abs(point.getZ()));
        final float vertical = point.getY() < 0 ? -point.getY() * 2 : point.getY();
        return Math.min(24 / Math.max(24, horizontal), 32 / Math.max(32, vertical));
    }

    // Find the largest angle and use that one.
    public static void convertTo1Axis(final Cube cube) {
        float largestAxis = 0, axis = -1;
        final List<Float> axes = List.of(cube.getRotation().getX(), cube.getRotation().getY(), cube.getRotation().getZ());
        int index = 0;
        for (float angle : axes) {
            if (Math.abs(angle) > largestAxis) {
                largestAxis = Math.abs(angle);
                axis = index;
            }

            index++;
        }

        if (axis != -1) {
            final Position3V rotation = cube.getRotation();
            rotation.setX(axis != 0 ? 0 : -rotation.getX());
            rotation.setY(axis != 1 ? 0 : -rotation.getY());
            rotation.setZ(axis != 2 ? 0 : rotation.getZ());
        }
    }
}
