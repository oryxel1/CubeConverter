package net.pistonmaster.cubeconverter.parser.bedrock.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockAttachableData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityOptions;
import net.pistonmaster.cubeconverter.util.GsonUtil;

import java.util.List;
import java.util.function.Function;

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
        if (!json.has(identifierName)) return null;
        var description = JsonInput.root(json).field(identifierName).field("description");
        return factory.apply(description.get("identifier", JsonCodecs.TEXT))
                .materials(description.members("materials", JsonCodecs.TEXT))
                .textures(description.members("textures", JsonCodecs.TEXT))
                .geometries(description.members("geometry", JsonCodecs.TEXT))
                .animations(description.members("animations", JsonCodecs.TEXT))
                .controllers(description.get("render_controllers", BedrockActorData.RenderController.DECODER, List.of()))
                .animationControllers(description.get("animation_controllers", BedrockActorData.AnimationController.DECODER, List.of()))
                .scripts(description.get("scripts", in -> BedrockActorData.Scripts.parse(in.object()), BedrockActorData.Scripts.EMPTY))
                .options(BedrockEntityOptions.parse(description.object())).build();
    }
}
