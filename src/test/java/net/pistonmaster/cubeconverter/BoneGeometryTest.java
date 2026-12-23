package net.pistonmaster.cubeconverter;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry;
import net.pistonmaster.cubeconverter.model.element.PolygonMesh;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoneGeometryTest {
    @Test
    void exportsASelfParentedLegacyRootFromASkinCatalogWithATrailingComma() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.fish":{"bones":[{"name":"body","parent":"body",
                "cubes":[{"size":[1,2,3],"uv":[0,0]}]}]}, }
                """).get(0);
        assertEquals(1, model.toJavaItemModel("fish", ItemExportOptions.MODERN).toJson().getAsJsonArray("elements").size());
    }

    @Test
    void projectionIgnoresStaleNormalsButStillValidatesPositionsAndUvs() {
        var bone = new BoneGeometry();
        String mesh = """
                {"poly_mesh":{"positions":[[0,0,0],[1,0,0],[0,1,0]],"normals":[[0,0,1]],
                "uvs":[[0,0],[1,0],[0,1]],"polys":[[[0,99,0],[1,0,1],[2,0,2]]]}}
                """;
        bone.read(JsonParser.parseString(mesh).getAsJsonObject());
        assertEquals(3, bone.projectedPolygons(16, 16).get(0).size());
        assertThrows(IllegalArgumentException.class, () -> bone.polygons(16, 16));
        for (String corner : new String[]{"9,0,0", "0,0,9"}) {
            bone.read(JsonParser.parseString(mesh.replace("0,99,0", corner)).getAsJsonObject());
            assertThrows(IllegalArgumentException.class, () -> bone.projectedPolygons(16, 16));
        }
    }

    @Test
    void stringMeshUsesIdentityDefaultsAndKeepsItsPlaceAmongObjects() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"arm","texture_meshes":[
                  "texture.icon",{"texture":"layer","scale":2,"use_pixel_depth":true}]}]}]}
                """).get(0);
        var meshes = BedrockGeometryModel.fromJson(model.toJson()).get(0).bones().get(0).getGeometry().textureMeshes();
        assertEquals("texture.icon", meshes.get(0).texture());
        assertTrue(meshes.get(0).position().isZero());
        assertTrue(meshes.get(0).rotation().isZero());
        assertTrue(meshes.get(0).localPivot().isZero());
        assertArrayEquals(new float[]{1, 1, 1}, meshes.get(0).scale().toArray());
        assertFalse(meshes.get(0).usePixelDepth());
        assertEquals("layer", meshes.get(1).texture());
        assertTrue(meshes.get(1).usePixelDepth());
    }

    @Test
    void keepsLocatorFormsAndTextureMeshesOnBonesWithoutCubes() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"arm","locators":{
                    "tip":[1,2,3],"grip":{"offset":[2,1,0],"rotation":[0,30,0],"ignore_inherited_scale":true}},
                    "texture_meshes":[{"texture":"item","scale":2,"local_pivot":[1,0,0],"use_pixel_depth":true},
                    {"texture":"other","scale":[3,4,5]}]}]}]}
                """).get(0);
        var bone = BedrockGeometryModel.fromJson(model.toJson()).get(0).bones().get(0).clone().getGeometry();
        assertEquals(3F, bone.locators().get("tip").offset().getZ());
        assertEquals(30F, bone.locators().get("grip").rotation().getY());
        assertTrue(bone.locators().get("grip").ignoreInheritedScale());
        assertEquals(2F, bone.textureMeshes().get(0).scale().getZ());
        assertEquals(1F, bone.textureMeshes().get(0).localPivot().getX());
        assertTrue(bone.textureMeshes().get(0).usePixelDepth());
        assertEquals(4F, bone.textureMeshes().get(1).scale().getY());
    }

    @Test
    void resolvesIndependentPolygonIndicesAndSequentialTriangles() {
        for (String polys : new String[]{"[[[1,0,2],[0,2,1],[2,1,0]]]", "\"tri_list\""}) {
            var model = BedrockGeometryModel.fromJson("""
                    {"geometry.mesh":{"bones":[{"name":"mesh","poly_mesh":{
                      "positions":[[0,0,0],[1,0,0],[1,1,0]],"normals":[[0,0,1],[0,0,1],[0,0,1]],
                      "uvs":[[0,0],[8,0],[8,4]],"polys":%s}}]}}
                    """.formatted(polys)).get(0);
            var triangles = BedrockGeometryModel.fromJson(model.toJson()).get(0).bones().get(0)
                    .getGeometry().polygons(16, 16);
            assertEquals(3, triangles.get(0).size());
            var first = triangles.get(0).get(0);
            assertEquals(polys.startsWith("[") ? 1F : 0F, first.position().getX());
            assertEquals(polys.startsWith("[") ? .25F : 0F, first.v());
        }
    }

    @Test
    void recompilesEditedGeometryWithBoxAndPerFaceMaterials() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.actor"},"bones":[
                  {"name":"body","mirror":true,"cubes":[{"size":[2,4,6],"uv":[3,4]},
                  {"size":[4,4,4],"inflate":1,"uv":{"up":{"uv":[8,2],"uv_size":[-4,2],
                    "uv_rotation":90,"material_instance":"gold"}}}]}]}]}
                """).get(0);
        model.bones().get(0).getPivot().setX(12);
        var result = BedrockGeometryModel.fromJson(model.toJson()).get(0);
        assertEquals("geometry.actor", result.identifier());
        var bone = result.bones().get(0);
        assertEquals(12F, bone.getPivot().getX());
        assertArrayEquals(new Float[]{11F,10F,9F,14F}, bone.getCubes().get(0).getUvMap().getUvMap().get(Direction.NORTH));
        var face = bone.getCubes().get(1).getUvMap();
        assertEquals("gold", face.getMaterialInstances().get(Direction.UP));
        assertEquals(90F, face.getUvRotation().get(Direction.UP));
        assertEquals(4F, face.getUvMap().get(Direction.UP)[2]);
    }

    @Test
    void joiningUnequalBuffersRebasesEveryIndexAndPreservesPrecision() {
        var source = JsonParser.parseString("""
                {"positions":[[0.123456789,0,0],[1,0,0],[0,1,0]],"normals":[[0,0,1]],"uvs":[[0,0],[4,2]],
                 "polys":[[[0,0,1],[1,0,0],[2,0,1]]]}
                """).getAsJsonObject();
        var mesh = PolygonMesh.read(source, 8, 8, 3, 1);
        var joined = mesh.join(mesh, 6, 2);
        var saved = joined.toJson();
        assertEquals(0.123456789, saved.getAsJsonArray("positions").get(3).getAsJsonArray().get(0).getAsDouble());
        assertEquals(JsonParser.parseString("[3,1,3]"), saved.getAsJsonArray("polys").get(1).getAsJsonArray().get(0));
        assertEquals(.5F, PolygonMesh.read(saved, 16, 16, 6, 2).polygons().get(1).get(0).u());
        assertThrows(IllegalArgumentException.class, () -> mesh.join(mesh, 5, 2));
        assertThrows(IllegalArgumentException.class, () -> mesh.join(mesh, 6, 1));
    }

    @Test
    void lazyBonePropertiesFollowEditsAndDeferMalformedMeshErrors() {
        var bone = new BoneGeometry();
        bone.read(JsonParser.parseString("""
                {"poly_mesh":{},"binding":"q.item_slot","texture_meshes":["icon"],"reset":true,"render_group_id":2}
                """).getAsJsonObject());
        assertTrue(bone.hasPolygonMesh());
        assertEquals("q.item_slot", bone.binding());
        assertTrue(bone.reset());
        assertEquals(2, bone.renderGroupId());
        assertTrue(bone.textureMeshes(true).get(0).usePixelDepth());
        assertFalse(bone.textureMeshes(false).get(0).usePixelDepth());
        bone.read(JsonParser.parseString("""
                {"binding":"q.other","reset":false}
                """).getAsJsonObject());
        assertEquals("q.other", bone.binding());
        assertFalse(bone.reset());
        assertThrows(IllegalArgumentException.class, () -> bone.polygons(16, 16));
    }
}
