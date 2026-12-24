package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionCodec;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.List;

/** Only read active billboard fields. A declared flipbook always shadows ordinary UVs. */
public record ParticleBillboard(List<Expression> size, String facing, Direction direction, List<Expression> uv,
                                List<Expression> uvSize, int width, int height, Flipbook flipbook, List<String> diagnostics) {
    // Billboard numeric literals can overflow a float. Animation constants require finite values.
    public record Operand(float number, String script, Integer version) {
        public Operand(float number, String script) { this(number, script, null); }
    }
    public record Direction(boolean custom, List<Operand> vector, float thresholdSquared, boolean readUv,
                            List<String> diagnostics) {}
    public record Flipbook(List<Operand> base, List<Float> size, List<Float> step, Operand maxFrame,
                           float framesPerSecond, boolean stretch, boolean loop) {}

    private static final Operand ZERO = new Operand(0, null);
    private static final List<Operand> ZERO_VECTOR = List.of(ZERO, ZERO, ZERO);
    private static final float DEFAULT_THRESHOLD = .01F;

    public static final JsonDecoder<Direction> DIRECTION = in -> {
        if (in.value() == null) return defaults(true, List.of());
        if (in.value().isJsonNull()) return new Direction(false, ZERO_VECTOR, 0, true, List.of());
        if (!(in.value() instanceof JsonObject))
            return defaults(false, List.of("Invalid particle direction section. Retained defaults and skipped UV settings."));
        String mode = in.raw("mode") instanceof JsonPrimitive p && p.isString() ? p.getAsString() : "derive_from_velocity";
        if (mode.equals("derive_from_velocity")) {
            var issues = new ArrayList<String>();
            float speed = number(in.field("min_speed_threshold"), 0, issues, "Particle speed threshold must be a number. Used zero.");
            return new Direction(false, ZERO_VECTOR, speed * speed, true, List.copyOf(issues));
        }
        if (!mode.equals("custom"))
            return defaults(true, List.of("Unknown particle direction mode. Retained the default direction."));
        if (!in.has("custom_direction"))
            return defaults(false, List.of("Custom particle direction is missing. Retained defaults and skipped UV settings."));
        var vector = in.field("custom_direction");
        if (!(vector.value() instanceof JsonArray values) || values.size() != 3)
            return new Direction(true, ZERO_VECTOR, DEFAULT_THRESHOLD, true,
                    List.of("Custom particle direction must have three components. Used the zero vector."));
        var issues = new ArrayList<String>();
        var axes = new ArrayList<Operand>();
        for (int i = 0; i < 3; i++) axes.add(operand(vector.index(i), 0, issues,
                "Custom particle direction component " + i + " must be a number or Molang expression. Used zero."));
        return new Direction(true, List.copyOf(axes), DEFAULT_THRESHOLD, true, List.copyOf(issues));
    };

    private static Direction defaults(boolean readUv, List<String> issues) {
        return new Direction(false, ZERO_VECTOR, DEFAULT_THRESHOLD, readUv, issues);
    }

    public static final JsonDecoder<ParticleBillboard> DECODER = JsonDecoder.object(in -> {
        var direction = DIRECTION.decode(in.field("direction"));
        var issues = new ArrayList<String>();
        var uv = direction.readUv ? in.objectOrEmpty("uv") : in.withValue(new JsonObject());
        int width = dimension(uv.field("texture_width"), issues);
        int height = dimension(uv.field("texture_height"), issues);
        boolean declared = uv.has("flipbook");
        var animation = uv.field("flipbook");
        Flipbook flipbook = null;
        if (declared && (animation.value().isJsonObject() || animation.value().isJsonNull()))
            flipbook = flipbook(animation.value().isJsonNull() ? animation.withValue(new JsonObject()) : animation, issues);
        return new ParticleBillboard(in.get("size", ExpressionCodec.VEC2, null), in.text("facing_camera_mode"), direction,
                declared ? null : uv.get("uv", ExpressionCodec.VEC2, null),
                declared ? null : uv.get("uv_size", ExpressionCodec.VEC2, null), width, height, flipbook, List.copyOf(issues));
    });

    private static Flipbook flipbook(JsonInput in, List<String> issues) {
        var base = in.field("base_UV");
        List<Operand> origin;
        if (base.value() instanceof JsonArray array && array.size() == 2) {
            String message = "Particle flipbook base component must be a number or Molang expression. Used zero.";
            origin = List.of(operand(base.index(0), 0, issues, message), operand(base.index(1), 0, issues, message));
        } else {
            issues.add(missing(base) ? "Particle flipbook base UV is missing. Used zero."
                    : "Particle flipbook base UV must have two components. Used zero.");
            origin = List.of(ZERO, ZERO);
        }
        return new Flipbook(origin, pair(in.field("size_UV"), 1, issues), pair(in.field("step_UV"), 0, issues),
                operand(in.field("max_frame"), 1, issues, "Particle flipbook frame count is missing. Used one."),
                number(in.field("frames_per_second"), 0, issues, INVALID_NUMBER),
                flag(in.field("stretch_to_lifetime"), issues), flag(in.field("loop"), issues));
    }

    private static boolean missing(JsonInput in) { return in.value() == null || in.value().isJsonNull(); }

    private static int dimension(JsonInput in, List<String> issues) {
        if (missing(in)) return 1;
        if (in.value() instanceof JsonPrimitive value) {
            if (value.isBoolean()) return 1;
            if (value.isNumber() && value.getAsString().matches("-?[0-9]+")) return Math.max(1, value.getAsBigInteger().intValue());
        }
        issues.add("Particle texture dimension must be an integer. Used one.");
        return 1;
    }

    private static Operand operand(JsonInput in, float fallback, List<String> issues, String message) {
        if (!missing(in) && (in.value().isJsonObject() || in.value() instanceof JsonPrimitive p && p.isString())) {
            try {
                var script = (Expression.Script) ExpressionCodec.SCALAR.decode(in);
                return new Operand(0, script.source(), script.version());
            } catch (CodecException invalid) {
                issues.add(message);
                return new Operand(fallback, null);
            }
        }
        if (missing(in)) issues.add(message);
        return new Operand(number(in, fallback, issues, message), null);
    }

    private static final String INVALID_NUMBER = "Particle flipbook numeric field has an invalid type. Retained its default.";

    private static List<Float> pair(JsonInput in, float fallback, List<String> issues) {
        if (in.value() instanceof JsonArray array && array.size() == 2)
            return List.of(number(in.index(0), fallback, issues, INVALID_NUMBER), number(in.index(1), fallback, issues, INVALID_NUMBER));
        if (!missing(in)) issues.add("Particle flipbook size and step must have two numeric components. Retained their defaults.");
        return List.of(fallback, fallback);
    }

    private static float number(JsonInput in, float fallback, List<String> issues, String message) {
        if (missing(in)) return fallback;
        if (in.value() instanceof JsonPrimitive p) {
            if (p.isNumber()) return p.getAsFloat();
            if (p.isBoolean()) return p.getAsBoolean() ? 1 : 0;
        }
        issues.add(message);
        return fallback;
    }

    private static boolean flag(JsonInput in, List<String> issues) {
        if (missing(in)) return false;
        if (in.value() instanceof JsonPrimitive p && p.isBoolean()) return p.getAsBoolean();
        issues.add("Particle flipbook flag must be a Boolean. Used false.");
        return false;
    }
}
