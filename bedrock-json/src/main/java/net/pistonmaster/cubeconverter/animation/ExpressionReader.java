package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.codec.JsonCodec;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

public final class ExpressionReader {
    private ExpressionReader() {}

    public static final JsonCodec<Expression> MOLANG = JsonCodec.either(
            value -> value instanceof JsonPrimitive primitive && primitive.isNumber(),
            Expression.Constant.class, FLOAT.xmap(Expression.Constant::new, Expression.Constant::value),
            Expression.Script.class, STRING.xmap(Expression.Script::new, Expression.Script::source));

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
