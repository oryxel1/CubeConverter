package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoxExportTest {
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
