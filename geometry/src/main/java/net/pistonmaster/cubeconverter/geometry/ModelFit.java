package net.pistonmaster.cubeconverter.geometry;

/** Available distances from the model origin, before adding Java's horizontal offset. */
public record ModelFit(float horizontal, float below, float above) {
    public static final ModelFit JAVA_ITEM = new ModelFit(24, 16, 32);
    public static final ModelFit UNBOUNDED = new ModelFit(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);

    public ModelFit {
        if (!(horizontal > 0 && below > 0 && above > 0)
                || !Float.isFinite(horizontal) || !Float.isFinite(below) || !Float.isFinite(above))
            throw new IllegalArgumentException("Expected positive finite fitting limits");
    }

    public float fit(float x, float y, float z) {
        float extent = Math.max(Math.abs(x), Math.abs(z));
        float vertical = y < 0 ? below : above;
        return Math.min(horizontal / Math.max(horizontal, extent), vertical / Math.max(vertical, Math.abs(y)));
    }
}
