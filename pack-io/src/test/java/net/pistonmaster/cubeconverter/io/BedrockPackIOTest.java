/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.io;

import net.pistonmaster.cubeconverter.resource.PackFiles;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.*;

class BedrockPackIOTest {
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static final byte[] MANIFEST = bytes("""
            {"format_version":2,"header":{"name":"Test","uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
             "subpacks":[{"folder_name":"hd","name":"High","memory_tier":1}]}
            """);

    @Test void wrappedPackRetainsEditsAcrossSubpackSelections() throws Exception {
        byte[] zip = BedrockPackIO.write(PackFiles.of(Map.of("root/manifest.json", MANIFEST,
                "root/image", bytes("base"), "root/subpacks/hd/image", bytes("high"))));
        byte[] nested = BedrockPackIO.write(PackFiles.of(Map.of("download.zip", zip)));
        try (var opened = BedrockPackIO.open(nested)) {
            var hd = opened.selectOrBase("hd");
            assertArrayEquals(bytes("high"), hd.get("image"));
            hd.put("image", bytes("edited"));
            try (var again = BedrockPackIO.open(BedrockPackIO.write(hd.source()))) {
                assertArrayEquals(bytes("base"), again.selectOrBase("stale").get("image"));
                assertArrayEquals(bytes("edited"), again.selectOrBase("hd").get("image"));
            }
        }
    }

    @Test void checksDeclaredBudgetBeforeInflationAndValidatesChecksumsOnRead() throws Exception {
        var zip = BedrockPackIO.write(PackFiles.of(Map.of("alpha", bytes("abc"))));
        assertThrows(ZipException.class, () -> new PackArchive(zip, 2));
        for (int i = 0; i < zip.length - 16; i++) {
            if (zip[i] == 80 && zip[i + 1] == 75 && zip[i + 2] == 1 && zip[i + 3] == 2) {
                zip[i + 16] ^= 1;
                break;
            }
        }
        try (var archive = new PackArchive(zip)) {
            assertTrue(archive.contains("alpha"));
            assertThrows(UncheckedIOException.class, () -> archive.get("alpha"));
        }
    }

    @Test void checksPackIdentityAndReadsOnlyFilesWithSuppliedKeys() throws Exception {
        byte[] key = bytes("1234567890123456");
        byte[] fileKey = bytes("abcdefghijklmnop");
        byte[] entries = encrypt(key, bytes("""
                {"content":[{"path":"manifest.json"},{"path":"sample","key":"abcdefghijklmnop"}]}
                """));
        byte[] header = {0,0,0,0,(byte) 0xfc,(byte) 0xb9,(byte) 0xcf,(byte) 0x9b,0,0,0,0,0,0,0,0,3,'a','b','c'};
        byte[] contents = Arrays.copyOf(header, 256 + entries.length);
        System.arraycopy(entries, 0, contents, 256, entries.length);
        byte[] zip = BedrockPackIO.write(PackFiles.of(Map.of("manifest.json", MANIFEST,
                "contents.json", contents, "sample", encrypt(fileKey, bytes("hello")))));
        assertThrows(IOException.class, () -> BedrockPackIO.open(zip, key, "other"));
        try (var opened = BedrockPackIO.open(zip, key, "ABC")) {
            assertFalse(BedrockPackIO.encrypted(opened.pack().files()));
            assertArrayEquals(bytes("hello"), opened.pack().files().get("sample"));
            assertArrayEquals(MANIFEST, opened.pack().files().get("manifest.json"));
        }
    }

    private static byte[] encrypt(byte[] key, byte[] input) throws Exception {
        var cipher = Cipher.getInstance("AES/CFB8/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(key));
        return cipher.doFinal(input);
    }
}
