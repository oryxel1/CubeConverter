package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import org.junit.jupiter.api.Test;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BedrockControllerLightingTest {
    @Test
    void laterEditsCannotChangeTextureArraySelection() {
        var values = new ArrayList<>(List.of("Texture.first"));
        var array = new BedrockRenderController.Array("Array.skin", values);
        var builder = BedrockRenderController.builder("controller.render.skin")
                .textureArray(array).texture("Array.skin[0]");
        var controller = builder.build();
        values.clear();
        builder.texture("Texture.second");
        assertEquals(List.of("Texture.first"), controller.textures().get(0).values());
        assertEquals(List.of("Array.skin[0]"), controller.textureExpressions());
        assertThrows(UnsupportedOperationException.class, () -> controller.textures().clear());
    }

    @Test
    void retainsLightingExpressionsAndMaterialOverrideOrderWithArrays() {
        final var controller = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.logo":{
                "geometry":"Geometry.default","textures":["Texture.default"],
                "materials":[{"*":"Material.default"},{"Light*":"Array.materials[query.variant]"}],
                "ignore_lighting":true,"light_color_multiplier":"query.variant * 0.5",
                "arrays":{"materials":{"Array.materials":["Material.normal","Material.glow"]}}
            }}}
            """).get(0);
        assertTrue(controller.ignoreLighting());
        assertEquals("query.variant * 0.5", controller.lightColorMultiplierExpression());
        assertEquals(List.of("*", "Light*"), controller.materialAssignments().stream().map(BedrockRenderController.MaterialAssignment::pattern).toList());
        assertEquals(2, controller.materials().get(0).values().size());
    }

    @Test
    void retainsRepeatedMaterialPatternsInTheirDeclaredPositions() {
        final var controller = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.repeated":{
                "materials":[{"*":"Material.base"},{"Arm*":"Material.glow"},{"*":"Material.final"}]
            }}}
            """).get(0);
        assertEquals(List.of(
            new BedrockRenderController.MaterialAssignment("*", "Material.base"),
            new BedrockRenderController.MaterialAssignment("Arm*", "Material.glow"),
            new BedrockRenderController.MaterialAssignment("*", "Material.final")
        ), controller.materialAssignments());
        assertThrows(UnsupportedOperationException.class, () -> controller.materialAssignments().clear());
    }

    @Test
    void copiesMaterialAssignmentsAndUsesDefaultRenderingControls() {
        final var materials = new ArrayList<BedrockRenderController.MaterialAssignment>();
        materials.add(new BedrockRenderController.MaterialAssignment("*", "Material.base"));
        materials.add(new BedrockRenderController.MaterialAssignment("Arm*", "Material.glow"));
        final var controller = BedrockRenderController.builder("controller.render.default")
                .materialAssignments(materials).geometryExpression("Geometry.default").texture("Texture.default").build();
        materials.clear();
        assertEquals(List.of(new BedrockRenderController.MaterialAssignment("*", "Material.base"),
            new BedrockRenderController.MaterialAssignment("Arm*", "Material.glow")), controller.materialAssignments());
        assertFalse(controller.ignoreLighting());
        assertEquals(BedrockRenderController.UvAnimation.IDENTITY, controller.uvAnimation());
    }

    @Test
    void defaultsAndNumericMultipliersDoNotRequireArrays() {
        final var defaults = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.default":{}}}
            """).get(0);
        assertFalse(defaults.ignoreLighting());
        assertEquals(1F, Float.parseFloat(defaults.lightColorMultiplierExpression()));
        final var dimmed = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.default":{"light_color_multiplier":0.4}}}
            """).get(0);
        assertEquals(0.4F, Float.parseFloat(dimmed.lightColorMultiplierExpression()));
    }
    @Test
    void retainsIndependentUvComponentsAndIdentityDefaults() {
        final var explicit = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.uv":{
                "uv_anim":{"offset":[-0.25,{}],"scale":[false,2.5]}
            }}}
            """).get(0).uvAnimation();
        assertEquals(-0.25F, Float.parseFloat(explicit.offsetU()));
        assertEquals(0F, Float.parseFloat(explicit.offsetV()));
        assertEquals(1F, Float.parseFloat(explicit.scaleU()));
        assertEquals(2.5F, Float.parseFloat(explicit.scaleV()));
        final var missing = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.default":{}}}
            """).get(0).uvAnimation();
        assertEquals(BedrockRenderController.UvAnimation.IDENTITY, missing);
        final var malformed = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.default":{
                "uv_anim":{"offset":[0.4],"scale":null}
            }}}
            """).get(0).uvAnimation();
        assertEquals(BedrockRenderController.UvAnimation.IDENTITY, malformed);
    }

}
