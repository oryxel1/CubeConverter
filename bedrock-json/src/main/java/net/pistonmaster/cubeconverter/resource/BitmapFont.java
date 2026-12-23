package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/** Authored font metadata. Unicode pages have 16 rows of 16 UTF-16 code units. */
public record BitmapFont(boolean extended, Integer height, Integer offset) {
    private static final Pattern GLYPH = Pattern.compile("font/glyph_([0-9A-Fa-f]{2})[.]png");

    public static int glyphHeight(int imageHeight) {
        return imageHeight / 16;
    }

    public static List<String> rows(int page) {
        if (page < 0 || page > 255) throw new IllegalArgumentException("Invalid Unicode page");
        return IntStream.range(0, 16).mapToObj(row -> {
            char[] chars = new char[16];
            for (int i = 0; i < chars.length; i++) chars[i] = (char) (page * 256 + row * 16 + i);
            return new String(chars);
        }).toList();
    }

    /** Measure ink from the left edge of an atlas cell using the supplied ARGB pixel reader. */
    public static int inkWidth(IntBinaryOperator pixels, int x, int y, int width, int height) {
        for (int column = width - 1; column >= 0; column--) {
            for (int row = 0; row < height; row++) {
                if (pixels.applyAsInt(x + column, y + row) >>> 24 != 0) return column + 1;
            }
        }
        return 0;
    }

    public static OptionalInt glyphPage(String path) {
        var match = GLYPH.matcher(path);
        return match.matches() ? OptionalInt.of(Integer.parseInt(match.group(1), 16)) : OptionalInt.empty();
    }

    public static BitmapFont read(JsonObject layout) {
        var input = JsonInput.root(layout);
        return new BitmapFont(input.get("ascii_extended", JsonCodecs.BOOLEAN, false),
                input.get("ascii_character_height", JsonCodecs.INT, null),
                input.get("ascii_character_y_offset", JsonCodecs.INT, null));
    }
}
