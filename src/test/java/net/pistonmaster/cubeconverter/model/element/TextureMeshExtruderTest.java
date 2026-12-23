package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextureMeshExtruderTest {
    @Test
    void highResolutionBowDefaultsToOnePixelOfDepthUnlessDisabled() {
        var bone = new BoneGeometry();
        bone.read(JsonParser.parseString("""
                {"texture_meshes":[{"texture":"bow"},{"texture":"spear","use_pixel_depth":false}]}
                """).getAsJsonObject());
        var meshes = bone.textureMeshes();
        for (var mesh : meshes) {
            var voxel = TextureMeshExtruder.extrude(mesh, 16, 16, 32, 32,
                    (x, y) -> x + y == 0 ? 255 : 0, 1).get(0);
            assertEquals(mesh.texture().equals("bow") ? 1F : 0.5F, voxel.size().getY());
        }
    }

    @Test
    void stringMeshesUseCallerDepthAndOnlyVisibleTexelsConsumeTheBudget() {
        var bone = new BoneGeometry();
        bone.read(JsonParser.parseString("""
                {"texture_meshes":["item",{"texture":"item","use_pixel_depth":false}]}
                """).getAsJsonObject());
        var mesh = bone.textureMeshes(true).get(0);
        assertFalse(bone.textureMeshes(false).get(0).usePixelDepth());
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
