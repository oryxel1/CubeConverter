package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.codec.JsonCodec;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.INT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

public final class ExpressionReader {
    private ExpressionReader() {}

    private static final JsonCodec<Expression.Script> VERSIONED = JsonCodec.object(
            STRING.fieldOf("expression", Expression.Script::source),
            INT.range((int) Short.MIN_VALUE, (int) Short.MAX_VALUE).fieldOf("version", Expression.Script::version),
            Expression.Script::new);

    public static final JsonCodec<Expression> MOLANG = JsonCodec.of((out, expression) -> {
        if (expression instanceof Expression.Constant constant) FLOAT.encode(out, constant.value());
        else if (expression instanceof Expression.Script script) {
            if (script.version() == null) STRING.encode(out, script.source());
            else VERSIONED.encode(out, script);
        }
    }, in -> {
        if (in.required().isJsonObject()) return VERSIONED.decode(in);
        if (in.value() instanceof JsonPrimitive p) {
            if (p.isBoolean()) return new Expression.Constant(p.getAsBoolean() ? 1 : 0);
            if (p.isNumber()) return new Expression.Constant(FLOAT.decode(in));
        }
        return new Expression.Script(STRING.decode(in));
    });

    public static final JsonCodec<Expression> CODEC = MOLANG;
    public static final JsonCodec<Components> COMPONENTS = JsonCodec.tuple(
            MOLANG, Components::x, MOLANG, Components::y, MOLANG, Components::z, Components::new);
    public static final JsonCodec<Components> MOLANG_VEC3 = JsonCodec.of(COMPONENTS::encode, in -> {
        if (in.value() instanceof JsonArray values) {
            if (values.size() == 3) return COMPONENTS.decode(in);
            if (values.size() != 1) throw in.expected("one or three components");
            in = in.index(0);
        }
        var scalar = MOLANG.decode(in);
        return new Components(scalar, scalar, scalar);
    });

    public static Expression read(JsonElement value, float fallback) {
        return value == null ? new Expression.Constant(fallback) : CODEC.decode(value);
    }
}
