package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TgaImageTest {
    @Test void paletteRunsRespectOriginAndAlpha() {
        byte[] bytes = {0,1,9,0,0,2,0,32,0,0,0,0,3,0,1,0,8,48,
                1,2,3,4,5,6,7,8, (byte) 129,0,0,1};
        var image = TgaImage.read(bytes, 3);
        assertArrayEquals(new int[]{0x08070605, 0x04030201, 0x04030201}, image.argb());
        assertThrows(IllegalArgumentException.class, () -> TgaImage.read(bytes, 2));
        bytes[26] = (byte) 131;
        assertThrows(IllegalArgumentException.class, () -> TgaImage.read(bytes, 3));
    }
}
