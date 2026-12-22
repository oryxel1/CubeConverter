package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.List;
import java.util.regex.Pattern;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Shared wire representations. Formats opt in to normalization explicitly. */
public final class BedrockCodecs {
    private BedrockCodecs() {}

    public record Identifier(String namespace, String name) {
        public Identifier {
            if (namespace.isEmpty() || name.isEmpty() || namespace.contains(":") || name.contains(":"))
                throw new IllegalArgumentException("Expected namespace:name");
        }

        public static Identifier parse(String text) {
            int split = text.indexOf(':');
            return split < 0 ? new Identifier("minecraft", text)
                    : new Identifier(text.substring(0, split), text.substring(split + 1));
        }

        @Override public String toString() { return namespace + ":" + name; }
    }

    /** A pack lookup key, never a filesystem path. */
    public record ResourcePath(String value) {
        public ResourcePath { value = PackLayout.normalize(value); }
    }

    public record Color(float red, float green, float blue) {
        private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");

        public Color {
            if (!(red >= 0 && red <= 1 && green >= 0 && green <= 1 && blue >= 0 && blue <= 1))
                throw new IllegalArgumentException("Expected RGB channels in [0, 1]");
        }

        public int rgb() { return Math.round(red * 255) << 16 | Math.round(green * 255) << 8 | Math.round(blue * 255); }

        public static Color hex(String text) {
            if (!HEX.matcher(text).matches()) throw new IllegalArgumentException("Expected #RRGGBB");
            int rgb = Integer.parseInt(text.substring(1), 16);
            return new Color((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F);
        }
    }

    public static final JsonCodec<Identifier> IDENTIFIER = STRING.xmap(Identifier::parse, Identifier::toString);
    public static final JsonCodec<ResourcePath> RESOURCE_PATH = STRING.xmap(ResourcePath::new, ResourcePath::value);
    public static final JsonCodec<Direction> DIRECTION = JsonCodecs.lowerCaseEnum(Direction.class);
    public static final JsonDecoder<Float> WEIGHT = NUMBER.validate(weight -> weight >= 0, "Negative weight");
    public static final JsonCodec<Float> FLOAT_KEY = STRING.xmap(Float::parseFloat, value -> Float.toString(value))
            .validate(Float::isFinite, "Expected finite numeric key");
    public static final JsonCodec<Float> TIME = FLOAT_KEY.validate(time -> time >= 0, "Negative time");
    public static final JsonCodec<String> INTERPOLATION = STRING.validate(
            mode -> mode.equals("linear") || mode.equals("catmullrom"), "Unknown interpolation");

    private static final JsonCodec<Color> CHANNELS = FLOAT.range(0F, 1F).listOfSize(3).xmap(
            parts -> new Color(parts.get(0), parts.get(1), parts.get(2)),
            color -> List.of(color.red, color.green, color.blue));
    private static final JsonDecoder<Color> HEX = STRING.map(Color::hex);
    public static final JsonCodec<Color> COLOR = JsonCodec.of(CHANNELS::encode, CHANNELS.when(JsonArray.class::isInstance, HEX));

    private static final JsonCodec<Integer> PART = INT.nonNegative();
    private static final JsonDecoder<FormatVersion> TRIPLE = PART.listOfSize(3).map(
            parts -> new FormatVersion(parts.get(0), parts.get(1), parts.get(2)));
    private static final JsonDecoder<FormatVersion> COMPONENTS = in ->
            new FormatVersion(in.get("major", PART), in.get("minor", PART), in.get("patch", PART));
    public static final JsonCodec<FormatVersion> FORMAT_VERSION = JsonCodec.of(
            (out, version) -> STRING.encode(out, version.toString()),
            COMPONENTS.when(JsonObject.class::isInstance, TRIPLE.when(JsonArray.class::isInstance, STRING.map(FormatVersion::parse))));

    /** Manifests also accept opaque version strings and suffixes that do not participate in schema selection. */
    public static final JsonDecoder<String> VERSION = in -> {
        if (in.required().isJsonPrimitive()) return STRING.decode(in);
        String version = FORMAT_VERSION.decode(in).toString();
        if (in.value() instanceof JsonObject) {
            if (in.has("preRelease")) version += "-" + in.text("preRelease");
            if (in.has("buildMeta")) version += "+" + in.text("buildMeta");
        }
        return version;
    };
}
