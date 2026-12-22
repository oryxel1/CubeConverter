package net.pistonmaster.cubeconverter.animation;

import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class ChannelSampler {
    private ChannelSampler() {}

    @FunctionalInterface
    public interface Evaluator {
        float evaluate(Expression expression, float current, float fraction);
    }

    public static Vector3f sample(BoneTrack.Channel channel, float time, Vector3fc current, Evaluator evaluator) {
        if (!Float.isFinite(time)) throw new IllegalArgumentException("Invalid sample time");
        var keys = channel.frames();
        int low = 0, high = keys.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (keys.get(middle).time() <= time) low = middle + 1;
            else high = middle;
        }
        if (low == 0) return evaluate(keys.get(0).pre(), current, 0, evaluator);
        var left = keys.get(low - 1);
        if (low == keys.size() || time == left.time()) return evaluate(left.post(), current, 0, evaluator);
        var right = keys.get(low);
        float t = (time - left.time()) / (right.time() - left.time());
        var b = evaluate(left.post(), current, t, evaluator);
        var c = evaluate(right.pre(), current, t, evaluator);
        if (!left.spline() && !right.spline()) return b.lerp(c, t);
        var a = evaluate(keys.get(Math.max(0, low - 2)).post(), current, t, evaluator);
        var d = evaluate(keys.get(Math.min(keys.size() - 1, low + 1)).pre(), current, t, evaluator);
        return b.set(spline(a.x, b.x, c.x, d.x, t), spline(a.y, b.y, c.y, d.y, t), spline(a.z, b.z, c.z, d.z, t));
    }

    private static float spline(float a, float b, float c, float d, float t) {
        return .5F * (2*b + (c-a)*t + (2*a-5*b+4*c-d)*t*t + (3*b-a-3*c+d)*t*t*t);
    }

    private static Vector3f evaluate(BoneTrack.Value value, Vector3fc current, float t, Evaluator evaluator) {
        if (value instanceof BoneTrack.Components v) {
            return new Vector3f(evaluator.evaluate(v.x(), current.x(), t), evaluator.evaluate(v.y(), current.y(), t),
                    evaluator.evaluate(v.z(), current.z(), t));
        }
        var matrix = new Matrix3f();
        for (var step : ((BoneTrack.Rotations) value).steps()) {
            float angle = (float) Math.toRadians(evaluator.evaluate(step.angle(), current.get(step.axis() - 'x'), t));
            switch (step.axis()) {
                case 'x' -> matrix.rotateX(angle);
                case 'y' -> matrix.rotateY(angle);
                case 'z' -> matrix.rotateZ(angle);
                default -> throw new IllegalArgumentException("Unknown rotation axis");
            }
        }
        return matrix.getEulerAnglesZYX(new Vector3f()).mul((float) (180 / Math.PI));
    }
}
