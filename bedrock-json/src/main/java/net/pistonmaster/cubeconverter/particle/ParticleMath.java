package net.pistonmaster.cubeconverter.particle;

import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.List;
import java.util.function.ToDoubleFunction;

/** Host-independent particle calculations. Times and rates are in seconds and units per second. */
public final class ParticleMath {
    private ParticleMath() {}

    public record Emission(float count, float remainder) {}

    public static Emission emit(float elapsed, float rate) {
        if (!(rate > 0)) return new Emission(0, elapsed);
        float interval = 1F / rate;
        return new Emission((float) Math.floor(elapsed / interval), elapsed % interval);
    }

    public static float velocity(float velocity, float acceleration, float drag, float seconds) {
        if (Math.abs(drag) <= Math.ulp(1F)) return acceleration * seconds + velocity;
        float exponential = (float) Math.exp(seconds * drag);
        if (exponential >= Float.MAX_VALUE) return 0;
        float terminal = acceleration * (1F / drag);
        return (terminal * exponential + (velocity - terminal)) * (1F / exponential);
    }

    public static void advance(Vector3f position, Vector3f velocity, Vector3fc acceleration, float drag, float seconds) {
        velocity.set(velocity(velocity.x, acceleration.x(), drag, seconds),
                velocity(velocity.y, acceleration.y(), drag, seconds), velocity(velocity.z, acceleration.z(), drag, seconds));
        position.add(velocity.x * seconds, velocity.y * seconds, velocity.z * seconds);
    }

    public static void redirect(Vector3f velocity, Vector3fc direction) {
        float speed = velocity.length();
        velocity.set(direction);
        if (speed >= Math.ulp(1F)) {
            float length = velocity.length();
            if (length < 0.0001F) velocity.zero();
            else velocity.div(length).mul(speed);
        }
    }

    public record Spin(float angle, float speed) {}

    public static Spin spin(float angle, float speed, float acceleration, float drag, float seconds) {
        float next = (acceleration - drag * speed) * seconds + speed;
        return new Spin(angle + next * seconds, next);
    }

    public static float frame(float age, float lifetime, float frames, float fps, boolean stretch, boolean loop) {
        float clock = (stretch ? 1F / (lifetime / frames) : fps) * age;
        float frame = (float) Math.copySign(Math.floor(Math.abs(clock) + .5D), clock);
        if (loop) return frame % frames;
        // A MoLang frame count may be fractional. Clamp only once the clock reaches the count.
        return frame >= frames ? frames - 1 : frame;
    }

    public record Segment<T>(T before, T after, float weight) {}

    /** Select adjacent stops before evaluating their expressions. */
    public static <T> Segment<T> gradient(List<T> stops, ToDoubleFunction<T> time, float at) {
        T before = stops.get(0), after = before;
        for (T stop : stops) {
            after = stop;
            if (time.applyAsDouble(stop) >= at) break;
            before = stop;
        }
        float start = (float) time.applyAsDouble(before), end = (float) time.applyAsDouble(after);
        float weight = end == start ? 0 : Math.max(0, Math.min(1, (at - start) / (end - start)));
        return new Segment<>(before, after, weight);
    }
}
