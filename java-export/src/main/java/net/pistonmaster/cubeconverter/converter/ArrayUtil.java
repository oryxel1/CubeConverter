package net.pistonmaster.cubeconverter.converter;

final class ArrayUtil {
    private ArrayUtil() {}

    static float[] size(float[] to, float[] from) {
        float x = to[0] - from[0], y = to[1] - from[1], z = to[2] - from[2];
        return new float[] { x, y, z };
    }

    static float[] javaOffsetArray(float[] array) {
        return new float[] { array[0] + 8, array[1], array[2] + 8 };
    }

    static float[] add(float[] array, float[] array1) {
        return new float[] { array[0] + array1[0], array[1] + array1[1], array[2] + array1[2] };
    }
}
