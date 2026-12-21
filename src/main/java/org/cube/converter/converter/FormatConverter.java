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

import java.util.*;

public class FormatConverter {
    public static List<JavaItemModel> geometryToMultiItemModel(final String texture, final BedrockGeometryModel geometry) {
        final List<JavaItemModel> models = new ArrayList<>();

        for (final Parent old : geometry.getParents()) {
            final Parent parent = old.clone();

            final List<Pair<Position3V, Position3V>> rotations = new ArrayList<>();
            Parent next = parent;
            while (next != null) {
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

            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                cube.inflate();
                final JavaItemModel model = new JavaItemModel(texture, geometry.getTextureSize(), MatrixUtil.toTransform(rotations, cube));
                cube.getRotation().set(0, 0, 0);
                cube.getPosition().set(8 - cube.getSize().getX() / 2, 0, 8 - cube.getSize().getZ() / 2);
                cube.getPivot().setX(-cube.getPivot().getX());

                final Parent newParent = new Parent("parent", Position3V.zero(), Position3V.zero());
                newParent.getCubes().put(1, cube);
                model.getParents().add(newParent);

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

        final List<Parent> parents = new ArrayList<>();
        for (final Parent old : geometry.getParents()) {
            final Parent parent = old.clone();

            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

                cube.inflate();
                cube.getPivot().setX(-cube.getPivot().getX());

                if (type != RotationType.POST_1_21_6 && type != RotationType.PRE_1_21_6 && type != RotationType.POST_1_21_11) {
                    RotationUtil.rotateBy90r180DegreesIfPossible(cube);

                    boolean pre12160 = type == RotationType.HACKY_PRE_1_21_6;
                    if (!cube.isThereOneAngleOnly()) {
                        RotationUtil.priorityBestAngle(cube, pre12160);
                    }
                    RotationUtil.doHackyRotationIfPossible(cube, pre12160);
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

        // Position and size round independently before the client adds them.
        // Leave room for that last addition at the inclusive coordinate limit.
        scale(model, scale < 1 ? Math.nextDown(scale) : scale);
        return model;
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
