package net.pistonmaster.cubeconverter.animation;

import java.util.List;

public record BoneTrack(Channel position, Channel rotation, Channel scale, boolean entityRelative) {
    public record Step(char axis, Expression angle) {}
    public sealed interface Value permits Components, Rotations {}
    public record Components(Expression x, Expression y, Expression z) implements Value {}
    public record Rotations(List<Step> steps) implements Value {
        public Rotations { steps = List.copyOf(steps); }
    }
    public record Frame(float time, Value pre, Value post, boolean spline) {}
    public record Channel(List<Frame> frames) {
        public Channel {
            frames = List.copyOf(frames);
            if (frames.isEmpty()) throw new IllegalArgumentException("Empty channel");
            float previous = -1;
            for (var frame : frames) {
                if (!Float.isFinite(frame.time) || frame.time < 0 || frame.time <= previous)
                    throw new IllegalArgumentException("Invalid or duplicate key time");
                previous = frame.time;
            }
        }

        public float end() { return frames.get(frames.size() - 1).time; }
    }
}
