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
package net.pistonmaster.cubeconverter.resource;

/**
 * Decodes TGA textures with the rules of the stb_image loader in the native client: true-color, grayscale and
 * color-mapped images, each optionally run-length encoded.
 */
public final class TgaTexture {

    private static final int HEADER_SIZE = 18;

    private final int width;
    private final int height;
    private final int[] argb;

    private TgaTexture(int width, int height, int[] argb) {
        this.width = width;
        this.height = height;
        this.argb = argb;
    }

    public int width() { return width; }
    public int height() { return height; }

    /** Caller-owned pixels, top row first, with eight bits per channel. */
    public int[] argb() { return argb; }

    public static TgaTexture read(final byte[] data, final long maxPixels) {
        if (data.length < HEADER_SIZE) {
            throw new IllegalArgumentException("Truncated TGA header");
        }
        final int colorMapType = unsigned(data[1]);
        final int imageType = unsigned(data[2]);
        final boolean runLengthEncoded = imageType >= 8;
        final int baseType = imageType & 7;
        if ((imageType & ~11) != 0 || baseType == 0 || colorMapType != (baseType == 1 ? 1 : 0)) {
            throw new IllegalArgumentException("Unsupported TGA image type or color map");
        }
        final boolean indexed = baseType == 1;
        final boolean grey = baseType == 3;
        final int width = word(data, 12);
        final int height = word(data, 14);
        final int bitsPerPixel = unsigned(data[16]);
        if (width == 0 || height == 0
            || !(indexed ? bitsPerPixel == 8 || bitsPerPixel == 16 : supportedDepth(bitsPerPixel, grey))) {
            throw new IllegalArgumentException("Unsupported TGA dimensions or pixel depth");
        }
        // A few run-length packets can declare the largest 65535 x 65535 image.
        if ((long) width * height > Math.min(maxPixels, Integer.MAX_VALUE - 8L)) {
            throw new IllegalArgumentException("Image dimensions " + width + "x" + height + " exceed the decoding limit");
        }
        final int descriptor = unsigned(data[17]);
        if ((descriptor & 0xC0) != 0) {
            throw new IllegalArgumentException("Unsupported TGA interleaving");
        }
        final Cursor cursor = new Cursor(data, HEADER_SIZE + unsigned(data[0]));
        int[] palette = null;
        if (indexed) {
            final int paletteBits = unsigned(data[7]);
            final int paletteLength = word(data, 5);
            if (paletteLength == 0 || !supportedDepth(paletteBits, false)) {
                throw new IllegalArgumentException("Unsupported TGA palette");
            }
            // stb_image skips the first-entry field as bytes and indexes the stored entries from zero.
            cursor.skip(word(data, 3));
            palette = new int[paletteLength];
            for (int i = 0; i < paletteLength; i++) {
                palette[i] = color(cursor, paletteBits, false);
            }
        }
        final boolean rightOrigin = (descriptor & 0x10) != 0;
        final boolean topOrigin = (descriptor & 0x20) != 0;
        final int pixelCount = width * height;
        final int[] pixels = new int[pixelCount];
        int index = 0;
        while (index < pixelCount) {
            final int packet = runLengthEncoded ? cursor.read() : 0;
            final int count = runLengthEncoded ? (packet & 0x7F) + 1 : 1;
            if (count > pixelCount - index) {
                throw new IllegalArgumentException("TGA packet exceeds image bounds");
            }
            final boolean repeated = runLengthEncoded && (packet & 0x80) != 0;
            final int repeatedColor = repeated ? pixel(cursor, bitsPerPixel, grey, palette) : 0;
            for (int i = 0; i < count; i++, index++) {
                final int color = repeated ? repeatedColor : pixel(cursor, bitsPerPixel, grey, palette);
                final int x = rightOrigin ? width - 1 - index % width : index % width;
                final int y = topOrigin ? index / width : height - 1 - index / width;
                pixels[y * width + x] = color;
            }
        }
        return new TgaTexture(width, height, pixels);
    }

    private static boolean supportedDepth(final int bits, final boolean grey) {
        return grey ? bits == 8 || bits == 16 : bits == 8 || bits == 15 || bits == 16 || bits == 24 || bits == 32;
    }

    private static int pixel(final Cursor cursor, final int bits, final boolean grey, final int[] palette) {
        if (palette == null) {
            return color(cursor, bits, grey);
        }
        final int entry = bits == 8 ? cursor.read() : cursor.read() | cursor.read() << 8;
        // stb_image substitutes the first entry for an index outside the palette.
        return palette[entry < palette.length ? entry : 0];
    }

    private static int color(final Cursor cursor, final int bits, final boolean grey) {
        if (bits == 8) {
            return 0xFF000000 | cursor.read() * 0x010101;
        }
        if (bits == 16 && grey) {
            final int value = cursor.read();
            return cursor.read() << 24 | value * 0x010101;
        }
        if (bits == 15 || bits == 16) {
            // 5-5-5 color; stb_image ignores the top bit and keeps the pixel opaque.
            final int value = cursor.read() | cursor.read() << 8;
            return 0xFF000000 | scale5(value >> 10) << 16 | scale5(value >> 5) << 8 | scale5(value);
        }
        final int blue = cursor.read();
        final int green = cursor.read();
        final int red = cursor.read();
        final int alpha = bits == 32 ? cursor.read() : 255;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    private static int scale5(final int value) {
        return (value & 31) * 255 / 31;
    }

    private static int word(final byte[] data, final int index) {
        return unsigned(data[index]) | unsigned(data[index + 1]) << 8;
    }

    private static int unsigned(final byte value) {
        return Byte.toUnsignedInt(value);
    }

    private static final class Cursor {
        private final byte[] data;
        private int offset;

        private Cursor(final byte[] data, final int offset) {
            this.data = data;
            this.offset = offset;
        }

        private int read() {
            if (this.offset >= this.data.length) {
                throw new IllegalArgumentException("Truncated TGA pixel data");
            }
            return unsigned(this.data[this.offset++]);
        }

        private void skip(final int count) {
            if (count > this.data.length - this.offset) {
                throw new IllegalArgumentException("Truncated TGA color map");
            }
            this.offset += count;
        }
    }

}
