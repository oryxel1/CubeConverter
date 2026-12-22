package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.model.GeometryQueries;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ActorLayersTest {
    @Test void skipsInactiveLayersAndPreservesOrderedVisibilityAndPartialTint() {
        var controller = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.a":{"geometry":"geometry.a","textures":["texture.a"],
             "part_visibility":[{"*":false},{"head*":true}],"overlay_color":{"r":"0.5"}}}}
            """).get(0);
        var entity = BedrockEntityData.builder("a").controllers(List.of(new BedrockActorData.RenderController("a","0"),
                new BedrockActorData.RenderController("a","1"))).build();
        var layers = RenderEvaluation.layers(entity, Map.of("a", controller), s -> s, arrays -> {},
                s -> switch (s) { case "true" -> 1f; case "false" -> 0f; default -> Float.parseFloat(s); });
        assertEquals(1, layers.size());
        var layer = layers.get(0);
        assertFalse(layer.visible("leg", true));
        assertTrue(layer.visible("head2", false));
        var tint = layer.colors().values().iterator().next();
        assertEquals(0.5f, tint.red());
        assertNull(tint.alpha());
    }

    @Test void acceptsNamedAxesAndTruncatesNumericAxes() {
        var offsets = Map.of("tip", new GeometryQueries.Pivot(2, 4, 6));
        assertEquals(6, GeometryQueries.pivot(offsets, List.of("tip","z")));
        assertEquals(4, GeometryQueries.pivot(offsets, List.of("tip",1.9)));
        assertEquals(0, GeometryQueries.pivot(offsets, List.of("tip",3)));
    }
}
