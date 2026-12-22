package net.pistonmaster.cubeconverter.animation;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnimationGraphTest {
    @Test void resolvesOnlyReachableTracksAndRejectsCyclesWithoutPoisoningOtherRoots() {
        var loads = new ArrayList<String>();
        var graph = new AnimationGraph<List<String>, String, RuntimeException>(
                Map.of("a", "controller.animation.a", "b", "controller.animation.b", "walk", "animation.walk")) {
            protected boolean isController(String name) { return false; }
            protected List<String> controller(String name) {
                return name.endsWith(".a") ? List.of("a") : List.of("missing", "walk", "walk");
            }
            protected String clip(String name) { loads.add(name); return name; }
            protected Iterable<String> references(List<String> value) { return value; }
        };
        assertThrows(IllegalArgumentException.class, () -> graph.resolve("a", false));
        assertNull(graph.resolvedController("controller.animation.a"));
        assertTrue(graph.resolve("controller.animation.b", true));
        assertEquals(List.of("animation.walk"), loads);
        assertFalse(graph.resolve("missing", false));
    }
}
