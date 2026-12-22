package net.pistonmaster.cubeconverter.util.math;

public final class MathUtil {
    private MathUtil() {}

    public static float clamp(float num, float min, float max) {
        return num < min ? min : Math.min(num, max);
    }

    public static boolean closeEnoughAbs(float angle, float target) {
        return Math.abs(Math.abs(angle) - Math.abs(target)) < 5;
    }
}
