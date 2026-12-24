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
package net.pistonmaster.cubeconverter.image;

import net.pistonmaster.cubeconverter.resource.PackFiles;
import net.pistonmaster.cubeconverter.resource.TextureSet;
import net.pistonmaster.cubeconverter.resource.TgaTexture;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Decodes on demand and keeps original PNG bytes unless the caller requests a fresh encoding. */
public final class PackImage {
    private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private final byte[] bytes;
    private final String format;
    private final long maxPixels;
    private BufferedImage image;

    public PackImage(byte[] bytes, String format, long maxPixels) {
        this.bytes = bytes;
        this.format = format;
        this.maxPixels = maxPixels;
    }

    /** TGA has no mandatory signature, so it needs a filename extension. */
    public static String format(String path, byte[] bytes) {
        if (bytes.length > PNG.length && Arrays.equals(bytes, 0, PNG.length, PNG, 0, PNG.length)) return "png";
        if (bytes.length >= 3 && bytes[0] == -1 && bytes[1] == -40 && bytes[2] == -1) return "jpg";
        return path.endsWith(".tga") ? "tga" : null;
    }

    /** Classic rendering only needs color, even when a PBR channel is missing or corrupt. */
    public static BufferedImage materialColor(TextureSet.Resolved set, long maxPixels) throws IOException {
        if (set.definition().color() instanceof TextureSet.Image image)
            return materialImage(set.layer().files(), set.imagePath(image), 3, maxPixels);
        var rgba = ((TextureSet.Uniform) set.definition().color()).channels();
        var color = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        color.setRGB(0, 0, rgba.get(3) << 24 | rgba.get(0) << 16 | rgba.get(1) << 8 | rgba.get(2));
        return color;
    }

    /** Decode all referenced images before exposing a usable material. Uniform channels need no image. */
    public static Map<TextureSet.Image, BufferedImage> materialImages(TextureSet.Resolved set, long maxPixels) throws IOException {
        var images = new LinkedHashMap<TextureSet.Image, BufferedImage>();
        var definition = set.definition();
        for (var channel : new TextureSet.Channel[]{definition.color(), definition.normal(), definition.heightmap(),
                definition.metalnessEmissiveRoughness(), definition.metalnessEmissiveRoughnessSubsurface()}) {
            if (!(channel instanceof TextureSet.Image image)) continue;
            int min = channel == definition.heightmap() ? 1 : channel == definition.metalnessEmissiveRoughnessSubsurface() ? 4 : 3;
            images.put(image, materialImage(set.layer().files(), set.imagePath(image), min, maxPixels));
        }
        return Map.copyOf(images);
    }

    private static BufferedImage materialImage(PackFiles<byte[]> files, String name, int minChannels, long maxPixels) throws IOException {
        String path = files.resolveTexture(name);
        if (path == null) throw new IOException("Missing texture " + name);
        try {
            return decodeLayer(path, files.get(path), minChannels, maxPixels);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid material image " + path, invalid);
        }
    }

    private static BufferedImage decodeLayer(String path, byte[] data, int minChannels, long maxPixels) throws IOException {
        String format = format(path, data);
        if (format == null) throw new IOException("Unknown image format for " + path);
        BufferedImage decoded = new PackImage(data, format, maxPixels).image();
        int channels = decoded.getColorModel().getNumComponents();
        // The TGA decoder expands both grayscale and color inputs to ARGB.
        if (format.equals("tga") && (data[2] == 3 || data[2] == 11)) channels = (data[16] & 255) / 8;
        if (minChannels == 1 ? channels != 1 : channels < minChannels || channels > 4)
            throw new IOException("Invalid channel count for " + path);
        return decoded;
    }

    public synchronized BufferedImage image() throws IOException {
        if (image == null) image = decode();
        return image;
    }

    private BufferedImage decode() throws IOException {
        if ("tga".equals(format)) {
            var texture = TgaTexture.read(bytes, maxPixels);
            var result = new BufferedImage(texture.width(), texture.height(), BufferedImage.TYPE_INT_ARGB);
            result.setRGB(0, 0, texture.width(), texture.height(), texture.argb(), 0, texture.width());
            return result;
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unrecognized image");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > maxPixels)
                    throw new IllegalArgumentException("Image dimensions " + width + "x" + height + " exceed the decoding limit");
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    public byte[] png(boolean reencode) throws IOException {
        return !reencode && "png".equals(format) ? bytes : png(image());
    }

    public static byte[] png(BufferedImage image) throws IOException {
        var result = new ByteArrayOutputStream();
        try (var out = new MemoryCacheImageOutputStream(result)) {
            if (!ImageIO.write(image, "png", out)) throw new IOException("No PNG writer");
        }
        return result.toByteArray();
    }
}
