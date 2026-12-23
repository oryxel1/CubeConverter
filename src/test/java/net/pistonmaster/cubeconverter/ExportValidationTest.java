package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ExportValidationTest {
    @Test
    void overflowingBoxStripsStillProduceFiniteEndpoints() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"geometry.test":{"bones":[{"name":"body","cubes":[{"size":[3e38,2,3e38],"uv":[0,0]}]}]}}
                """).get(0);
        var item = geometry.toJavaItemModel("base", ItemExportOptions.MODERN);
        var faces = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(16F, faces.getAsJsonObject("north").getAsJsonArray("uv").get(2).getAsFloat());
    }

    @Test
    void normalizationPreservesOutsideAndReversedTextureCoordinates() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":64,"texture_height":32},"bones":[
                  {"name":"body","cubes":[{"size":[8,1,1],"uv":{"north":{"uv":[95,31],"uv_size":[8,1]},
                  "east":{"uv":[2,33],"uv_size":[-6,-36]}}}]}]}]}
                """).get(0);
        for (var item : new JavaItemModel[]{geometry.toJavaItemModel("base", ItemExportOptions.MODERN),
                geometry.toJavaMultiItemModel("base").get(0)}) {
            var faces = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
            var north = faces.getAsJsonObject("north").getAsJsonArray("uv");
            assertEquals(23.75F, north.get(0).getAsFloat());
            assertEquals(25.75F, north.get(2).getAsFloat());
            var east = faces.getAsJsonObject("east").getAsJsonArray("uv");
            assertEquals(16.5F, east.get(1).getAsFloat());
            assertEquals(-1F, east.get(2).getAsFloat());
            assertEquals(-1.5F, east.get(3).getAsFloat());
        }
    }

    @Test
    void distinguishesImplicitBoxUvFromEmptyFacesAndSingleFacePlanes() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"root","cubes":[
                  {"size":[4,4,4]}, {"size":[1,1,1],"uv":{}},
                  {"size":[2,2,0],"uv":{"north":{"uv":[1,1]}}}
                ]}]}]}
                """).get(0);
        var models = geometry.toJavaMultiItemModel("banner");
        assertEquals(2, models.size());
        assertEquals(6, models.get(0).toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").size());
        assertEquals(1, models.get(1).toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").size());
    }

    @Test
    void fallsBackPerInvalidDimensionAndRejectsInvalidManualSizes() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":0,"texture_height":32},
                "bones":[{"name":"body","cubes":[{"size":[2,4,6],"uv":{"north":{"uv":[0,0]}}}]}]}]}
                """).get(0);
        var item = geometry.toJavaItemModel("skin", ItemExportOptions.MODERN);
        var face = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north");
        assertEquals(.5F, face.getAsJsonArray("uv").get(2).getAsFloat());
        assertEquals(2F, face.getAsJsonArray("uv").get(3).getAsFloat());
        item.textureSize().setY(-1);
        assertThrows(IllegalArgumentException.class, item::toJson);
        var uv = geometry.bones().get(0).getCubes().get(0).getUvMap();
        assertThrows(IllegalArgumentException.class, () -> uv.toJavaPerfaceUV(16, Float.NaN));
    }
}
