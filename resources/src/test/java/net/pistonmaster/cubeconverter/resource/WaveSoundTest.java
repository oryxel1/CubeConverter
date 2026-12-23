package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

class WaveSoundTest {
    @Test
    void readsFloatMetadataWithoutDecodingSamplesAndRejectsNonFiniteAudio() throws IOException {
        var wave = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        wave.putInt(0x46464952).putInt(40).putInt(0x45564157);
        wave.putInt(0x20746d66).putInt(16).putShort((short) 3).putShort((short) 1);
        wave.putInt(48000).putInt(192000).putShort((short) 4).putShort((short) 32);
        wave.putInt(0x61746164).putInt(4).putFloat(Float.NaN);
        assertEquals(new WaveSound.Metadata(3, 32, 48000, 1, 1), WaveSound.metadata(wave.array()));
        assertThrows(IOException.class, () -> WaveSound.read(wave.array()));
        wave.putFloat(44, -0.5F);
        assertArrayEquals(new byte[]{0, (byte) 0xc0}, WaveSound.read(wave.array()).pcm());
    }
}
