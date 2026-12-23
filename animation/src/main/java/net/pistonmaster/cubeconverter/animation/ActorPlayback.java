package net.pistonmaster.cubeconverter.animation;

import java.util.HashMap;
import java.util.Map;

/**
 * One persistent player per controller reference. A state samples its children synchronously,
 * including nested players. Hosts own expression scopes, clip sampling and effect delivery.
 */
public abstract class ActorPlayback<S extends ActorPlayback.State<P>, P> {
    public abstract static class State<P> {
        private float time;

        public final float time() { return time; }
        protected abstract void restartChildren();
        protected abstract String transition();
        protected abstract void enter();
        protected abstract void exit();
        protected abstract void effects();
        protected abstract float blendDuration();
        protected float outgoingWeight(float elapsed) {
            return blendDuration() <= 0 ? 0 : Math.max(0, 1 - elapsed / blendDuration());
        }
        protected abstract boolean shortestPath();
        protected abstract void sample(float weight, P pose);

        final void restart() {
            time = 0;
            restartChildren();
        }

        final void advanceTime(float delta) { time += delta; }
        final void clearTime() { time = 0; }
    }

    private final Map<String,S> states = new HashMap<>();
    private S current, outgoing, pending;
    private float elapsed;
    private boolean failed;

    protected abstract S createState(String name);
    protected abstract void bindQueries(S state);
    protected abstract P emptyPose();
    protected abstract void blend(P output, P before, P after, float progress);

    public final S state(String name) { return states.computeIfAbsent(name, this::createState); }
    public final S current() { return current; }
    public final void select(String name) { pending = state(name); }

    /** A nested restart retains the selected state. Use reset after a host failure. */
    public final void restart() {
        if (current != null) current.restart();
    }

    public final void reset() {
        states.clear();
        current = outgoing = pending = null;
        failed = false;
        elapsed = 0;
    }

    public static boolean deferredEntry(String version) {
        String[] parts = version.split("\\.", -1);
        if (parts.length != 3) throw new IllegalArgumentException("Expected controller version triple");
        int result = 0;
        int[] threshold = {1, 18, 10};
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].matches("[0-9]{1,5}") || Integer.parseInt(parts[i]) > 65535)
                throw new IllegalArgumentException("Invalid controller version");
            if (result == 0) result = Integer.compare(Integer.parseInt(parts[i]), threshold[i]);
        }
        return result >= 0;
    }

    public final void advance(String initial, boolean deferred, float delta, float weight, boolean events, P pose) {
        if (failed) throw new IllegalStateException("Reset actor after failed update");
        if (!Float.isFinite(delta) || delta < 0) throw new IllegalArgumentException("Invalid time step");
        failed = true;
        boolean first = current == null;
        if (first) current = state(initial);
        S previous = current;
        boolean forced = pending != null;
        boolean defer = first && deferred;
        if (!first || (!forced && !defer)) {
            bindQueries(previous);
            previous.advanceTime(delta);
        }
        S next = pending;
        pending = null;
        if (!forced && !defer) {
            String target = previous.transition();
            if (target != null) next = state(target);
        }
        if (next != null) {
            current = next;
            current.restart();
            outgoing = (first && forced) || previous.blendDuration() <= 0 ? null : previous;
            elapsed = 0;
        } else if (defer) {
            current.restart();
        }
        boolean entered = events && (first || previous != current);
        if (entered && !first) previous.exit();
        if (entered) current.enter();
        sample(delta, weight, pose);
        if (entered) current.effects();
        failed = false;
    }

    private void sample(float delta, float weight, P pose) {
        if (outgoing == null) {
            current.sample(weight, pose);
            return;
        }
        outgoing.advanceTime(delta);
        elapsed += delta;
        float remaining = outgoing.outgoingWeight(elapsed);
        if (elapsed >= outgoing.blendDuration()) {
            S previous = outgoing;
            outgoing = null;
            current.sample(weight, pose);
            previous.clearTime();
        } else if (outgoing.shortestPath()) {
            P before = emptyPose(), after = emptyPose();
            outgoing.sample(1, before);
            current.sample(1, after);
            blend(pose, before, after, 1 - remaining);
        } else {
            outgoing.sample(remaining, pose);
            current.sample(1 - remaining, pose);
        }
    }
}
