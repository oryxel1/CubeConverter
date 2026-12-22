package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ItemDisplayTransformTest {
    @Test
    void declaresTheRequiredVersionOnlyWhileDisplayTransformsArePresent() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"item_display_transforms":{"gui":{"scale":[2,2,2]}}}]}
                """).get(0);
        var saved = model.toJson();
        assertEquals("1.21.20", saved.get("format_version").getAsString());
        assertEquals(2F, BedrockGeometryModel.fromJson(saved).get(0).itemDisplayTransforms().get("gui").scale().getX());
        model.itemDisplayTransforms().clear();
        assertEquals("1.21.0", model.toJson().get("format_version").getAsString());
    }

    @Test
    void foldsSeparatePivotsIntoTranslationWithoutLosingBedrockOnlyContexts() {
        var source = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[{"size":[1,2,3],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"rotation":[0,0,90],"rotation_pivot":[1,0,0],
                 "translation":[2,0,0],"scale":[2,1,1],"scale_pivot":[3,0,0]},
                 "shelf":{"translation":[0,2,0]},"ground":{"translation":[0,1,0]}}}]}
                """).get(0);
        var geometry = BedrockGeometryModel.fromJson(source.toJson()).get(0);
        assertEquals(2F, geometry.itemDisplayTransforms().get("shelf").translation().getY());
        var display = geometry.toJavaItemModel("skin", ItemExportOptions.MODERN).toJson().getAsJsonObject("display");
        var translation = display.getAsJsonObject("gui").getAsJsonArray("translation");
        assertEquals(3F, translation.get(0).getAsFloat(), .0001F);
        assertEquals(-4F, translation.get(1).getAsFloat(), .0001F);
        assertFalse(display.has("shelf"));
        assertEquals(1F, display.getAsJsonObject("ground").getAsJsonArray("scale").get(1).getAsFloat());
        assertEquals(display, geometry.toJavaMultiItemModel("skin").get(0).toJson().get("display"));
    }
}
