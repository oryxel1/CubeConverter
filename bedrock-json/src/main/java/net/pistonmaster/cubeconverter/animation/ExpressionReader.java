package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

public final class ExpressionReader {
    private ExpressionReader() {}

    public static Expression read(JsonElement value, float fallback) {
        if (value == null) return new Expression.Constant(fallback);
        if (value instanceof JsonPrimitive p) {
            if (p.isNumber()) return new Expression.Constant(p.getAsFloat());
            if (p.isString()) return new Expression.Script(p.getAsString());
        }
        throw new IllegalArgumentException("Expected a number or Molang expression");
    }
}
