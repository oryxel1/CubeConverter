package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JavaBlockModelTest {
    private record Geometry(List<Bone> bones, Vec2 textureSize,
                            Map<String, ItemDisplayTransform> itemDisplayTransforms,
                            Map<String, Sprite> textureMeshSprites) implements ExportGeometry {}

    @Test
    void exportsBlockFacesAndTheirSourceWithoutABedrockParser() {
        var bone = new Bone("body", Vec3.zero(), Vec3.zero());
        var size = new Vec3(4, 8, 2);
        var uv = UVMap.fromBoxUV(size, new Float[]{0F, 0F}, false);
        bone.getCubes().put(7, new Cube(Vec3.zero(), Vec3.zero(), size, Vec3.zero(), false, uv));
        var geometry = new Geometry(List.of(bone), new Vec2(16, 16), Map.of(), Map.of());
        var textures = new EnumMap<Direction, String>(Direction.class);
        for (var face : Direction.values()) textures.put(face, "test:body");

        var block = JavaBlockModel.export(geometry, textures, Map.of());
        assertEquals(List.of(new JavaBlockModel.Source("body", 7, Map.of())), block.sources());
        var element = block.model().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(6, element.getAsJsonObject("faces").size());
    }
}
