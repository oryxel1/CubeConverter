package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FaceExportTest {
    @Test
    void mirrorsSparseFacesOnlyOnExportAndCarriesTheirMaterialAndRotation() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":16,"texture_height":16},
                  "bones":[{"name":"b","mirror":true,"cubes":[
                    {"size":[1,2,3],"uv":{"east":{"uv":[5,2],"uv_size":[-3,2],"uv_rotation":90,"material_instance":"trim"}}},
                    {"size":[1,2,3],"mirror":false,"uv":{"east":{"uv":[5,2]}}}
                  ]}]}]}
                """).get(0);
        var item = geometry.toJavaItemModel("base", ItemExportOptions.MODERN);
        item.materialTextures().put("trim", "test:gold");
        var json = item.toJson();
        assertEquals("test:gold", json.getAsJsonObject("textures").get("material_trim").getAsString());
        var elements = json.getAsJsonArray("elements");
        var faces = elements.get(0).getAsJsonObject().getAsJsonObject("faces");
        assertFalse(faces.has("east"));
        var west = faces.getAsJsonObject("west");
        assertEquals(2F, west.getAsJsonArray("uv").get(0).getAsFloat());
        assertEquals(270, west.get("rotation").getAsInt());
        assertEquals("#material_trim", west.get("texture").getAsString());
        assertTrue(elements.get(1).getAsJsonObject().getAsJsonObject("faces").has("east"));
        var separate = geometry.toJavaMultiItemModel("base").get(0);
        assertEquals("#WEST", separate.toJson().getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("west").get("texture").getAsString());
        var original = geometry.bones().get(0).getCubes().get(0).getUvMap();
        assertEquals("trim", original.toJavaPerfaceUV(16, 16).getMaterialInstances().get(Direction.EAST));
        assertEquals(5F, original.getUvMap().get(Direction.EAST)[0]);
    }
}
