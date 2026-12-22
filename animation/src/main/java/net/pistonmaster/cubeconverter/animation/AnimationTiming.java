package net.pistonmaster.cubeconverter.animation;

/** Null duration means infer it from channels and events. Null timeUpdate uses the player clock. */
public record AnimationTiming(Float duration, Loop loop, boolean overridePrevious, Expression weight,
                              Expression timeUpdate, Expression startDelay, Expression loopDelay) {
    public enum Loop { ONCE, REPEAT, HOLD }
}
