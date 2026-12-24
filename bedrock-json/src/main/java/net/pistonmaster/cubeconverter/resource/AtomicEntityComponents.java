package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.List;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Optional components from the beta atomic client entity schema. No simulation or movement policy. */
public record AtomicEntityComponents(Dimensions dimensions, Avoidance avoidance, Clipping clipping) {
    public record Dimensions(float width, float height) {}
    public record Offset(float x, float y, float z) {}
    public record Avoidance(List<Offset> backupAnchors, boolean requireHidden, int switchCooldown) {}
    public record Boundary(float margin, float lookaheadMax, float lookaheadPerSpeed) {}
    public record Clipping(Boundary hide, Boundary reveal, float hideDelay, float hideTransition,
                           float minHidden, float minVisible) {}

    private static final JsonDecoder<Float> POSITIVE_OR_ZERO = FLOAT.nonNegative();
    private static final JsonDecoder<Dimensions> DIMENSIONS = in -> new Dimensions(
            in.get("width", POSITIVE_OR_ZERO), in.get("height", POSITIVE_OR_ZERO));
    private static final JsonDecoder<Offset> OFFSET = FLOAT.listOfSize(3)
            .map(values -> new Offset(values.get(0), values.get(1), values.get(2)))
            .when(JsonArray.class::isInstance, in -> new Offset(in.get("x", FLOAT, 0F),
                    in.get("y", FLOAT, 0F), in.get("z", FLOAT, 0F)));
    private static final JsonDecoder<Avoidance> AVOIDANCE = in -> new Avoidance(
            in.get("backup_anchor_offsets", OFFSET.list()), in.get("require_hidden_before_fallback", BOOLEAN, false),
            in.get("anchor_switch_cooldown", INT.range(0, 65535), 200));
    private static final JsonDecoder<Boundary> BOUNDARY = in -> new Boundary(in.get("margin", POSITIVE_OR_ZERO, .5F),
            in.get("lookahead_max", POSITIVE_OR_ZERO, 1F), in.get("lookahead_per_speed", POSITIVE_OR_ZERO, .1F));
    private static final JsonDecoder<Clipping> CLIPPING = in -> new Clipping(
            BOUNDARY.decode(in.objectOrEmpty("hide_boundary")), BOUNDARY.decode(in.objectOrEmpty("reveal_boundary")),
            in.get("hide_delay_seconds", POSITIVE_OR_ZERO, 0F), in.get("hide_transition_seconds", POSITIVE_OR_ZERO, .25F),
            in.get("min_hidden_seconds", POSITIVE_OR_ZERO, 2F), in.get("min_visible_seconds", POSITIVE_OR_ZERO, 0F));

    public static final JsonDecoder<AtomicEntityComponents> DECODER = in -> new AtomicEntityComponents(
            in.get("minecraft:aabb_dimensions", DIMENSIONS, null),
            in.get("minecraft:companion_block_avoidance", AVOIDANCE, null),
            in.get("minecraft:companion_block_clipping", CLIPPING, null));
}
