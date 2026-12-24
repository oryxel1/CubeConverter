package net.pistonmaster.cubeconverter.animation;

/** A numeric constant or an unevaluated Molang source string. */
public sealed interface Expression {
    record Constant(float value) implements Expression {
        public Constant {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Non-finite animation value");
        }
    }

    record Script(String source, Integer version) implements Expression {
        public Script(String source) { this(source, null); }

        public Script {
            if (version != null && (version < Short.MIN_VALUE || version > Short.MAX_VALUE))
                throw new IllegalArgumentException("MoLang version must fit a signed 16-bit integer");
        }
    }
}
