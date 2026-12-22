package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextureMeshExtruderTest {
    @Test
    void stringMeshesUseCallerDepthAndOnlyVisibleTexelsConsumeTheBudget() {
        var bone = new BoneGeometry();
        bone.read(JsonParser.parseString("""
                {"texture_meshes":["item",{"texture":"item","use_pixel_depth":false}]}
                """).getAsJsonObject());
        var mesh = bone.textureMeshes(true).get(0);
        assertFalse(bone.textureMeshes().get(0).usePixelDepth());
        assertFalse(bone.textureMeshes(true).get(1).usePixelDepth());
        var voxel = TextureMeshExtruder.extrude(mesh, 16, 16, 32, 16,
                (x, y) -> x == 3 && y == 2 ? 2 : 1, 1).get(0);
        assertArrayEquals(new float[]{1.5F, 0, 2}, voxel.origin().toArray());
        assertArrayEquals(new float[]{.5F, 2, 1}, voxel.size().toArray());
        assertEquals(1.75F, voxel.u());
        assertEquals(2.5F, voxel.v());
        assertThrows(IllegalArgumentException.class, () ->
                TextureMeshExtruder.extrude(mesh, 16, 16, 2, 1, (x, y) -> 255, 1));
    }
}
