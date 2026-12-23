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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

/** A directory of pack files. Symbolic links below the root are excluded. */
public final class DirectoryFiles implements PackFiles<byte[]> {
    private final Path root;

    public DirectoryFiles(Path directory) {
        root = directory.toAbsolutePath().normalize();
    }

    private Path resolve(String name) {
        Path relative = Path.of(name.replace('\\', '/'));
        Path path = root.resolve(relative).normalize();
        if (relative.isAbsolute() || !path.startsWith(root) || path.equals(root))
            throw new IllegalArgumentException("Invalid pack path: " + name);
        Path current = root;
        for (var part : root.relativize(path)) {
            current = current.resolve(part);
            if (Files.isSymbolicLink(current)) throw new IllegalArgumentException("Symbolic link in pack path: " + name);
        }
        return path;
    }

    public List<String> files() {
        if (!Files.exists(root)) return List.of();
        try (var paths = Files.walk(root)) {
            return paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .map(root::relativize).map(path -> path.toString().replace('\\', '/')).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean contains(String path) {
        return Files.isRegularFile(resolve(path), LinkOption.NOFOLLOW_LINKS);
    }

    public byte[] get(String path) {
        try {
            var file = resolve(path);
            return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) ? Files.readAllBytes(file) : null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean put(String path, byte[] data) {
        try {
            var file = resolve(path);
            boolean exists = Files.exists(file);
            Files.createDirectories(file.getParent());
            Files.write(file, data);
            return exists;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
