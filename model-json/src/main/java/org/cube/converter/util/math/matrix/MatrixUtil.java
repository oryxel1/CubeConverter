package org.cube.converter.util.math.matrix;

import org.cube.converter.model.element.Cube;
import org.cube.converter.util.Triple;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.math.Pair;
import org.cube.converter.util.minecraft.Transformation;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

// Taken from minecraft src code :tm: and my own code
public class MatrixUtil {
    private static final float DEGREE_TO_RADS = 0.017453292519943295F;

    private MatrixUtil() {
    }

    public static Transformation toTransform(final List<Pair<Position3V, Position3V>> rotations, final Cube cube) {
        return toTransform(rotations, cube, Position3V.zero(), 1);
    }

    public static Transformation toTransform(final List<Pair<Position3V, Position3V>> rotations, final Cube cube, final Position3V offset, final float scale) {
        Matrix4f matrix4f = new Matrix4f();

        final List<Pair<Position3V, Position3V>> rots = new ArrayList<>(rotations);
        rots.add(new Pair<>(cube.getPivot(), cube.getRotation()));
        for (final Pair<Position3V, Position3V> entry : rots) {
            final Position3V pivot = entry.left();
            final Position3V rotation = entry.right();

            matrix4f = matrix4f.translate(pivot.getX(), pivot.getY(), pivot.getZ());
            matrix4f = matrix4f.rotate(toQuaternion(rotation));
            matrix4f = matrix4f.translate(-pivot.getX(), -pivot.getY(), -pivot.getZ());
        }

        return fromMatrix(matrix4f.translate(offset.getX(), offset.getY(), offset.getZ()).scale(scale));
    }

    private static Quaternionf toQuaternion(final Position3V position3V) {
        return new Quaternionf().rotateXYZ(position3V.getX() * DEGREE_TO_RADS, position3V.getY() * DEGREE_TO_RADS, position3V.getZ() * DEGREE_TO_RADS);
    }

    public static Transformation fromMatrix(final Matrix4f matrix) {
        return MatrixDecomposition.fromMatrix(matrix);
    }

    public static Matrix4f scale(Matrix4f matrix, float scalar) {
        return MatrixDecomposition.scale(matrix, scalar);
    }

    public static Quaternionf applyJacobiIterations(Matrix3f AtA, int numJacobiIterations) {
        return MatrixDecomposition.applyJacobiIterations(AtA, numJacobiIterations);
    }

    public static Triple<Quaternionf, Vector3f, Quaternionf> svdDecompose(Matrix3f A) {
        return MatrixDecomposition.svdDecompose(A);
    }

    public static boolean isIdentity(Matrix4f matrix) {
        return MatrixDecomposition.isIdentity(matrix);
    }

    public static boolean isTranslation(Matrix4f matrix) {
        return MatrixDecomposition.isTranslation(matrix);
    }

    public static boolean isOrthonormal(Matrix4f matrix) {
        return MatrixDecomposition.isOrthonormal(matrix);
    }
}
