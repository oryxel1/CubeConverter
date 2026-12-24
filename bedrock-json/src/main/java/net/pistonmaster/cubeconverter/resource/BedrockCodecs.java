package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Shared wire representations. Formats opt in to normalization explicitly. */
public final class BedrockCodecs {
    private BedrockCodecs() {}

    public record GeometryKey(String name, String parent) {
        public static GeometryKey parse(String key) {
            if (!key.startsWith("geometry.")) throw new IllegalArgumentException("Expected geometry key");
            int split = key.indexOf(":geometry.");
            return split < 0 ? new GeometryKey(key, null)
                    : new GeometryKey(key.substring(0, split), key.substring(split + 1));
        }

        public String wire() { return parent == null ? name : name + ":" + parent; }
    }

    public static final JsonCodec<GeometryKey> GEOMETRY_KEY = STRING.xmap(GeometryKey::parse, GeometryKey::wire);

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
    public static final int DEFAULT_TEXTURE_SIZE = 64;
    public static final JsonDecoder<Integer> TEXTURE_DIMENSION = JsonDecoder.of(in -> {
        int size = in.value().isJsonNull() ? 0 : in.value().getAsInt();
        return size > 0 ? size : DEFAULT_TEXTURE_SIZE;
    });
    public static final JsonCodec<String> ROTATION_AXIS = STRING.validate(
            axis -> axis.length() == 1 && "xyz".contains(axis), "Expected x, y or z rotation");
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
    /** Biomes and visual settings store byte channels, unlike normalized animation colors. */
    public static final JsonDecoder<Color> COLOR_255 = INT.range(0, 255).listOfSize(3)
            .map(rgb -> new Color(rgb.get(0) / 255F, rgb.get(1) / 255F, rgb.get(2) / 255F))
            .when(JsonArray.class::isInstance, HEX);
    public static final JsonCodec<Color> COLOR = JsonCodec.of(CHANNELS::encode, CHANNELS.when(JsonArray.class::isInstance, HEX));

    static final JsonDecoder<Integer> EXACT_INT = JsonDecoder.of(in -> in.required().getAsBigDecimal().intValueExact());

    /** Entity versions accept one to three decimal components and pad missing components with zero. */
    public static final JsonDecoder<FormatVersion> ENGINE_VERSION = JsonDecoder.of(in -> {
        var parts = in.value() instanceof JsonArray ? TEXT.list(1, 3).decode(in)
                : List.of(TEXT.decode(in).split("\\.", -1));
        if (parts.size() > 3) throw in.expected("up to three version components");
        int[] values = new int[3];
        for (int i = 0; i < parts.size(); i++) {
            if (!parts.get(i).matches("[0-9]{1,9}")) throw in.expected("decimal engine version");
            values[i] = Integer.parseInt(parts.get(i));
        }
        return new FormatVersion(values[0], values[1], values[2]);
    });

    private static final JsonCodec<Integer> PART = INT.nonNegative();
    private static final JsonDecoder<FormatVersion> TRIPLE = PART.listOfSize(3).map(
            parts -> new FormatVersion(parts.get(0), parts.get(1), parts.get(2)));
    private static final JsonDecoder<FormatVersion> COMPONENTS = in ->
            new FormatVersion(in.get("major", PART), in.get("minor", PART), in.get("patch", PART));
    public static final JsonCodec<FormatVersion> FORMAT_VERSION = JsonCodec.of(
            (out, version) -> STRING.encode(out, version.toString()),
            COMPONENTS.when(JsonObject.class::isInstance, TRIPLE.when(JsonArray.class::isInstance, STRING.map(FormatVersion::parse))));

    /** Manifests also accept opaque version strings and suffixes that do not participate in schema selection. */
    public static final JsonDecoder<String> PACK_VERSION = in -> {
        if (in.required().isJsonPrimitive()) return STRING.decode(in);
        String version = FORMAT_VERSION.decode(in).toString();
        if (in.value() instanceof JsonObject) {
            if (in.has("preRelease")) version += "-" + in.text("preRelease");
            if (in.has("buildMeta")) version += "+" + in.text("buildMeta");
        }
        return version;
    };

    public static final JsonDecoder<String> VERSION = PACK_VERSION;
    public static final JsonDecoder<String> MIN_ENGINE_VERSION = PACK_VERSION.when(
            value -> !value.isJsonArray(),
            PART.list().map(parts -> parts.stream().map(String::valueOf).collect(Collectors.joining("."))));

    /** Sound catalogs have their own legacy conversions. Null uses the field's default. */
    public static final JsonDecoder<String> SOUND_STRING = in -> string(in.value());
    public static final JsonDecoder<Float> SOUND_FLOAT = JsonDecoder.of(in -> scalar(in.value()));
    public static final JsonDecoder<Integer> SOUND_INTEGER = JsonDecoder.of(in -> integer(in.value()));
    public static final JsonDecoder<Boolean> SOUND_BOOLEAN = JsonDecoder.of(in -> bool(in.value()));
    public static final Comparator<String> UTF8_ORDER = BedrockCodecs::compareKeys;

    // UTF-8 byte order is Unicode code point order. UTF-16 puts surrogate pairs before U+E000.
    private static int compareKeys(String left, String right) {
        int i = 0;
        while (i < left.length() && i < right.length()) {
            int a = left.codePointAt(i);
            int b = right.codePointAt(i);
            if (a != b) return Integer.compare(a, b);
            i += Character.charCount(a);
        }
        return Integer.compare(left.length(), right.length());
    }

    private static String string(final JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            return "";
        return value.getAsString();
    }

    private static float scalar(JsonElement value) {
        if (value == null || value.isJsonNull()) return 0;
        if (!value.isJsonPrimitive()) return 0;
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? 1 : 0;
        if (!primitive.isNumber()) return 0;
        final float number = primitive.getAsFloat();
        if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite Bedrock sound parameter");
        return number;
    }

    private static int integer(JsonElement value) {
        if (value == null || value.isJsonNull()) return 1;
        if (!value.isJsonPrimitive()) return 0;
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? 1 : 0;
        if (!primitive.isNumber()) return 0;
        final double number = primitive.getAsDouble();
        if (!Double.isFinite(number) || number < Integer.MIN_VALUE || number > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Bedrock sound weight exceeds the limit");
        return (int) number;
    }

    private static boolean bool(JsonElement value) {
        if (value == null || value.isJsonNull()) return false;
        if (value.isJsonArray()) return !value.getAsJsonArray().isEmpty();
        if (value.isJsonObject()) return !value.getAsJsonObject().isEmpty();
        final var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean();
        if (primitive.isNumber()) return primitive.getAsDouble() != 0;
        return !primitive.getAsString().isEmpty();
    }

}
