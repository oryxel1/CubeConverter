package net.pistonmaster.cubeconverter.converter;

import java.util.Objects;

/** Select the Java model format separately from the fallback for limited rotations. */
public record ItemExportOptions(JavaModelTarget target, RotationFallback fallback) {
    public static final ItemExportOptions MODERN = new ItemExportOptions(JavaModelTarget.V1_21_11, RotationFallback.CLAMP);

    public ItemExportOptions {
        Objects.requireNonNull(target);
        Objects.requireNonNull(fallback);
    }

    public enum RotationFallback {
        CLAMP, APPROXIMATE
    }

    public enum JavaModelTarget {
        PRE_1_21_6(true, 22.5F),
        V1_21_6(true, 0),
        V1_21_11(false, 0);

        private final boolean singleAxis;
        private final float step;

        JavaModelTarget(boolean singleAxis, float step) {
            this.singleAxis = singleAxis;
            this.step = step;
        }

        boolean singleAxis() {
            return singleAxis;
        }

        float limit(float angle) {
            if (!singleAxis) return angle;
            if (Math.abs(angle) == 180) return 0;
            if (step > 0) angle = Math.round(angle / step) * step;
            return Math.max(-45, Math.min(45, angle));
        }
    }
}
