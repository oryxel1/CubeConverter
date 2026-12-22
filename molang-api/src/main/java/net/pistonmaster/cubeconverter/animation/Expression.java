package net.pistonmaster.cubeconverter.animation;

/** A numeric constant or an unevaluated Molang source string. */
public sealed interface Expression {
    record Constant(float value) implements Expression {
        public Constant {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite animation value");
        }
    }

    record Script(String source) implements Expression {}
}
