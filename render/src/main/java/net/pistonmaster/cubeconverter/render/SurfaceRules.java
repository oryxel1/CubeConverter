package net.pistonmaster.cubeconverter.render;

import net.pistonmaster.cubeconverter.animation.Molang;

import java.util.ArrayList;
import java.util.List;

public final class SurfaceRules {
    private SurfaceRules() {}

    public interface Uv {
        String offsetU();
        String offsetV();
        String scaleU();
        String scaleV();
    }

    public interface Rule {
        String pattern();
        String expression();
    }

    @FunctionalInterface
    public interface Condition<E extends Exception> {
        boolean test(String expression) throws E;
    }

    @FunctionalInterface
    public interface Visibility<T> {
        T create(String pattern, boolean visible);
    }

    public record Surface<T>(float offsetU, float offsetV, float scaleU, float scaleV, float light,
                          List<T> visibility) {}

    /** Evaluate expressions in declaration order since they can update actor variables. */
    public static <T, E extends Exception> Surface<T> evaluate(Uv uv, List<? extends Rule> rules, String light,
            Molang.Numbers<E> numbers, Condition<E> condition, Visibility<T> factory) throws E {
        float u = numbers.evaluate(uv.offsetU()), v = numbers.evaluate(uv.offsetV());
        float width = numbers.evaluate(uv.scaleU()), height = numbers.evaluate(uv.scaleV());
        var visibility = new ArrayList<T>();
        for (var rule : rules)
            visibility.add(factory.create(rule.pattern(), condition.test(rule.expression())));
        return new Surface<>(u, v, width, height, numbers.evaluate(light), List.copyOf(visibility));
    }
}
