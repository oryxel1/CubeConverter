package org.cube.converter.util.legacy;

import org.cube.converter.util.element.UVMap;
import org.cube.converter.model.element.Cube;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position3V;

import java.util.Map;

// Credit goes to BlockBench. https://github.com/JannisX11/blockbench
public class RotationUtil {
    public static void rotateBy90r180DegreesIfPossible(final Cube cube) {
        // Bake quarter turns in Java X/Y/Z order. A later turn also moves
        // the axis of any earlier residual rotation (R A = (R A R^-1) R).
        final Position3V rotation = cube.getRotation();
        final float[] angles = {-rotation.getX(), -rotation.getY(), rotation.getZ()};
        final float[] residual = new float[3];
        for (int axis = 0; axis < 3; axis++) {
            final float angle = angles[axis] % 360;
            final int turns = (int) Math.rint(angle / 90);
            for (int step = 0; step < Math.abs(turns); step++) {
                roll(cube, turns > 0 ? 90 : -90, axis);
                final int a = (axis + 1) % 3;
                final int b = (axis + 2) % 3;
                final float previous = residual[a];
                residual[a] = turns > 0 ? -residual[b] : residual[b];
                residual[b] = turns > 0 ? previous : -previous;
            }
            residual[axis] = angle - turns * 90;
        }
        // FormatConverter applies the Java signs once after axis selection.
        rotation.set(-residual[0], -residual[1], residual[2]);
    }

    public static void priorityBestAngle(final Cube cube, boolean pre1_21_60) {
        final Position3V rotation = cube.getRotation();
        final float[] angles = rotation.toArray();
        int best = 0;
        for (int axis = 1; axis < 3; axis++) {
            if (Math.abs(angles[axis]) > Math.abs(angles[best])) best = axis;
        }
        rotation.set(best == 0 ? angles[0] : 0, best == 1 ? angles[1] : 0, best == 2 ? angles[2] : 0);
    }

    public static void doHackyRotationIfPossible(final Cube cube, boolean pre1_21_60) {
        rotateBy90r180DegreesIfPossible(cube);
        priorityBestAngle(cube, pre1_21_60);
    }

    public static void roll(final Cube element, float angle, int axis) {
        if (Math.abs(angle) != 90) {
            return;
        }

        roll(element, axis, angle == (axis == 1 ? -90 : 90) ? 1 : 3, element.getPivot().toArray());
    }

    private static void roll(final Cube element, int axis, int steps, float[] origin) {
        origin = ArrayUtil.clone(origin);
        origin = ArrayUtil.javaOffsetArray(origin);

        float[] from = element.getPosition().asJavaPosition(element.getSize()).toArray();
        float[] to = ArrayUtil.add(from, element.getSize().toArray());

        while (steps > 0) {
            steps--;
            //Swap coordinate thingy
            float[] cloneTo = ArrayUtil.clone(to);
            switch(axis) {
                case 0, 1 -> {
                    to[2] = from[2];
                    from[2] = cloneTo[2];
                }
                case 2 -> {
                    to[1] = from[1];
                    from[1] = cloneTo[1];
                }
            }

            rotateCoord(from, axis, origin);
            rotateCoord(to, axis, origin);

            float[] size = ArrayUtil.size(to, from);
            element.getSize().set(new Position3V(size));
            element.getPosition().set(new Position3V(from).asBedrockPosition(element.getSize()));

            final UVMap uv = element.getUvMap();
            switch (axis) {
                case 0 -> {
                    uv.rotate(Direction.WEST, 1);
                    uv.rotate(Direction.EAST, 3);
                    uv.rotate(Direction.NORTH, 2);
                    uv.rotate(Direction.DOWN, 2);
                    cycle(uv, Direction.NORTH, Direction.UP, Direction.SOUTH, Direction.DOWN);
                }

                case 1 -> {
                    uv.rotate(Direction.UP, 1);
                    uv.rotate(Direction.DOWN, 3);
                    cycle(uv, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
                }

                case 2 -> {
                    uv.rotate(Direction.NORTH, 1);
                    uv.rotate(Direction.SOUTH, 3);
                    uv.rotate(Direction.UP, 3);
                    uv.rotate(Direction.EAST, 3);
                    uv.rotate(Direction.WEST, 3);
                    uv.rotate(Direction.DOWN, 3);
                    cycle(uv, Direction.DOWN, Direction.EAST, Direction.UP, Direction.WEST);
                }
            }
        }
    }

    private static void cycle(final UVMap uv, final Direction a, final Direction b, final Direction c, final Direction d) {
        cycle(uv.getMaterialInstances(), a, b, c, d);
        cycle(uv.getUvMap(), a, b, c, d);
        cycle(uv.getUvRotation(), a, b, c, d);
    }

    private static <T> void cycle(final Map<Direction, T> faces, final Direction a, final Direction b,
                                  final Direction c, final Direction d) {
        final T last = faces.remove(d);
        if (faces.containsKey(c)) faces.put(d, faces.remove(c));
        if (faces.containsKey(b)) faces.put(c, faces.remove(b));
        if (faces.containsKey(a)) faces.put(b, faces.remove(a));
        if (last != null) faces.put(a, last);
    }

    private static void rotateCoord(float[] array, int axis, float[] origin) {
        Float a = null;
        int b = -1;

        for (int i = 0; i < array.length; i++) {
            float s = array[i];
            if (i != axis) {
                if (a == null) {
                    a = s - origin[i];
                    b = i;
                } else {
                    array[b] = s - origin[i];
                    array[b] = origin[b] - array[b];
                    array[i] = origin[i] + a;
                }
            }
        }

    }
}