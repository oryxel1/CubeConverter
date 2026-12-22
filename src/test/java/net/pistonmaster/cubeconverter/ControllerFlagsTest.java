package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ControllerFlagsTest {
    @Test
    void distinguishesMissingAndExplicitFlagsWithAndWithoutArrays() {
        var controllers = BedrockControllerParser.parse("""
                {"render_controllers":{
                  "controller.render.speech":{"rebuild_animation_matrices":true,"filter_lighting":false},
                  "controller.render.eye":{"arrays":{"textures":{"array.eye":["texture.open"]}},
                    "filter_lighting":true,"rebuild_animation_matrices":false},
                  "controller.render.base":{}}}
                """);
        assertTrue(controllers.get(0).rebuildAnimationMatrices());
        assertFalse(controllers.get(0).filterLighting());
        assertFalse(controllers.get(1).rebuildAnimationMatrices());
        assertTrue(controllers.get(1).filterLighting());
        assertEquals("texture.open", controllers.get(1).textures().get(0).values().get(0));
        assertNull(controllers.get(2).rebuildAnimationMatrices());
        assertNull(controllers.get(2).filterLighting());
    }
}
