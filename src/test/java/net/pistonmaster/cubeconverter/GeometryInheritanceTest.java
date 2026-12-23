package net.pistonmaster.cubeconverter;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.LegacyGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeometryInheritanceTest {
    @Test
    void aLocalModernParentWinsOverExternalLookupAndIsEmittedOnce() {
        var document = JsonParser.parseString("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.base","texture_width":128},
                  "bones":[{"name":"head","cubes":[{"size":[2,2,2],"uv":[0,0]}]}]}],
                 "geometry.hat:geometry.base":{"bones":[{"name":"hat","parent":"head"}]}}
                """).getAsJsonObject();
        var models = BedrockGeometryParser.parse(document, name -> fail("Unexpected lookup " + name));
        assertEquals(2, models.size());
        var child = models.get(1);
        assertEquals("geometry.hat", child.identifier());
        assertEquals(128F, child.textureSize().getX());
        assertEquals(1, child.bones().get(0).getCubes().size());
        assertEquals("head", child.bones().get(1).getParent());
        assertEquals(1, models.get(0).bones().size());
    }

    @Test
    void rootAndNestedCubesIdentifyTheirDirectOwners() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"body","cubes":[{"size":[1,1,1],"uv":[0,0]}]},
                  {"name":"arm","parent":"body","cubes":[{"size":[2,1,1],"uv":[2,2]}]}]}}
                """).get(0);
        var bones = BedrockGeometryModel.fromJson(model.toJson()).get(0).bones();
        assertEquals("body", bones.get(0).getCubes().get(0).getParent());
        assertEquals("arm", bones.get(1).getCubes().get(0).getParent());
        assertEquals("body", bones.get(1).getParent());
    }

    @Test
    void missingParentSkipsOnlyTheDependentChain() {
        var models = BedrockGeometryParser.parse("""
                {"geometry.bad:geometry.missing":{},"geometry.leaf:geometry.bad":{},
                 "geometry.good:geometry.base":{},"geometry.base":{"texturewidth":32}}
                """);
        assertEquals(2, models.size());
        assertEquals("geometry.good", models.get(0).identifier());
        assertEquals(32, models.get(0).textureSize().getX());
        assertEquals("geometry.base", models.get(1).identifier());
    }

    @Test
    void rejectsAmbiguousExternalParentsInEitherFormat() {
        var child = JsonParser.parseString("""
                {"geometry.child:geometry.base":{}}
                """).getAsJsonObject();
        for (String library : new String[]{
                """
                {"minecraft:geometry":[{"description":{"identifier":"geometry.base","texture_width":64}},
                                       {"description":{"identifier":"geometry.base","texture_width":128}}]}
                """,
                """
                {"geometry.base":{},"geometry.base:geometry.other":{}}
                """}) {
            assertThrows(IllegalArgumentException.class, () -> BedrockGeometryParser.parse(child,
                    name -> JsonParser.parseString(library).getAsJsonObject()));
        }
    }

    @Test
    void childBeforeParentInheritsAtlasAndAppendsOrResetsCubes() {
        var models = BedrockGeometryParser.parse("""
                {"geometry.child:geometry.base":{"bones":[
                  {"name":"body","cubes":[{"size":[2,1,1],"uv":[2,2]}]},
                  {"name":"hat","reset":true}]},
                 "geometry.base":{"texturewidth":128,"bones":[
                  {"name":"body","mirror":true,"cubes":[{"size":[1,1,1],"uv":[0,0]}]},
                  {"name":"hat","cubes":[{"size":[1,1,1],"uv":[1,1]}]}]}}
                """);
        var child = models.get(0);
        assertEquals("geometry.child", child.identifier());
        assertEquals(128, child.textureSize().getX());
        var cubes = child.bones().get(0).getCubes();
        assertTrue(cubes.get(0).isMirror());
        assertFalse(cubes.get(1).isMirror());
        assertTrue(child.bones().get(1).getCubes().isEmpty());
        assertEquals(1, models.get(1).bones().get(0).getCubes().size());
    }

    @Test
    void matchesModernLibraryParentsByIdentifierAndPreservesBoneReferences() {
        var library = JsonParser.parseString("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.unrelated"}},
                {"description":{"identifier":"geometry.base","texture_width":128,"visible_bounds_height":3},
                "bones":[{"name":"Body","cubes":[{"size":[1,2,3],"uv":[0,0]}]}]}]}
                """).getAsJsonObject();
        var child = JsonParser.parseString("""
                {"geometry.child:geometry.base":{"bones":[{"name":"hat","parent":"body"}]}}
                """).getAsJsonObject();
        var model = BedrockGeometryParser.parse(child, name -> library).get(0);
        assertEquals(128, model.textureSize().getX());
        assertEquals(3, model.visibleBounds().get("visible_bounds_height").getAsInt());
        assertEquals("Body", model.bones().get(1).getParent());
        assertEquals(1, model.bones().get(0).getCubes().size());
    }

    @Test
    void joinsMeshesAcrossFilesWithDifferentAtlasSizes() {
        String mesh = """
                {"name":"body","poly_mesh":{"positions":[[0,0,0],[1,0,0],[1,1,0]],
                "normals":[[0,0,1],[0,0,1],[0,0,1]],"uvs":[[16,0],[0,1],[1,1]],"polys":"tri_list"}}
                """;
        var parent = JsonParser.parseString("{\"geometry.base\":{\"texturewidth\":32,\"bones\":[" + mesh + "]}}").getAsJsonObject();
        var child = JsonParser.parseString("{\"geometry.skin:geometry.base\":{\"texturewidth\":64,\"bones\":[" + mesh + "]}}").getAsJsonObject();
        var model = BedrockGeometryParser.parse(child, name -> parent).get(0);
        var polygons = model.bones().get(0).getGeometry().polygons(64, 64);
        assertEquals(.5F, polygons.get(0).get(0).u());
        assertEquals(.25F, polygons.get(1).get(0).u());
        assertThrows(IllegalArgumentException.class, () -> BedrockGeometryParser.parse(child));
        assertThrows(IllegalArgumentException.class, () -> BedrockGeometryParser.parse("""
                {"geometry.a:geometry.b":{},"geometry.b:geometry.a":{}}
                """));
    }

    @Test
    void editingAnAtlasKeepsCullingBoundsCapeRenderGroupAndExplicitGuiFraming() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.prop",
                "visible_bounds_height":3.5,"visible_bounds_width":4,"visible_bounds_offset":[0,1,2]},
                "cape":"test","bones":[{"name":"a","render_group_id":3}],
                "item_display_transforms":{"gui":{"fit_to_frame":false},"ground":{}}}]}
                """).get(0);
        model.textureSize().setX(32);
        var out = model.toJson().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject();
        var description = out.getAsJsonObject("description");
        assertEquals(32, description.get("texture_width").getAsInt());
        assertEquals(3.5F, description.get("visible_bounds_height").getAsFloat());
        assertEquals(4, description.get("visible_bounds_width").getAsInt());
        assertEquals(2, description.getAsJsonArray("visible_bounds_offset").get(2).getAsInt());
        assertEquals("test", out.get("cape").getAsString());
        assertEquals(3, out.getAsJsonArray("bones").get(0).getAsJsonObject().get("render_group_id").getAsInt());
        var display = out.getAsJsonObject("item_display_transforms");
        assertFalse(display.getAsJsonObject("gui").get("fit_to_frame").getAsBoolean());
        assertFalse(display.getAsJsonObject("ground").has("fit_to_frame"));
    }

    @Test
    void skinMigrationKeepsMeshesAcrossAnIntermediateLayerAndLeavesThePackUntouched() {
        var document = JsonParser.parseString("""
                {"geometry.base":{"texturewidth":32,"visible_bounds_height":3,"bones":[
                  {"name":"BODY","poly_mesh":{"positions":[[0,0,0],[1,0,0],[1,1,0]],
                  "normals":[[0,0,1],[0,0,1],[0,0,1]],"uvs":[[16,0],[0,1],[1,1]],"polys":"tri_list"}}]},
                 "geometry.middle:geometry.base":{"bones":[{"name":"Body","pivot":[1,2,3]}]},
                 "geometry.skin:geometry.middle":{"texturewidth":64,"bones":[
                  {"name":"body","mirror":true,"cubes":[{"size":[1,1,1]}]}]}}
                """).getAsJsonObject();
        var original = document.deepCopy();
        var skin = LegacyGeometry.resolveSkin(document, "geometry.skin", name -> fail());
        var bone = skin.getAsJsonArray("bones").get(0).getAsJsonObject();
        assertEquals(.5, bone.getAsJsonObject("poly_mesh").getAsJsonArray("uvs").get(0).getAsJsonArray().get(0).getAsDouble());
        assertTrue(bone.getAsJsonArray("cubes").get(0).getAsJsonObject().get("mirror").getAsBoolean());
        assertEquals(3, skin.getAsJsonObject("description").get("visible_bounds_height").getAsInt());
        assertEquals(original, document);
    }
}
