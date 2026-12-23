package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.converter.ItemExportResult;
import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemDisplayTransformTest {
    @Test
    void framesRotatedElementsInScreenSpace() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                  {"origin":[-4,0,-2],"size":[8,8,4],"rotation":[0,0,45]}]}],
                  "item_display_transforms":{"gui":{"fit_to_frame":true}}}]}
                """).get(0);
        var gui = model.toJavaItemModel("base", ItemExportOptions.MODERN).display().getAsJsonObject("gui");
        assertEquals(Math.sqrt(2), gui.getAsJsonArray("scale").get(0).getAsDouble(), .0001);
        assertEquals(4 * Math.sqrt(2), gui.getAsJsonArray("translation").get(1).getAsDouble(), .0001);
    }

    @Test
    void keepsModernVersionsAndRaisesOlderOnesForEditedFaceRotations() {
        for (String version : new String[]{"1.12.0", "1.26.40"}) {
            var model = BedrockGeometryModel.fromJson("""
                    {"format_version":"%s","minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                      {"size":[4,4,4],"uv":{"north":{"uv":[1,2]}}}]}]}]}
                    """.formatted(version)).get(0);
            assertEquals(version, model.toJson().get("format_version").getAsString());
            model.bones().get(0).getCubes().get(0).getUvMap().rotate(Direction.NORTH, 1);
            assertEquals(version.equals("1.12.0") ? "1.21.0" : version, model.toJson().get("format_version").getAsString());
        }
    }

    @Test
    void framesAllVisiblePartsTogetherAndReportsUnsupportedDisplayContexts() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                  {"origin":[0,0,0],"size":[4,4,4]},{"origin":[4,0,0],"size":[4,4,4]},
                  {"origin":[20,0,0],"size":[1,1,1],"uv":{}}]}],
                  "item_display_transforms":{"gui":{},"shelf":{},"embedded":{}}}]}
                """).get(0);
        var result = ItemExporter.exportWithDiagnostics(Map.of(), model, ItemExportOptions.MODERN, ModelFit.JAVA_ITEM);
        var gui = result.model().display().getAsJsonObject("gui");
        assertEquals(2F, gui.getAsJsonArray("scale").get(0).getAsFloat());
        assertEquals(8F, gui.getAsJsonArray("translation").get(0).getAsFloat());
        assertEquals(12F, gui.getAsJsonArray("translation").get(1).getAsFloat());
        assertEquals(2, result.diagnostics().stream()
                .filter(d -> d.issue() == ItemExportResult.Issue.UNSUPPORTED_DISPLAY_CONTEXT).count());
        for (var part : model.toJavaMultiItemModel("base")) assertEquals(gui, part.display().get("gui"));
    }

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
                 "item_display_transforms":{"gui":{"fit_to_frame":false,"rotation":[0,0,90],"rotation_pivot":[1,0,0],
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
