package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoxExportTest {
    @Test
    void aMirroredBoxKeepsEditedFacesWhenSavedAsExplicitUvs() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"arm","mirror":true,"cubes":[{"size":[3,2,1],"uv":[0,0]}]}]}}
                """).get(0);
        var map = model.getParents().get(0).getCubes().get(0).getUvMap();
        map.rotate(Direction.NORTH, 1);
        map.rotate(Direction.EAST, 3);
        map.getMaterialInstances().put(Direction.EAST, "trim");
        map.getUvMap().remove(Direction.WEST);
        var saved = BedrockGeometryModel.fromJson(model.compile()).get(0);
        var before = model.toJavaItemModel("base", RotationType.POST_1_21_11);
        var after = saved.toJavaItemModel("base", RotationType.POST_1_21_11);
        before.getMaterialTextures().put("trim", "gold");
        after.getMaterialTextures().put("trim", "gold");
        assertEquals(before.compile().get("elements"), after.compile().get("elements"));
        assertEquals(90F, map.getUvRotation().get(Direction.NORTH));
        assertEquals(4F, map.getUvMap().get(Direction.NORTH)[0]);
    }

    @Test
    void resizingDepthKeepsTheBoxOriginAndReflowsTheJavaFaces() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"arm","cubes":[{"size":[2,4,3],"uv":[1,1]}]}]}}
                """).get(0);
        var cube = model.getParents().get(0).getCubes().get(0);
        cube.getSize().setZ(5);
        var saved = BedrockGeometryModel.fromJson(model.compile()).get(0);
        assertEquals(6F, saved.getParents().get(0).getCubes().get(0).getUvMap().getUvMap().get(Direction.NORTH)[0]);
        for (var item : new JavaItemModel[]{model.toJavaItemModel("base", RotationType.POST_1_21_11),
                model.toJavaMultiItemModel("base").get(0)}) {
            var faces = item.compile().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
            assertEquals(1.5F, faces.getAsJsonObject("north").getAsJsonArray("uv").get(0).getAsFloat());
        }
    }

    @Test
    void editedBoxFacesSurviveBedrockExport() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"arm","cubes":[{"size":[2,4,3],"uv":[1,1]}]}]}}
                """).get(0);
        var map = model.getParents().get(0).getCubes().get(0).getUvMap();
        map.getUvMap().remove(Direction.WEST);
        map.rotate(Direction.UP, 1);
        map.getMaterialInstances().put(Direction.SOUTH, "gold");
        map.getUvMap().get(Direction.NORTH)[0] = 9F;
        var saved = BedrockGeometryModel.fromJson(model.compile()).get(0).getParents().get(0).getCubes().get(0).getUvMap();
        assertFalse(saved.getUvMap().containsKey(Direction.WEST));
        assertEquals(90F, saved.getUvRotation().get(Direction.UP));
        assertEquals("gold", saved.getMaterialInstances().get(Direction.SOUTH));
        assertEquals(9F, saved.getUvMap().get(Direction.NORTH)[0]);
    }

    @Test
    void swapsMirroredSideStripsWithoutReflectingTheSourceTwice() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","mirror":true,"cubes":[{"size":[4,8,2],"uv":[0,0]}]}]}]}
                """).get(0);
        for (var item : new JavaItemModel[]{
                model.toJavaItemModel("base", RotationType.POST_1_21_11), model.toJavaMultiItemModel("base").get(0)}) {
            var faces = item.compile().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
            assertEquals(8, faces.getAsJsonObject("east").getAsJsonArray("uv").get(0).getAsInt());
            assertEquals(0, faces.getAsJsonObject("west").getAsJsonArray("uv").get(2).getAsInt());
        }
        assertEquals(2F, model.getParents().get(0).getCubes().get(0).getUvMap().getUvMap().get(Direction.EAST)[0]);
    }

    @Test
    void hiddenBoneStillTransformsItsVisibleChildWithoutAffectingFit() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[
                  {"name":"root","neverRender":true,"rotation":[0,0,90],"cubes":[{"size":[500,1,1],"uv":[0,0]}]},
                  {"name":"child","parent":"root","cubes":[{"size":[1,2,3],"uv":[0,0]}]}]}}
                """).get(0);
        var item = model.toJavaItemModel("base", RotationType.POST_1_21_11);
        assertEquals(1F, item.getScale());
        var elements = item.compile().getAsJsonArray("elements");
        assertEquals(1, elements.size());
        assertEquals(90, elements.get(0).getAsJsonObject().getAsJsonObject("rotation").get("angle").getAsInt());
        assertEquals(1, model.toJavaMultiItemModel("base").size());
        assertEquals(1, model.getParents().get(0).getCubes().size());
    }

    @Test
    void nullNeverRenderKeepsCubesVisibleInBothExports() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"body","neverRender":null,
                  "cubes":[{"size":[1,2,3],"uv":[0,0]}]}]}}
                """).get(0);
        var item = model.toJavaItemModel("base", RotationType.POST_1_21_11);
        assertEquals(1, item.compile().getAsJsonArray("elements").size());
        assertEquals(1, model.toJavaMultiItemModel("base").size());
    }
}
