package net.pistonmaster.cubeconverter.parser.bedrock.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockAttachableData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityOptions;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static net.pistonmaster.cubeconverter.util.GsonUtil.*;

public final class BedrockDataParser {
    private BedrockDataParser() {}

    public static BedrockEntityData parseEntity(final String json) {
        JsonElement element = GsonUtil.getGson().fromJson(json, JsonElement.class);
        return element instanceof JsonObject object ? parseEntity(object) : null;
    }

    public static BedrockAttachableData parseAttachable(final String json) {
        JsonElement element = GsonUtil.getGson().fromJson(json, JsonElement.class);
        return element instanceof JsonObject object ? parseAttachable(object) : null;
    }

    public static BedrockAttachableData parseAttachable(final JsonObject json) {
        return parse(json, "minecraft:attachable", BedrockAttachableData::builder);
    }

    public static BedrockEntityData parseEntity(final JsonObject json) {
        return parse(json, "minecraft:client_entity", BedrockEntityData::builder);
    }

    private static <T extends BedrockActorData> T parse(JsonObject json, String identifierName,
            Function<String, BedrockActorData.ActorBuilder<T>> factory) {
        if (!json.has(identifierName)) {
            return null;
        }

        final JsonObject description = json.getAsJsonObject(identifierName).getAsJsonObject("description");
        final String identifier = description.getAsJsonPrimitive("identifier").getAsString();
        final Map<String, String> materials = objectToMap(description.getAsJsonObject("materials"));
        final Map<String, String> textures = objectToMap(description.getAsJsonObject("textures"));
        final Map<String, String> geometries = objectToMap(description.getAsJsonObject("geometry"));
        final Map<String, String> animations = objectToMap(description.getAsJsonObject("animations"));
        final List<BedrockActorData.RenderController> controllers = BedrockActorData.RenderController.parse(description.getAsJsonArray("render_controllers"));
        final List<BedrockActorData.AnimationController> animationControllers = BedrockActorData.AnimationController.parse(description.getAsJsonArray("animation_controllers"));
        final BedrockActorData.Scripts scripts;
        if (description.has("scripts")) {
            scripts = BedrockActorData.Scripts.parse(description.getAsJsonObject("scripts"));
        } else {
            scripts = BedrockActorData.Scripts.EMPTY;
        }

        final var options = BedrockEntityOptions.parse(description);
        return factory.apply(identifier).scripts(scripts).controllers(controllers)
                .materials(materials).animations(animations).textures(textures).geometries(geometries)
                .animationControllers(animationControllers).options(options).build();
    }
}
