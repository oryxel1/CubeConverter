package net.pistonmaster.cubeconverter.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DirectoryFilesTest {
    @Test
    void confinesNestedReadAndWriteToTheRoot(@TempDir Path root) {
        var pack = new DirectoryFiles(root);
        assertFalse(pack.put("textures/a.png", new byte[]{1}));
        assertTrue(pack.put("textures/a.png", new byte[]{2}));
        assertEquals(List.of("textures/a.png"), pack.files());
        assertArrayEquals(new byte[]{2}, pack.get("textures/a.png"));
        assertThrows(IllegalArgumentException.class, () -> pack.put("../other", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> pack.get(root.resolve("textures/a.png").toString()));
    }

    @Test
    void validatesOriginalArchivePathsAndExpansionBeforeReading(@TempDir Path root) throws IOException {
        var path = root.resolve("skin.mcpack");
        try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
            zip.putNextEntry(new ZipEntry("skin/"));
            zip.putNextEntry(new ZipEntry("skin/skins.json"));
            zip.write(new byte[]{1, 2});
        }
        assertThrows(ZipException.class, () -> new PackArchive(path, 1, 2, name -> true));
        assertThrows(ZipException.class, () -> new PackArchive(path, 2, 1, name -> true));
        assertThrows(ZipException.class, () -> new PackArchive(path, 2, 2, name -> !name.equals("skin")));
        try (var zip = new PackArchive(path, 2, 2, name -> true)) {
            assertArrayEquals(new byte[]{1, 2}, zip.materialize().get("skin/skins.json"));
        }
    }
}
