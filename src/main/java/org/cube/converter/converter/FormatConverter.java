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

            for (Map.Entry<Integer, Cube> entry : parent.getCubes().entrySet()) {
                final Cube cube = entry.getValue();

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
        final Position3V min = new Position3V(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE), max = new Position3V(0, 0, 0);
        boolean hasBounds = false;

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

                calculateMinMax(cube, min, max);
                hasBounds = true;
            }

            parents.add(parent);
        }

        final float scale = hasBounds ? calculateMinSize(min, max) : 1;
        final JavaItemModel model = new JavaItemModel(textureMap, geometry.getTextureSize());
        model.getParents().addAll(parents);

        scale(model, scale);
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

    private static void calculateMinMax(final Cube cube, final Position3V min, final Position3V max) {
        final Position3V from = cube.getPosition().asJavaPosition(cube.getSize());
        final Position3V to = from.add(cube.getSize());
        // A negative size, often paired with a negative inflate for an inside-out layer, puts "from" above "to".
        min.setX(Math.min(min.getX(), Math.min(from.getX(), to.getX())));
        min.setY(Math.min(min.getY(), Math.min(from.getY(), to.getY())));
        min.setZ(Math.min(min.getZ(), Math.min(from.getZ(), to.getZ())));
        max.setX(Math.max(max.getX(), Math.max(from.getX(), to.getX())));
        max.setY(Math.max(max.getY(), Math.max(from.getY(), to.getY())));
        max.setZ(Math.max(max.getZ(), Math.max(from.getZ(), to.getZ())));
    }

    // I can't remember how the fuck this size calculation even works, but it works.
    private static float calculateMinSize(final Position3V min, final Position3V max) {
        final Position3V overlapMin = min.getJavaOverlap(), overlapMax = max.getJavaOverlap();
        final Position3V totalOverlap = overlapMin.add(overlapMax);
        final float maxSize = Math.max(totalOverlap.getY(), totalOverlap.getX() + totalOverlap.getZ());
        float division = 32;
        if ((totalOverlap.getY() == maxSize && min.getY() < 0 || totalOverlap.getY() != maxSize && (min.getX() < 0 || min.getZ() < 0))) {
            division = 16;
        }

        return maxSize == 0 ? 1 : Math.min(1, division / (maxSize + 48));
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
