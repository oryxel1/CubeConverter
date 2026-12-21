package org.cube.converter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/** A numeric constant or an unevaluated Molang source string. */
public sealed interface Expression {
    record Constant(float value) implements Expression {
        public Constant {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite animation value");
        }
    }

    record Script(String source) implements Expression {}

    static Expression read(JsonElement value, float fallback) {
        if (value == null) return new Constant(fallback);
        if (value instanceof JsonPrimitive p) {
            if (p.isNumber()) return new Constant(p.getAsFloat());
            if (p.isString()) return new Script(p.getAsString());
        }
        throw new IllegalArgumentException("Expected a number or Molang expression");
    }
}
