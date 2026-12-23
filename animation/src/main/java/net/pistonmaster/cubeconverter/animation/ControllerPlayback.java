package net.pistonmaster.cubeconverter.animation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** One instance per actor. The host owns the Molang variable scope and the child animation clocks. */
public final class ControllerPlayback {
    public record Weighted(String name, float weight) {}
    public record Frame(String current, String outgoing, float outgoingWeight, boolean shortestPath,
                        List<Weighted> animations) {}

    public interface Definition {
        String initial();
        Map<String, ? extends State> states();
    }

    public interface State {
        List<? extends Reference> animations();
        List<? extends Transition> transitions();
        Map<String, ? extends Variable> variables();
        List<String> entry();
        List<String> exit();
        float blend();
        default float outgoingWeight(float elapsed) {
            return blend() <= 0 ? 0 : Math.max(0, 1 - elapsed / blend());
        }
        boolean shortestPath();
    }

    public interface Reference {
        String name();
        Expression weight();
    }

    public interface Transition {
        String target();
        Expression condition();
    }

    public interface Variable {
        Expression input();
        float remap(float value);
    }

    private final Definition controller;
    private String current;
    private String outgoing;
    private float elapsed;
    private boolean needsReset;

    public ControllerPlayback(Definition controller) {
        this.controller = controller;
    }

    private static <E extends Exception> void run(List<String> lines, Molang.Numbers<E> engine) throws E {
        if (!lines.isEmpty()) engine.evaluate(String.join("\n", lines));
    }

    public void reset() {
        needsReset = false;
        current = outgoing = null;
        elapsed = 0;
    }

    /**
     * Host callbacks may have side effects that cannot be rolled back. If a callback throws,
     * restore the host scope and call reset() before advancing this actor again.
     */
    public <E extends Exception> Frame advance(float delta, Molang.Numbers<E> engine,
                                               BiConsumer<String, Float> variables) throws E {
        if (!Float.isFinite(delta) || delta < 0) throw new IllegalArgumentException("Invalid time step");
        if (needsReset) throw new IllegalStateException("Reset controller playback after a failed update");
        needsReset = true;
        if (current == null) {
            current = controller.initial();
            run(controller.states().get(current).entry(), engine);
        }
        var state = controller.states().get(current);
        for (var transition : state.transitions()) {
            if (engine.value(transition.condition()) == 0) continue;
            if (!current.equals(transition.target())) {
                run(state.exit(), engine);
                outgoing = state.blend() > 0 ? current : null;
                elapsed = 0;
                current = transition.target();
                run(controller.states().get(current).entry(), engine);
            }
            break;
        }
        elapsed += delta;
        float oldWeight = 0;
        boolean shortest = false;
        var animations = new ArrayList<Weighted>();
        if (outgoing != null) {
            var previous = controller.states().get(outgoing);
            if (elapsed >= previous.blend()) outgoing = null;
            else {
                oldWeight = previous.outgoingWeight(elapsed);
                shortest = previous.shortestPath();
                sample(previous, oldWeight, engine, variables, animations);
            }
        }
        sample(controller.states().get(current), 1 - oldWeight, engine, variables, animations);
        needsReset = false;
        return new Frame(current, outgoing, oldWeight, shortest, List.copyOf(animations));
    }

    /** Append a state’s weighted references after evaluating its variables. ActorPlayback owns transitions for nested graphs. */
    public static <E extends Exception> void sample(State state, float weight,
            Molang.Numbers<E> engine, BiConsumer<String, Float> variables, List<Weighted> output) throws E {
        if (weight == 0) return;
        for (var entry : state.variables().entrySet()) {
            var variable = entry.getValue();
            variables.accept(entry.getKey(), variable.remap(engine.value(variable.input())));
        }
        for (var animation : state.animations())
            output.add(new Weighted(animation.name(), weight * engine.value(animation.weight())));
    }
}
