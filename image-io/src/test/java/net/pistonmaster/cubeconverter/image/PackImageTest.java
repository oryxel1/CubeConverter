package net.pistonmaster.cubeconverter.image;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

class PackImageTest {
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
