package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.io.IOException;

/**
 * An authored particle_effect. Keep component and event payloads intact, including
 * extensions the caller may support. The returned objects share the input tree.
 */
public record ParticleDefinition(String formatVersion, JsonObject description, JsonObject components,
                                 JsonObject curves, JsonObject events) {
    public static final JsonDecoder<ParticleDefinition> DECODER = JsonDecoder.of(input -> {
        var effect = input.field("particle_effect");
        var description = effect.field("description");
        description.get("identifier", JsonCodecs.STRING.validate(name -> !name.isBlank(), "Missing particle identifier"));
        return new ParticleDefinition(input.get("format_version", JsonCodecs.STRING, null), description.object(),
                effect.field("components").object(), effect.get("curves", JsonInput::object, new JsonObject()),
                effect.get("events", JsonInput::object, new JsonObject()));
    });

    public static ParticleDefinition read(JsonObject document) throws IOException {
        try {
            return DECODER.decode(document);
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
    }

    public record Appearance(String texture, String material, ParticleComponents.Tint tint, boolean lighting) {}

    /** Decode rendering only for consumers that need to draw this effect. */
    public Appearance appearance() {
        var render = JsonInput.root(description).field("basic_render_parameters");
        ParticleComponents.Tint tint = JsonInput.root(components).get("minecraft:particle_appearance_tinting",
                input -> input.get("color", ParticleComponents.Tint.DECODER, null), null);
        return new Appearance(render.get("texture", JsonCodecs.STRING), render.get("material", JsonCodecs.STRING),
                tint, components.has("minecraft:particle_appearance_lighting"));
    }

    public ParticleComponents parsedComponents() {
        return new ParticleComponents(components);
    }

    public String identifier() {
        return description.get("identifier").getAsString();
    }
}
