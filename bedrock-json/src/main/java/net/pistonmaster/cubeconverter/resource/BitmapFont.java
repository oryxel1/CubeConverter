package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.OptionalInt;
import java.util.regex.Pattern;

/** Authored font metadata. The host chooses fallback dimensions, glyph mappings and rendering. */
public record BitmapFont(boolean extended, Integer height, Integer offset) {
    private static final Pattern GLYPH = Pattern.compile("font/glyph_([0-9A-Fa-f]{2})[.]png");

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
