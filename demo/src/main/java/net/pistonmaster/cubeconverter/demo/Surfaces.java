package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ModelBindings;
import net.pistonmaster.cubeconverter.data.bedrock.controller.RenderEvaluation;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.pistonmaster.cubeconverter.resource.ActorMaterials;
import net.pistonmaster.cubeconverter.resource.BoneMaterials;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Surfaces {
    record Layer(String geometry, List<String> textures, Map<String, String> materials, List<String> hidden,
                 boolean unlit, float light, float[] uv, Map<String, RenderEvaluation.Tint> colors) {}

    private final Map<String, BedrockRenderController> definitions = new HashMap<>();
    private final BedrockActorData entity;
    private final Viewer viewer;
    private final Scope scope;
    private final ActorMaterials materials = new ActorMaterials();

    Surfaces(Viewer viewer, Scope scope, BedrockActorData entity, JsonObject resources) {
        this.viewer = viewer;
        this.scope = scope;
        this.entity = entity;
        bind("geometry", entity.resources().geometries());
        bind("texture", entity.resources().textures());
        bind("material", entity.resources().materials());
        for (var controller : BedrockControllerParser.parse(resources))
            definitions.put(controller.identifier(), controller);
        if (resources.has("materials"))
            for (var doc : resources.getAsJsonArray("materials")) materials.add(doc.getAsJsonObject());
    }

    private void bind(String name, Map<String, ?> values) {
        var binding = new MutableObjectBinding();
        values.forEach((key, value) -> binding.set(key, Value.of(value)));
        scope.set(name, binding);
    }

    Map<String, List<String>> bindings() {
        var result = new HashMap<String, List<String>>();
        for (var pair : ModelBindings.collect(entity, definitions::get)) {
            String id = entity.resources().geometries().get(pair.geometry());
            String path = entity.resources().textures().get(pair.texture());
            if (id != null && path != null) result.computeIfAbsent(id, k -> new ArrayList<>()).add(path);
        }
        return result;
    }

    BedrockActorData entity() { return entity; }

    boolean available() {
        return entity.controllers().stream().anyMatch(ref -> definitions.containsKey(ref.identifier()));
    }

    Map<String, ActorMaterials.Effective> effective() {
        var result = new HashMap<String, ActorMaterials.Effective>();
        for (String id : entity.resources().materials().values()) {
            var resolved = materials.resolve(id);
            if (resolved != null) result.put(id, resolved);
        }
        return result;
    }

    List<Layer> evaluate() {
        var result = new ArrayList<Layer>();
        for (var layer : RenderEvaluation.layers(entity, definitions, viewer::name,
                arrays -> bind("array", arrays), viewer::number)) {
            var surface = layer.surface();
            String geometry = surface.selection().geometry();
            var bones = viewer.boneNames(geometry);
            var assignments = new HashMap<String, String>();
            BoneMaterials.partition(bones, surface.selection().materials()).forEach((id, names) ->
                    names.forEach(name -> assignments.put(name, id)));
            var hidden = bones.stream().filter(name -> !layer.visible(name, true)).toList();
            result.add(new Layer(geometry, surface.textures(), assignments, hidden, layer.controller().ignoreLighting(),
                    surface.light(), new float[]{surface.offsetU(), surface.offsetV(), surface.scaleU(), surface.scaleV()},
                    layer.colors()));
        }
        return result;
    }
}
