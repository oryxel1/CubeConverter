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

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.resource.BedrockResourcePack;
import net.pistonmaster.cubeconverter.resource.PackFiles;
import net.pistonmaster.cubeconverter.resource.PackView;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** A ZIP or mcpack with lazy entries. Keep it open for the lifetime of its selected views. */
public final class BedrockPackIO implements AutoCloseable {
    private static final byte[] HEADER = {0, 0, 0, 0, (byte) 0xFC, (byte) 0xB9, (byte) 0xCF, (byte) 0x9B};
    private static final Set<String> PLAIN = Set.of("manifest.json", "pack_manifest.json", "pack_icon.png",
            "pack_icon.jpg", "README.txt", "contents.json");

    private final PackArchive archive;
    private final BedrockResourcePack<byte[]> pack;

    private BedrockPackIO(PackArchive archive) {
        this.archive = archive;
        pack = BedrockResourcePack.open(archive, BedrockPackIO::json);
    }

    public static BedrockPackIO open(byte[] bytes) throws IOException {
        var archive = new PackArchive(bytes);
        try {
            var files = archive.files();
            if (files.size() == 1 && files.get(0).endsWith(".zip")) {
                byte[] nested = archive.get(files.get(0));
                archive.close();
                archive = new PackArchive(nested);
            }
            return new BedrockPackIO(archive);
        } catch (IOException | RuntimeException error) {
            archive.close();
            throw error;
        }
    }

    public static BedrockPackIO open(byte[] bytes, byte[] key, String contentId) throws IOException {
        var opened = open(bytes);
        try {
            decrypt(opened.pack.files(), key, contentId, path -> {
                throw new IllegalArgumentException("Missing encrypted file: " + path);
            });
            return opened;
        } catch (IOException | RuntimeException error) {
            opened.close();
            throw error;
        }
    }

    public BedrockResourcePack<byte[]> pack() { return pack; }
    public PackView<byte[]> selectOrBase(String folder) { return pack.selectOrBase(folder); }
    @Override public void close() throws IOException { archive.close(); }

    private static JsonObject json(byte[] bytes) {
        return GsonUtil.getGson().fromJson(new String(bytes, StandardCharsets.UTF_8).trim(), JsonObject.class);
    }

    public static boolean encrypted(PackFiles<byte[]> files) {
        byte[] bytes = files.get("contents.json");
        return bytes != null && bytes.length >= HEADER.length && Arrays.equals(bytes, 0, HEADER.length, HEADER, 0, HEADER.length);
    }

    /** Apply a caller-supplied key to a writable pack root before selecting a subpack. */
    public static void decrypt(PackFiles<byte[]> files, byte[] key, String expectedId, Consumer<String> missing) throws IOException {
        byte[] bytes = files.get("contents.json");
        if (!encrypted(files) || bytes.length < 256) throw new IOException("Invalid contents.json header");
        int length = Byte.toUnsignedInt(bytes[16]);
        if (length > 239 || !new String(bytes, 17, length, StandardCharsets.UTF_8).equalsIgnoreCase(expectedId))
            throw new IOException("contents.json content id mismatch");
        try {
            Cipher cipher = Cipher.getInstance("AES/CFB8/NoPadding");
            byte[] manifest = decode(cipher, key, bytes, 256);
            var contents = PackContents.read(json(manifest));
            var updates = new LinkedHashMap<String, byte[]>();
            for (var entry : contents.entries()) {
                if (entry.key() == null || PLAIN.contains(entry.path())) continue;
                byte[] data = files.get(entry.path());
                if (data == null) {
                    missing.accept(entry.path());
                    continue;
                }
                updates.put(entry.path(), decode(cipher, entry.key().getBytes(StandardCharsets.ISO_8859_1), data, 0));
            }
            updates.forEach(files::put);
            files.put("contents.json", manifest);
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not decrypt Bedrock pack", error);
        }
    }

    private static byte[] decode(Cipher cipher, byte[] key, byte[] bytes, int start) throws GeneralSecurityException {
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(Arrays.copyOf(key, 16)));
        return cipher.doFinal(bytes, start, bytes.length - start);
    }

    /** Write the supplied view. Pass its source to retain unselected variants. */
    public static byte[] write(PackFiles<byte[]> files) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.setLevel(Deflater.BEST_SPEED);
            for (String path : files.files()) {
                var entry = new ZipEntry(path);
                entry.setTime(0L);
                zip.putNextEntry(entry);
                zip.write(files.get(path));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
