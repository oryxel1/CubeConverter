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
import net.pistonmaster.cubeconverter.resource.PackLayout;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipException;

/** An in-memory ZIP with a writable overlay. Reads inflate each requested entry at most once. */
public final class PackArchive implements PackFiles<byte[]>, AutoCloseable {
    private final ZipFile zip;
    private final Map<String, ZipArchiveEntry> entries = new LinkedHashMap<>();
    private final List<ZipArchiveEntry> shadowed = new ArrayList<>();
    private final Map<String, byte[]> values = new HashMap<>();

    public PackArchive(byte[] bytes) throws IOException {
        this(bytes, Long.MAX_VALUE);
    }

    public PackArchive(byte[] bytes, long maxExpandedBytes) throws IOException {
        if (maxExpandedBytes < 0) throw new IllegalArgumentException("Negative expansion limit");
        var channel = new SeekableInMemoryByteChannel(bytes.clone());
        zip = ZipFile.builder().setSeekableByteChannel(channel).get();
        try {
            long remaining = maxExpandedBytes;
            for (var entry : Collections.list(zip.getEntriesInPhysicalOrder())) {
                if (entry.isDirectory()) continue;
                if (entry.getSize() < 0 || entry.getSize() > Integer.MAX_VALUE - 8)
                    throw new ZipException("ZIP entry size is unknown or exceeds the array limit");
                if (entry.getSize() > remaining) throw new ZipException("ZIP entries expand beyond the archive size limit");
                remaining -= entry.getSize();
                var previous = entries.put(PackLayout.normalize(entry.getName()), entry);
                if (previous != null) shadowed.add(previous);
            }
        } catch (IOException | RuntimeException error) {
            zip.close();
            throw error;
        }
    }

    public synchronized List<String> files() { return List.copyOf(entries.keySet()); }

    public synchronized boolean contains(String path) { return entries.containsKey(path); }

    public synchronized byte[] get(String path) {
        try {
            return read(path);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private byte[] read(String path) throws IOException {
        byte[] cached = values.get(path);
        if (cached != null) return cached;
        var entry = entries.get(path);
        if (entry == null) return null;
        byte[] data = inflate(entry);
        values.put(path, data);
        return data;
    }

    private byte[] inflate(ZipArchiveEntry entry) throws IOException {
        if (!zip.canReadEntryData(entry)) throw new ZipException("Unsupported ZIP entry: " + entry.getName());
        try (var input = new CheckedInputStream(zip.getInputStream(entry), new CRC32())) {
            byte[] data = input.readNBytes((int) entry.getSize() + 1);
            if (data.length != entry.getSize() || input.getChecksum().getValue() != entry.getCrc())
                throw new ZipException("ZIP entry size or checksum does not match its central directory");
            return data;
        }
    }

    public synchronized boolean put(String path, byte[] value) {
        Objects.requireNonNull(value);
        boolean replaced = contains(path);
        if (!replaced) entries.put(path, null);
        values.put(path, value);
        return replaced;
    }

    /** Validate all entries before accepting the archive and detach the files from the ZIP. */
    public synchronized PackFiles<byte[]> materialize() throws IOException {
        for (var entry : shadowed) inflate(entry);
        shadowed.clear();
        var result = new LinkedHashMap<String, byte[]>();
        for (String path : entries.keySet()) result.put(path, read(path));
        return PackFiles.of(result);
    }

    @Override public synchronized void close() throws IOException { zip.close(); }
}
