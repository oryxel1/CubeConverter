package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ControllerColorTest {
    @Test
    void keepsDynamicAndPartialTintsWithOrWithoutArrays() {
        var controllers = BedrockControllerParser.parse("""
                {"render_controllers":{
                  "controller.render.logo":{"overlay_color":{"r":1,"a":"query.life_time"}},
                  "controller.render.actor":{"arrays":{},"color":{"b":"variable.blue / 256"},
                    "is_hurt_color":{"g":"this"},"on_fire_color":{"a":0.5}}
                }}
                """);
        var overlay = controllers.get(0).colors().get("overlay_color");
        assertEquals("1", overlay.red());
        assertNull(overlay.green());
        assertEquals("query.life_time", overlay.alpha());
        var actor = controllers.get(1).colors();
        assertEquals("variable.blue / 256", actor.get("color").blue());
        assertEquals("this", actor.get("is_hurt_color").green());
        assertEquals("0.5", actor.get("on_fire_color").alpha());
        assertFalse(actor.containsKey("overlay_color"));
    }
}
