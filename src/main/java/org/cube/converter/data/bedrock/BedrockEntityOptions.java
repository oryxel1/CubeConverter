package org.cube.converter.data.bedrock;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Authored bindings and optional flags. The client decides how to evaluate conditions and defaults. */
public record BedrockEntityOptions(Map<String, String> itemBindings, Map<String, String> soundEffects,
                                   Map<String, String> particleEffects, Map<String, String> particleEmitters,
                                   Boolean enableAttachables, Boolean hideArmor, Boolean heldItemIgnoresLighting,
                                   String queryableGeometry, JsonElement minEngineVersion, SpawnEgg spawnEgg, float heldItemScale) {
    public static final BedrockEntityOptions EMPTY = parse(new JsonObject());

    public BedrockEntityOptions(Map<String, String> itemBindings, Map<String, String> soundEffects,
                                Map<String, String> particleEffects, Map<String, String> particleEmitters,
                                Boolean enableAttachables, Boolean hideArmor, Boolean heldItemIgnoresLighting,
                                String queryableGeometry, JsonElement minEngineVersion, SpawnEgg spawnEgg) {
        this(itemBindings, soundEffects, particleEffects, particleEmitters, enableAttachables, hideArmor,
                heldItemIgnoresLighting, queryableGeometry, minEngineVersion, spawnEgg, 1F);
    }

    public BedrockEntityOptions {
        if (!(heldItemScale > 0) || !Float.isFinite(heldItemScale)) heldItemScale = 1F;
        itemBindings = Collections.unmodifiableMap(new LinkedHashMap<>(itemBindings));
        soundEffects = Map.copyOf(soundEffects);
        particleEffects = Map.copyOf(particleEffects);
        particleEmitters = Map.copyOf(particleEmitters);
        minEngineVersion = minEngineVersion == null ? null : minEngineVersion.deepCopy();
    }

    @Override
    public JsonElement minEngineVersion() {
        return minEngineVersion == null ? null : minEngineVersion.deepCopy();
    }

    public record SpawnEgg(String baseColor, String overlayColor, String texture, Integer textureIndex) {}

    public static BedrockEntityOptions parse(JsonObject description) {
        JsonElement item = description.get("item");
        var bindings = item != null && item.isJsonPrimitive() ? Map.of(item.getAsString(), "") : entries(item);
        SpawnEgg egg = null;
        if (description.get("spawn_egg") instanceof JsonObject fields) {
            egg = new SpawnEgg(value(fields, "base_color"), value(fields, "overlay_color"), value(fields, "texture"),
                    fields.has("texture_index") ? fields.get("texture_index").getAsInt() : null);
        }
        JsonElement scale = description.get("held_item_scale");
        return new BedrockEntityOptions(bindings, entries(description.get("sound_effects")),
                entries(description.get("particle_effects")), entries(description.get("particle_emitters")),
                flag(description, "enable_attachables"), flag(description, "hide_armor"),
                flag(description, "held_item_ignores_lighting"), value(description, "queryable_geometry"),
                description.get("min_engine_version"), egg,
                scale != null && scale.isJsonPrimitive() && scale.getAsJsonPrimitive().isNumber() ? scale.getAsFloat() : 1F);
    }

    static Map<String, String> entries(JsonElement element) {
        Map<String, String> entries = new LinkedHashMap<>();
        if (element instanceof JsonObject object) {
            object.entrySet().forEach(entry -> {
                if (entry.getValue().isJsonPrimitive()) entries.put(entry.getKey(), entry.getValue().getAsString());
            });
        }
        return entries;
    }

    static String value(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : null;
    }

    private static Boolean flag(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsBoolean() : null;
    }
}
