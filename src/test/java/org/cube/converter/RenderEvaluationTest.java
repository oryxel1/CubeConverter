package org.cube.converter;

import org.cube.converter.data.bedrock.controller.RenderEvaluation;
import org.cube.converter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RenderEvaluationTest {
    @Test void bindsArraysBeforeSelectionAndKeepsLastMaterialInOrder() {
        var controller = BedrockControllerParser.parse("""
                {"render_controllers":{"controller.render.test":{"geometry":"Geometry.body",
                "arrays":{"textures":{"Array.skin":["Texture.a","Texture.b"]}},
                "materials":[{"*":"Material.a"},{"head":"Material.b"},{"*":"Material.c"}],
                "textures":["Array.skin[1]","Texture.a"],"part_visibility":[{"hat":"0"}]}}}
                """).get(0);
        var arrays = new HashMap<String, String[]>();
        var result = RenderEvaluation.evaluate(controller, key -> key.equals("Array.skin[1]")
                ? arrays.get("skin")[1] : key, arrays::putAll, Float::parseFloat);
        assertEquals(List.of("Texture.b", "Texture.a"), result.textures());
        assertEquals(List.of("head", "*"), List.copyOf(result.selection().materials().keySet()));
        assertEquals("Material.c", result.selection().materials().get("*"));
        assertFalse(result.visibility().get(0).visible());
        assertEquals(1, result.scaleU());
    }
}
