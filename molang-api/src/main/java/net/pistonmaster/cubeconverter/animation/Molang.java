package net.pistonmaster.cubeconverter.animation;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Bind one set of trusted asset expressions to a host interpreter. Values are never cached. */
public final class Molang<C, P, V, E extends Exception> {
    @FunctionalInterface
    public interface Compiler<P, E extends Exception> {
        P compile(String source) throws E;
    }

    @FunctionalInterface
    public interface Engine<C, P, V, E extends Exception> {
        V evaluate(C context, P program) throws E;
    }

    @FunctionalInterface
    public interface Numbers<E extends Exception> {
        float evaluate(String source) throws E;

        default float value(Expression expression) throws E {
            return expression instanceof Expression.Constant c ? c.value() : evaluate(((Expression.Script) expression).source());
        }
    }

    private final Compiler<P, E> compiler;
    private final Engine<C, P, V, E> engine;
    private final Map<String, P> programs = new HashMap<>();

    public Molang(Compiler<P, E> compiler, Engine<C, P, V, E> engine) {
        this.compiler = Objects.requireNonNull(compiler);
        this.engine = Objects.requireNonNull(engine);
    }

    public V evaluate(C context, String source) throws E {
        P program = programs.get(source);
        if (program == null) {
            program = Objects.requireNonNull(compiler.compile(source));
            programs.put(source, program);
        }
        return engine.evaluate(context, program);
    }
}
