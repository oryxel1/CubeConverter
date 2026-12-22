package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodec;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.FLOAT;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

public final class ExpressionReader {
    private ExpressionReader() {}

    public static final JsonCodec<Expression> CODEC = JsonCodec.either(
            value -> value instanceof JsonPrimitive primitive && primitive.isNumber(),
            Expression.Constant.class, FLOAT.xmap(Expression.Constant::new, Expression.Constant::value),
            Expression.Script.class, STRING.xmap(Expression.Script::new, Expression.Script::source));

    public static Expression read(JsonElement value, float fallback) {
        return value == null ? new Expression.Constant(fallback) : CODEC.decode(value);
    }
}
