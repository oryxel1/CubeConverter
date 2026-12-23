package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions.JavaModelTarget;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions.RotationFallback;
import net.pistonmaster.cubeconverter.converter.ItemExportResult.Issue;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.util.GsonUtil;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemExporterTest {
    private static List<ItemExportOptions> exportModes() {
        var modes = new ArrayList<ItemExportOptions>();
        for (var target : JavaModelTarget.values()) {
            for (var fallback : RotationFallback.values())
                modes.add(new ItemExportOptions(target, fallback));
        }
        return modes;
    }

    @Test
    void reportsOnlyTheAdjustmentsRequiredByTheTarget() {
        var geometry = BedrockGeometryParser.parse(geometryJson("""
            [{"name":"body","cubes":[{"origin":[0,0,0],"size":[64,2,2],"uv":[0,0],"rotation":[12,0,0]}]}]
            """)).get(0);
        var textures = new EnumMap<Direction, String>(Direction.class);
        for (var face : Direction.values()) textures.put(face, "example:skin");
        var legacy = new ItemExportOptions(JavaModelTarget.PRE_1_21_6, RotationFallback.CLAMP);
        var result = ItemExporter.exportWithDiagnostics(textures, geometry, legacy, ModelFit.JAVA_ITEM);
        assertEquals(List.of(Issue.ROTATION_ADJUSTED, Issue.MODEL_SCALED),
                result.diagnostics().stream().map(ItemExportResult.Diagnostic::issue).toList());
        assertEquals("body", result.diagnostics().get(0).bone());
        assertEquals(22.5F, Math.abs(result.model().bones().get(0).getCubes().get(0).getRotation().getX()));
        var modern = ItemExporter.exportWithDiagnostics(textures, geometry, ItemExportOptions.MODERN, ModelFit.UNBOUNDED);
        assertTrue(modern.diagnostics().isEmpty());
        assertEquals(12F, Math.abs(modern.model().bones().get(0).getCubes().get(0).getRotation().getX()));
    }

    @Test
    void identifiesUnresolvedBindingsWithoutDroppingTheCube() {
        var geometry = BedrockGeometryParser.parse(geometryJson("""
            [{"name":"arm","parent":"missing","cubes":[{"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}]}]
            """)).get(0);
        var result = ItemExporter.exportWithDiagnostics(Map.of(), geometry, ItemExportOptions.MODERN, ModelFit.JAVA_ITEM);
        assertEquals(List.of(Issue.MISSING_PARENT, Issue.MISSING_TEXTURE),
                result.diagnostics().stream().map(ItemExportResult.Diagnostic::issue).toList());
        assertEquals(1, result.model().toJson().getAsJsonArray("elements").size());
    }

    @Test
    void fitsBothEndpointsAroundTheJavaOffsetOnEveryAxis() {
        for (String cube : new String[]{
                """
                {"origin":[25,0,0],"size":[2,2,2],"uv":[0,0]}
                """,
                """
                {"origin":[-80,0,-80],"size":[160,2,160],"uv":[0,0]}
                """,
                """
                {"origin":[-122,-100,0],"size":[122,100,2],"uv":[0,0]}
                """,
                """
                {"origin":[-80,0,0],"size":[80,2,2],"uv":[0,0]}
                """}) {
            final var geometry = BedrockGeometryParser.parse(geometryJson(
                    "[{\"name\":\"body\",\"cubes\":[" + cube + "]}]")).get(0);
            final var model = geometry.toJavaItemModel("test", ItemExportOptions.MODERN);
            final var element = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
            for (String endpoint : new String[]{"from", "to"}) {
                for (var coordinate : element.getAsJsonArray(endpoint)) {
                    assertTrue(coordinate.getAsFloat() >= -16 && coordinate.getAsFloat() <= 32, element::toString);
                }
            }
        }
    }

    @Test
    void ignoresFacelessCubesWhenFittingVisibleGeometry() {
        final var geometry = BedrockGeometryParser.parse(geometryJson("""
                [{"name":"body","cubes":[
                  {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]},
                  {"origin":[0,200,0],"size":[2,2,2],"uv":{}}]}]
                """)).get(0);
        final var model = geometry.toJavaItemModel("test", ItemExportOptions.MODERN);
        assertEquals(1, model.scale());
        final var elements = model.toJson().getAsJsonArray("elements");
        assertEquals(1, elements.size());
        assertEquals(2, elements.get(0).getAsJsonObject().getAsJsonArray("to").get(1).getAsFloat());
    }

    @Test
    void preservesOptionalGeometryFieldsAndNativeTextureDefaults() {
        for (final boolean modern : new boolean[]{false, true}) {
            for (final boolean bones : new boolean[]{false, true}) {
                final JsonObject document = modern ? geometryJson("[]")
                        : GsonUtil.getGson().fromJson("{\"geometry.example\":{}}", JsonObject.class);
                final JsonObject geometry = modern ? document.getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject()
                        : document.getAsJsonObject("geometry.example");
                final JsonObject description = modern ? geometry.getAsJsonObject("description") : geometry;
                final String width = modern ? "texture_width" : "texturewidth";
                final String height = modern ? "texture_height" : "textureheight";
                description.remove(width);
                description.remove(height);
                if (bones) geometry.add("bones", new JsonArray());
                else geometry.remove("bones");
                for (int overrides = 0; overrides < 4; overrides++) {
                    if ((overrides & 1) != 0) description.addProperty(width, 32);
                    else description.add(width, JsonNull.INSTANCE);
                    if ((overrides & 2) != 0) description.addProperty(height, 16);
                    else description.remove(height);
                    final JsonObject original = document.deepCopy();
                    final var models = BedrockGeometryParser.parse(document);
                    assertEquals(1, models.size());
                    final var parsed = models.get(0);
                    assertEquals((overrides & 1) != 0 ? 32 : 64, parsed.textureSize().getX());
                    assertEquals((overrides & 2) != 0 ? 16 : 64, parsed.textureSize().getY());
                    assertTrue(parsed.bones().isEmpty());
                    for (final ItemExportOptions rotation : exportModes()) {
                        final var model = parsed.toJavaItemModel("example:item/actor", rotation);
                        assertEquals(1, model.scale());
                        assertTrue(finiteExport(model).getAsJsonArray("elements").isEmpty());
                    }
                    assertEquals(original, document);
                }
            }
        }
    }

    @Test
    void exportsGeometryWithoutBonesAtUnitScaleForEveryRotationMode() {
        final var geometry = BedrockGeometryParser.parse(geometryJson("[]")).get(0);
        for (final ItemExportOptions rotation : exportModes()) {
            final var model = geometry.toJavaItemModel("example:item/actor", rotation);
            final JsonObject json = finiteExport(model);
            assertEquals(1, model.scale());
            assertTrue(json.getAsJsonArray("elements").isEmpty());
            assertTrue(json.getAsJsonArray("groups").isEmpty());
        }
        assertTrue(geometry.bones().isEmpty());
    }

    @Test
    void preservesLocatorOnlyBonesAndSourceGeometryAtUnitScale() {
        final JsonObject source = geometryJson("""
            [{"name":"root","pivot":[2,3,4],"rotation":[5,10,15],
              "locators":{"attachment":[1,2,3]}},
             {"name":"attachment","parent":"root","pivot":[-2,8,1],"rotation":[0,20,0],
              "cubes":[],"locators":{"trail":{"offset":[0,1,0],"rotation":[0,45,0]}}}]
            """);
        final JsonObject original = source.deepCopy();
        final var geometry = BedrockGeometryParser.parse(source).get(0);
        final var model = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        final JsonObject json = finiteExport(model);
        assertEquals(1, model.scale());
        assertTrue(json.getAsJsonArray("elements").isEmpty());
        assertEquals(2, json.getAsJsonArray("groups").size());
        assertEquals(2, model.bones().size());
        for (int index = 0; index < geometry.bones().size(); index++) {
            final var before = geometry.bones().get(index);
            final var after = model.bones().get(index);
            assertNotSame(before, after);
            assertEquals(before.getName(), after.getName());
            assertEquals(before.getParent(), after.getParent());
            assertArrayEquals(before.getPivot().toArray(), after.getPivot().toArray());
            assertArrayEquals(before.getRotation().toArray(), after.getRotation().toArray());
            assertTrue(before.getCubes().isEmpty());
            assertTrue(after.getCubes().isEmpty());
            assertTrue(json.getAsJsonArray("groups").get(index).getAsJsonObject().getAsJsonArray("children").isEmpty());
        }
        assertArrayEquals(new float[]{2, 3, 4}, geometry.bones().get(0).getPivot().toArray());
        assertArrayEquals(new float[]{5, 10, 15}, geometry.bones().get(0).getRotation().toArray());
        assertEquals("root", geometry.bones().get(1).getParent());
        assertEquals(original, source);
        assertEquals(json, model.toJson());
    }

    @Test
    void preservesPopulatedGeometryFittingAndSourceCoordinates() {
        final var geometry = BedrockGeometryParser.parse(geometryJson("""
            [{"name":"root","pivot":[0,0,0],"cubes":[
                {"origin":[-64,0,0],"size":[64,64,64],"uv":[0,0]}]}]
            """)).get(0);
        final var source = geometry.bones().get(0).getCubes().get(0);
        final var model = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        final JsonObject json = finiteExport(model);
        assertEquals(64F / 24, model.scale(), 1E-5F);
        assertEquals(1, json.getAsJsonArray("elements").size());
        final var converted = model.bones().get(0).getCubes().get(0);
        assertNotSame(source, converted);
        assertArrayEquals(new float[]{24, 24, 24}, converted.getSize().toArray(), 1E-5F);
        assertArrayEquals(new float[]{-24, 0, 0}, converted.getPosition().toArray(), 1E-5F);
        assertArrayEquals(new float[]{64, 64, 64}, source.getSize().toArray());
        assertArrayEquals(new float[]{-64, 0, 0}, source.getPosition().toArray());
        assertEquals(6, json.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").size());
    }

    private static JsonObject finiteExport(final JavaItemModel model) {
        assertTrue(Float.isFinite(model.scale()));
        assertTrue(model.scale() > 0);
        final JsonObject export = new JsonObject();
        export.addProperty("scale", model.scale());
        export.add("model", model.toJson());
        final var gson = GsonUtil.getGson();
        final JsonObject decoded = gson.fromJson(gson.toJson(export), JsonObject.class);
        assertEquals(gson.toJson(export), gson.toJson(decoded));
        assertEquals(model.scale(), decoded.get("scale").getAsFloat());
        return decoded.getAsJsonObject("model");
    }

    private static JsonObject geometryJson(final String bones) {
        return GsonUtil.getGson().fromJson("""
            {"format_version":"1.12.0","minecraft:geometry":[{
                "description":{"identifier":"geometry.example","texture_width":64,"texture_height":64},
                "bones":%s
            }]}
            """.formatted(bones), JsonObject.class);
    }
}
