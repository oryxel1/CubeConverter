package org.cube.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolygonExportTest {
    @Test
    void exportsHorizontalQuadAndTaperedTriangleButSkipsDegenerateFaces() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.mesh":{"texturewidth":16,"textureheight":16,"bones":[{"name":"fin","poly_mesh":{
                  "normalized_uvs":true,"positions":[[0,0,0],[4,0,0],[4,0,2],[0,0,2]],"normals":[[0,-1,0]],
                  "uvs":[[0,0],[1,0],[1,1],[0,1]],"polys":[[[3,0,3],[0,0,0],[1,0,1],[2,0,2]],
                  [[3,0,3],[0,0,0],[1,0,1]],[[0,0,0],[0,0,1],[1,0,2]]]}}]}}
                """).get(0);
        var original = model.compile();
        var item = model.toJavaItemModel("base", RotationType.POST_1_21_11);
        assertEquals(3, item.compile().getAsJsonArray("elements").size());
        var cubes = item.getParents().get(0).getCubes().values().iterator();
        var quad = cubes.next();
        assertEquals(90F, quad.getRotation().getX(), .001F);
        assertArrayEquals(new Float[]{0F, 0F, 16F, 16F}, quad.getUvMap().getUvMap().get(Direction.NORTH));
        assertEquals(3F, cubes.next().getSize().getX());
        assertEquals(1F, cubes.next().getSize().getX());
        assertEquals(3, model.toJavaMultiItemModel("base").size());
        assertEquals(original, model.compile());
    }
}
