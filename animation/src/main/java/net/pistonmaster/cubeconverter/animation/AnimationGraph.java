package net.pistonmaster.cubeconverter.animation;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Lazy per-actor dependency resolution. Missing aliases are allowed in inherited controllers. */
public abstract class AnimationGraph<C, A, E extends Exception> {
    private final Map<String, String> aliases;
    private final Map<String, Integer> heights = new LinkedHashMap<>();
    private final Map<String, C> controllers = new LinkedHashMap<>();
    private final Map<String, A> clips = new LinkedHashMap<>();

    protected AnimationGraph(Map<String, String> aliases) {
        this.aliases = Map.copyOf(aliases);
    }

    protected abstract boolean isController(String name);
    protected abstract C controller(String name) throws E;
    protected abstract A clip(String name) throws E;
    protected abstract Iterable<String> references(C controller);

    public final String name(String reference, boolean direct) {
        return direct ? reference : aliases.get(reference);
    }

    public final C resolvedController(String name) { return controllers.get(name); }
    public final A resolvedClip(String name) { return clips.get(name); }

    /** Resolve before sampling so cycles fail without running scripts or creating players. */
    public final boolean resolve(String reference, boolean direct) throws E {
        return visit(name(reference, direct), new HashSet<>()) > 0;
    }

    private int visit(String name, Set<String> path) throws E {
        if (name == null || name.isEmpty()) return 0;
        if (path.size() > 32 || !path.add(name))
            throw new IllegalArgumentException("Cyclic or excessively deep actor controller " + name);
        try {
            Integer height = heights.get(name);
            if (height != null) {
                if (path.size() + height > 34) throw new IllegalArgumentException("Excessive actor depth");
                return height;
            }
            int depth = 1;
            if (name.startsWith("controller.animation.") || isController(name)) {
                C value = controller(name);
                if (value == null) return 0;
                for (String child : references(value)) depth = Math.max(depth, 1 + visit(name(child, false), path));
                controllers.put(name, value);
            } else {
                A value = clip(name);
                if (value == null) return 0;
                clips.put(name, value);
            }
            heights.put(name, depth);
            return depth;
        } finally {
            path.remove(name);
        }
    }
}
