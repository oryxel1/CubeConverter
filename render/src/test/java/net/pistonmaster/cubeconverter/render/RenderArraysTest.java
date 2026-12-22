package net.pistonmaster.cubeconverter.render;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RenderArraysTest {
    @Test
    void expandsNestedReferencesAndRejectsCyclesWithoutAnEngine() {
        var arrays = RenderArrays.resolve(Map.of("base", List.of("skin"),
                "layer", List.of("array.BASE", "overlay")), name -> "texture." + name);
        assertArrayEquals(new String[]{"texture.skin", "texture.overlay"}, arrays.get("layer"));
        assertThrows(IllegalArgumentException.class, () ->
                RenderArrays.resolve(Map.of("base", List.of("array.base")), name -> name));
    }
}
