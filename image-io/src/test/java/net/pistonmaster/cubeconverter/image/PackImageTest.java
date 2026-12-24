package net.pistonmaster.cubeconverter.image;

import net.pistonmaster.cubeconverter.resource.PackFiles;
import net.pistonmaster.cubeconverter.resource.PackResources;
import net.pistonmaster.cubeconverter.resource.TextureSet;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class PackImageTest {
    @Test
    void classicColorIgnoresAuxiliaryImagesButNeverRetriesAnotherColorFormat() throws Exception {
        var files = new HashMap<String, byte[]>();
        var color = new TextureSet.Image("color");
        var normal = new TextureSet.Image("normal");
        files.put("textures/color.tga", new byte[]{1, 2});
        files.put("textures/color.png", PackImage.png(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)));
        var set = new TextureSet.Resolved(new TextureSet(color, normal, null, null, null),
                new PackResources.Layer("pack", PackFiles.of(files)), "textures/test.texture_set.json");
        assertThrows(IOException.class, () -> PackImage.materialImages(set, 1));
        assertThrows(IOException.class, () -> PackImage.materialColor(set, 1));
        files.remove("textures/color.tga");
        assertNotNull(PackImage.materialColor(set, 1));
        assertThrows(IOException.class, () -> PackImage.materialImages(set, 1));
        files.put("textures/normal.png", new byte[]{1, 2});
        assertNotNull(PackImage.materialColor(set, 1));
        assertThrows(IOException.class, () -> PackImage.materialImages(set, 1));
        files.put("textures/normal.png", PackImage.png(new BufferedImage(1, 1, BufferedImage.TYPE_BYTE_GRAY)));
        assertThrows(IOException.class, () -> PackImage.materialImages(set, 1));
        files.put("textures/normal.png", files.get("textures/color.png"));
        assertNotNull(PackImage.materialImages(set, 1).get(color));
    }

    @Test
    void preservesEncodedPngAndChecksDimensionsBeforeDecoding() throws Exception {
        var source = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        source.setRGB(1, 0, 0x80884422);
        var bytes = PackImage.png(source);
        var image = new PackImage(bytes, PackImage.format("icon", bytes), 2);
        assertSame(bytes, image.png(false));
        assertEquals(0x80884422, image.image().getRGB(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new PackImage(bytes, "png", 1).image());
    }
}
