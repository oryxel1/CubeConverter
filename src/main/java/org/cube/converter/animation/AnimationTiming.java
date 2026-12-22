package org.cube.converter.animation;

import com.google.gson.JsonObject;

/** Null duration means infer it from channels and events. Null timeUpdate uses the player clock. */
public record AnimationTiming(Float duration, Loop loop, boolean overridePrevious, Expression weight,
                              Expression timeUpdate, Expression startDelay, Expression loopDelay) {
    public enum Loop { ONCE, REPEAT, HOLD }

    public static AnimationTiming read(JsonObject source) {
        Float duration = source.has("animation_length") ? source.get("animation_length").getAsFloat() : null;
        if (duration != null && (!Float.isFinite(duration) || duration < 0))
            throw new IllegalArgumentException("Invalid animation length");
        String loop = source.has("loop") ? source.get("loop").getAsString() : "false";
        return new AnimationTiming(duration, switch (loop) {
            case "true" -> Loop.REPEAT;
            case "false" -> Loop.ONCE;
            case "hold_on_last_frame" -> Loop.HOLD;
            default -> throw new IllegalArgumentException("Invalid animation loop mode");
        }, source.has("override_previous_animation") && source.get("override_previous_animation").getAsBoolean(),
                ExpressionReader.read(source.get("blend_weight"), 1),
                source.has("anim_time_update") ? ExpressionReader.read(source.get("anim_time_update"), 0) : null,
                ExpressionReader.read(source.get("start_delay"), 0), ExpressionReader.read(source.get("loop_delay"), 0));
    }
}
