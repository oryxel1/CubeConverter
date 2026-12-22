package net.pistonmaster.cubeconverter.animation;

import org.joml.Vector3f;
import org.joml.Vector3fc;

/** Mutable per-bone translation, Euler angles in degrees and multiplicative scale. */
public final class BonePose {
    private final Vector3f position = new Vector3f();
    private final Vector3f rotation = new Vector3f();
    private final Vector3f scale = new Vector3f(1);
    private boolean relative;

    public Vector3fc position() { return position; }
    public Vector3fc rotation() { return rotation; }
    public Vector3fc scale() { return scale; }
    public boolean entityRelative() { return relative; }

    public BonePose set(Vector3fc position, Vector3fc rotation, Vector3fc scale, boolean relative) {
        this.position.set(position);
        this.rotation.set(rotation);
        this.scale.set(scale);
        this.relative = relative;
        return this;
    }

    public BonePose set(BonePose source) {
        return set(source.position, source.rotation, source.scale, source.relative);
    }

    /** The caller selects the bind pose as the base for override tracks. */
    public BonePose compose(Vector3fc offset, Vector3fc angles, Vector3fc factor, boolean entityRelative, float weight) {
        position.fma(weight, offset);
        rotation.fma(weight, angles);
        scale.mul(1 + (factor.x() - 1) * weight, 1 + (factor.y() - 1) * weight, 1 + (factor.z() - 1) * weight);
        relative |= entityRelative;
        return this;
    }

    /** Weight the completed contribution of a nested controller, after its children. */
    public BonePose weight(BonePose before, float weight) {
        before.position.lerp(position, weight, position);
        before.rotation.lerp(rotation, weight, rotation);
        before.scale.lerp(scale, weight, scale);
        return this;
    }

    /** Add two blended state contributions. Subtract the bind angles already present in both states. */
    public BonePose blend(BonePose before, BonePose after, Vector3fc bindAngles, float progress) {
        for (int i = 0; i < 3; i++) {
            float start = before.rotation.get(i);
            float remainder = (after.rotation.get(i) - start + 180) % 360;
            float delta = (remainder < 0 ? remainder + 360 : remainder) - 180;
            rotation.setComponent(i, rotation.get(i) + (start - bindAngles.get(i) + delta * progress));
            float offset = before.position.get(i);
            float factor = before.scale.get(i);
            position.setComponent(i, position.get(i) + (offset + (after.position.get(i) - offset) * progress));
            scale.setComponent(i, scale.get(i) * (factor + (after.scale.get(i) - factor) * progress));
        }
        relative |= before.relative || after.relative;
        return this;
    }
}
