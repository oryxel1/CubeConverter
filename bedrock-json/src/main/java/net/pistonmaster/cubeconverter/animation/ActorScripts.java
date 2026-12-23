package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolve legacy direct controllers and modern weighted animation aliases in playback order. */
public record ActorScripts(Map<String, String> aliases, List<Root> roots, BedrockActorData.Scripts scripts,
                           boolean explicitScale) {
    public record Root(String name, String weight, boolean direct) {}

    public ActorScripts {
        aliases = Map.copyOf(aliases);
        roots = List.copyOf(roots);
    }

    public static ActorScripts read(JsonObject description, Map<String, String> overrides) {
        var aliases = new LinkedHashMap<String, String>();
        if (description.has("animations")) description.getAsJsonObject("animations").entrySet()
                .forEach(entry -> aliases.put(entry.getKey(), entry.getValue().getAsString()));
        aliases.putAll(overrides);
        var roots = new ArrayList<Root>();
        for (var controller : BedrockActorData.AnimationController.parse(description.getAsJsonArray("animation_controllers")))
            roots.add(new Root(controller.identifier(), "", true));
        var authored = description.getAsJsonObject("scripts");
        var scripts = authored == null ? BedrockActorData.Scripts.EMPTY : BedrockActorData.Scripts.parse(authored);
        for (var animation : scripts.animates())
            roots.add(new Root(animation.name(), animation.expression(), false));
        return new ActorScripts(aliases, roots, scripts, authored != null && authored.has("scale"));
    }
}
