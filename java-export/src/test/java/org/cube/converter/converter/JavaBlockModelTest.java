package org.cube.converter.converter;

import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.ItemDisplayTransform;
import org.cube.converter.model.element.Parent;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position2V;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JavaBlockModelTest {
    private record Geometry(List<Parent> getParents, Position2V getTextureSize,
                            Map<String, ItemDisplayTransform> getItemDisplayTransforms,
                            Map<String, Sprite> getTextureMeshSprites) implements ExportGeometry {}

    @Test
    void exportsBlockFacesAndTheirSourceWithoutABedrockParser() {
        var bone = new Parent("body", Position3V.zero(), Position3V.zero());
        var size = new Position3V(4, 8, 2);
        var uv = UVMap.fromBoxUV(size, new Float[]{0F, 0F}, false);
        bone.getCubes().put(7, new Cube(Position3V.zero(), Position3V.zero(), size, Position3V.zero(), false, uv));
        var geometry = new Geometry(List.of(bone), new Position2V(16, 16), Map.of(), Map.of());
        var textures = new EnumMap<Direction, String>(Direction.class);
        for (var face : Direction.values()) textures.put(face, "test:body");

        var block = JavaBlockModel.export(geometry, textures, Map.of());
        assertEquals(List.of(new JavaBlockModel.Source("body", 7, Map.of())), block.sources());
        var element = block.model().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(6, element.getAsJsonObject("faces").size());
    }
}
