package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExportValidationTest {
    @Test
    void skipsInvisibleCubesButKeepsSingleFacePlanes() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"root","cubes":[
                  {"size":[4,4,4]}, {"size":[1,1,1],"uv":{}},
                  {"size":[2,2,0],"uv":{"north":{"uv":[1,1]}}}
                ]}]}]}
                """).get(0);
        var models = geometry.toJavaMultiItemModel("banner");
        assertEquals(1, models.size());
        assertEquals(1, models.get(0).compile().getAsJsonArray("elements").size());
    }

    @Test
    void fallsBackPerInvalidDimensionAndRejectsInvalidManualSizes() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":0,"texture_height":32},
                "bones":[{"name":"body","cubes":[{"size":[2,4,6],"uv":{"north":{"uv":[0,0]}}}]}]}]}
                """).get(0);
        var item = geometry.toJavaItemModel("skin", RotationType.POST_1_21_11);
        var face = item.compile().getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north");
        assertEquals(.5F, face.getAsJsonArray("uv").get(2).getAsFloat());
        assertEquals(2F, face.getAsJsonArray("uv").get(3).getAsFloat());
        item.getTextureSize().setY(-1);
        assertThrows(IllegalArgumentException.class, item::compile);
        var uv = geometry.getParents().get(0).getCubes().get(0).getUvMap();
        assertThrows(IllegalArgumentException.class, () -> uv.toJavaPerfaceUV(16, Float.NaN));
    }
}
