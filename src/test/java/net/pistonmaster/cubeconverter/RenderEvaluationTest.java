package net.pistonmaster.cubeconverter;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.controller.RenderEvaluation;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RenderEvaluationTest {
    @Test void expandsNestedForwardReferencesBeforeBindingAndEvaluatesEachLeafOnce() {
        var controller = BedrockControllerParser.parse("""
                {"render_controllers":{"controller.render.test":{"geometry":"Geometry.body",
                "arrays":{"textures":{"Array.all":["Array.BASE","Texture.c","array.base"],
                "Array.base":["Texture.a","Texture.b"]}},"textures":["Array.all[1]"]}}}
                """).get(0);
        var arrays = new HashMap<String, String[]>();
        var calls = new HashMap<String, Integer>();
        RenderEvaluation.select(controller, source -> {
            calls.merge(source, 1, Integer::sum);
            return source;
        }, arrays::putAll);
        assertArrayEquals(new String[]{"Texture.a", "Texture.b", "Texture.c", "Texture.a", "Texture.b"}, arrays.get("all"));
        assertEquals(1, calls.get("Texture.b"));
        assertFalse(calls.containsKey("Array.BASE"));
    }

    @Test void boundsExpansionOfRepeatedReferences() {
        var document = new JsonObject();
        var arrays = new JsonObject();
        var controller = new JsonObject();
        var controllers = new JsonObject();
        document.add("render_controllers", controllers);
        controllers.add("controller.render.test", controller);
        controller.add("arrays", arrays);
        var textures = new JsonObject();
        arrays.add("textures", textures);
        String previous = "Texture.a";
        for (int i = 0; i < 20; i++) {
            var values = new JsonArray();
            values.add(previous);
            values.add(previous);
            previous = "array.level" + i;
            textures.add(previous, values);
        }
        var parsed = BedrockControllerParser.parse(document).get(0);
        assertThrows(IllegalArgumentException.class, () -> RenderEvaluation.select(parsed,
                source -> source, values -> fail("Partial array bindings")));
    }

    @Test void rejectsCyclesBeforePublishingArrays() {
        var controller = BedrockControllerParser.parse("""
                {"render_controllers":{"controller.render.test":{"arrays":{"textures":{
                "array.a":["array.b"],"array.b":["array.a"]}}}}}
                """).get(0);
        assertThrows(IllegalArgumentException.class, () -> RenderEvaluation.select(controller,
                source -> source, arrays -> fail("Partial array bindings")));
    }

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
