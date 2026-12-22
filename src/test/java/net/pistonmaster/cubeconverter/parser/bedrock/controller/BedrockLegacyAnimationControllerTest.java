package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.parser.bedrock.data.impl.BedrockEntityParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BedrockLegacyAnimationControllerTest {
    @Test
    void preservesLegacyDeclarationsInOrderIndependentlyOfModernScripts() {
        final var entity = BedrockEntityParser.parse("""
            {"format_version":"1.8.0","minecraft:client_entity":{"description":{
                "identifier":"test:mob","animations":{"face":"animation.test.face"},
                "animation_controllers":[{"first":"controller.animation.test.first"},
                    null,{"invalid":4,"second":"controller.animation.test.second"}],
                "scripts":{"animate":["face"]}
            }}}
            """);
        assertEquals(List.of(new BedrockActorData.AnimationController("first", "controller.animation.test.first"),
            new BedrockActorData.AnimationController("second", "controller.animation.test.second")), entity.animationControllers());
        assertEquals(1, entity.scripts().animates().size());
        assertThrows(UnsupportedOperationException.class, () -> entity.animationControllers().clear());
    }

    @Test
    void defaultsWithoutInventingImplicitControllers() {
        final var entity = BedrockEntityParser.parse("""
            {"minecraft:client_entity":{"description":{"identifier":"test:mob"}}}
            """);
        assertTrue(entity.animationControllers().isEmpty());
        assertTrue(entity.scripts().animates().isEmpty());
    }
}
