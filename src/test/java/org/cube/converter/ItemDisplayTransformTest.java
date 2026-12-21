package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ItemDisplayTransformTest {
    @Test
    void declaresTheRequiredVersionOnlyWhileDisplayTransformsArePresent() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"item_display_transforms":{"gui":{"scale":[2,2,2]}}}]}
                """).get(0);
        var saved = model.compile();
        assertEquals("1.21.20", saved.get("format_version").getAsString());
        assertEquals(2F, BedrockGeometryModel.fromJson(saved).get(0).getItemDisplayTransforms().get("gui").scale().getX());
        model.getItemDisplayTransforms().clear();
        assertEquals("1.21.0", model.compile().get("format_version").getAsString());
    }

    @Test
    void foldsSeparatePivotsIntoTranslationWithoutLosingBedrockOnlyContexts() {
        var source = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[{"size":[1,2,3],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"rotation":[0,0,90],"rotation_pivot":[1,0,0],
                 "translation":[2,0,0],"scale":[2,1,1],"scale_pivot":[3,0,0]},
                 "shelf":{"translation":[0,2,0]},"ground":{"translation":[0,1,0]}}}]}
                """).get(0);
        var geometry = BedrockGeometryModel.fromJson(source.compile()).get(0);
        assertEquals(2F, geometry.getItemDisplayTransforms().get("shelf").translation().getY());
        var display = geometry.toJavaItemModel("skin", RotationType.POST_1_21_11).compile().getAsJsonObject("display");
        var translation = display.getAsJsonObject("gui").getAsJsonArray("translation");
        assertEquals(3F, translation.get(0).getAsFloat(), .0001F);
        assertEquals(-4F, translation.get(1).getAsFloat(), .0001F);
        assertFalse(display.has("shelf"));
        assertEquals(1F, display.getAsJsonObject("ground").getAsJsonArray("scale").get(1).getAsFloat());
        assertEquals(display, geometry.toJavaMultiItemModel("skin").get(0).compile().get("display"));
    }
}
