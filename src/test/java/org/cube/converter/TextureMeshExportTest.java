package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextureMeshExportTest {
    @Test
    void exportsCutoutsOrExtrudedOpaqueTexelsWithoutChangingTheGeometry() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":4,"texture_height":2},
                  "bones":[{"name":"bow","texture_meshes":[{"texture":"icon","position":[2,1,0],
                  "local_pivot":[1,0,0],"scale":[2,1,1],"use_pixel_depth":true}]},
                  {"name":"hidden","neverRender":true,"texture_meshes":["icon"]}]}]}
                """).get(0);
        var original = model.compile();
        var item = model.toJavaItemModel("base", RotationType.POST_1_21_11);
        item.getMaterialTextures().put("icon", "test:bow");
        var elements = item.compile().getAsJsonArray("elements");
        assertEquals(1, elements.size());
        var faces = elements.get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(2, faces.size());
        assertEquals("#material_icon", faces.getAsJsonObject("up").get("texture").getAsString());
        assertEquals(1, model.toJavaMultiItemModel("base").size());

        model.getTextureMeshSprites().put("icon", new BedrockGeometryModel.Sprite(4, 2, (x, z) -> x == 1 ? 2 : 1));
        var parts = model.toJavaMultiItemModel("base");
        assertEquals(2, parts.size());
        var cube = parts.get(0).getParents().get(0).getCubes().values().iterator().next();
        assertEquals(3F, cube.getPosition().getX());
        assertEquals(0.25F, cube.getSize().getY());
        assertArrayEquals(new Float[]{1.5F, .5F, 1.5F, .5F}, cube.getUvMap().getUvMap().get(Direction.NORTH));
        assertEquals(2, model.toJavaItemModel("base", RotationType.POST_1_21_11).compile().getAsJsonArray("elements").size());
        assertEquals(original, model.compile());
    }
}
