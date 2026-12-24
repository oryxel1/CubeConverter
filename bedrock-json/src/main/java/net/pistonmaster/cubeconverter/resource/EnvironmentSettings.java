package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Collections;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Biome visual settings. Keep authored time keys and leave interpolation to the renderer. */
public final class EnvironmentSettings {
    private EnvironmentSettings() {}

    public record Curve<T>(T constant, NavigableMap<Float, T> keys) {}
    public record Horizon(Curve<Float> min, Curve<Float> start, Curve<Float> mieStart, Curve<Float> max) {}
    public record Atmosphere(Horizon horizon, Curve<Float> rayleigh, Curve<Float> sunMie, Curve<Float> moonMie,
                             Curve<Float> sunGlare, Curve<Integer> zenithColor, Curve<Integer> horizonColor) {}
    public record Light(Curve<Integer> color, Curve<Float> illuminance) {}
    public record Lighting(Light ambient, Light sun, Light moon, Light flash, Float orbitalOffsetDegrees,
                           Curve<Float> skyIntensity, Curve<Float> emissiveDesaturation) {}
    public record Caustics(Boolean enabled, Float frameLength, Float scale, Float power) {}
    public record Waves(Boolean enabled, Float frequency, Integer octaves, Float depth, Float speed, Float shape,
                        Float pull, Float mix, Float frequencyScaling, Float speedScaling) {}
    public record Water(Float chlorophyll, Float suspendedSediment, Float cdom, Caustics caustics, Waves waves) {}
    public record Grade(List<Float> contrast, List<Float> gain, List<Float> gamma, List<Float> offset, List<Float> saturation) {}
    public record Temperature(Boolean enabled, String type, Float temperature) {}
    public record ColorGrading(Grade shadows, Grade midtones, Grade highlights, Temperature temperature,
                               String toneMapping) {}

    private static <T> JsonDecoder<Curve<T>> curve(JsonDecoder<T> value) {
        return in -> {
            if (!(in.value() instanceof JsonObject object))
                return new Curve<>(value.decode(in), Collections.emptyNavigableMap());
            var keys = new TreeMap<Float, T>();
            for (String key : object.keySet()) {
                float time;
                try {
                    time = Float.parseFloat(key);
                } catch (NumberFormatException invalid) {
                    throw in.field(key).expected("numeric time");
                }
                if (!Float.isFinite(time)) throw in.field(key).expected("finite time");
                keys.put(time, value.decode(in.field(key)));
            }
            return new Curve<>(null, Collections.unmodifiableNavigableMap(keys));
        };
    }

    private static final JsonDecoder<Curve<Float>> NUMBER_CURVE = curve(FLOAT);
    private static final JsonDecoder<Curve<Integer>> COLOR_CURVE = curve(BedrockCodecs.COLOR_255.map(BedrockCodecs.Color::rgb));
    private static final JsonDecoder<Light> LIGHT = in ->
            new Light(in.get("color", COLOR_CURVE, null), in.get("illuminance", NUMBER_CURVE, null));
    private static final JsonDecoder<List<Float>> RGB = FLOAT.listOfSize(3);
    private static final JsonDecoder<Grade> GRADE = in -> new Grade(in.get("contrast", RGB, null),
            in.get("gain", RGB, null), in.get("gamma", RGB, null), in.get("offset", RGB, null),
            in.get("saturation", RGB, null));

    private static <T> ResourceIndex.Type<T> settings(String folder, String name, JsonDecoder<T> decoder) {
        String section = "minecraft:" + name + "_settings";
        return ResourceIndex.Type.described(folder + "/", section, decoder.required(section));
    }

    public static final ResourceIndex.Type<Atmosphere> ATMOSPHERE = settings("atmospherics", "atmosphere", in -> {
        var stops = in.objectOrEmpty("horizon_blend_stops");
        return new Atmosphere(new Horizon(number(stops, "min"), number(stops, "start"), number(stops, "mie_start"),
                number(stops, "max")), number(in, "rayleigh_strength"), number(in, "sun_mie_strength"),
                number(in, "moon_mie_strength"), number(in, "sun_glare_shape"),
                in.get("sky_zenith_color", COLOR_CURVE, null), in.get("sky_horizon_color", COLOR_CURVE, null));
    });

    private static Curve<Float> number(JsonInput in, String key) { return in.get(key, NUMBER_CURVE, null); }

    public static final ResourceIndex.Type<Lighting> LIGHTING = settings("lighting", "lighting", in -> {
        var directional = in.objectOrEmpty("directional_lights");
        var orbital = directional.has("orbital") ? directional.field("orbital") : directional;
        return new Lighting(in.get("ambient", LIGHT, null), orbital.get("sun", LIGHT, null),
                orbital.get("moon", LIGHT, null), directional.get("flash", LIGHT, null),
                orbital.get("orbital_offset_degrees", FLOAT, null), number(in.objectOrEmpty("sky"), "intensity"),
                number(in.objectOrEmpty("emissive"), "desaturation"));
    });

    public static final ResourceIndex.Type<Water> WATER = settings("water", "water", in -> {
        var particles = in.objectOrEmpty("particle_concentrations");
        var c = in.objectOrEmpty("caustics");
        var w = in.objectOrEmpty("waves");
        return new Water(particles.get("chlorophyll", FLOAT, null), particles.get("suspended_sediment", FLOAT, null),
                particles.get("cdom", FLOAT, null), new Caustics(c.get("enabled", BOOLEAN, null),
                c.get("frame_length", FLOAT, null), c.get("scale", FLOAT, null), c.get("power", FLOAT, null)),
                new Waves(w.get("enabled", BOOLEAN, null), w.get("frequency", FLOAT, null), w.get("octaves", INT, null),
                        w.get("depth", FLOAT, null), w.get("speed", FLOAT, null), w.get("shape", FLOAT, null),
                        w.get("pull", FLOAT, null), w.get("mix", FLOAT, null), w.get("frequency_scaling", FLOAT, null),
                        w.get("speed_scaling", FLOAT, null)));
    });

    public static final ResourceIndex.Type<ColorGrading> COLOR_GRADING = settings("color_grading", "color_grading", in -> {
        var grades = in.objectOrEmpty("color_grading");
        var temp = grades.objectOrEmpty("temperature");
        return new ColorGrading(grades.get("shadows", GRADE, null), grades.get("midtones", GRADE, null),
                grades.get("highlights", GRADE, null), new Temperature(temp.get("enabled", BOOLEAN, null),
                temp.text("type"), temp.get("temperature", FLOAT, null)), in.objectOrEmpty("tone_mapping").text("operator"));
    });
}
