package org.cube.converter.demo;

import com.google.gson.JsonObject;
import org.cube.converter.data.bedrock.BedrockEntityData;
import org.cube.converter.data.bedrock.controller.BedrockRenderController;
import org.cube.converter.data.bedrock.controller.ModelBindings;
import org.cube.converter.data.bedrock.controller.RenderEvaluation;
import org.cube.converter.molang.runtime.Scope;
import org.cube.converter.molang.runtime.value.MutableObjectBinding;
import org.cube.converter.molang.runtime.value.Value;
import org.cube.converter.parser.bedrock.controller.BedrockControllerParser;
import org.cube.converter.resource.ActorMaterials;
import org.cube.converter.resource.BoneMaterials;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Surfaces {
    record Layer(String geometry, List<String> textures, Map<String, String> materials, List<String> hidden,
                 boolean unlit, float light, float[] uv, Map<String, RenderEvaluation.Tint> colors) {}

    private final Map<String, BedrockRenderController> definitions = new HashMap<>();
    private final BedrockEntityData entity;
    private final Viewer viewer;
    private final Scope scope;
    private final ActorMaterials materials = new ActorMaterials();

    Surfaces(Viewer viewer, Scope scope, BedrockEntityData entity, JsonObject resources) {
        this.viewer = viewer;
        this.scope = scope;
        this.entity = entity;
        bind("geometry", entity.getGeometries());
        bind("texture", entity.getTextures());
        bind("material", entity.getMaterials());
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
            String id = entity.getGeometries().get(pair.geometry());
            String path = entity.getTextures().get(pair.texture());
            if (id != null && path != null) result.computeIfAbsent(id, k -> new ArrayList<>()).add(path);
        }
        return result;
    }

    BedrockEntityData entity() { return entity; }

    boolean available() {
        return entity.getControllers().stream().anyMatch(ref -> definitions.containsKey(ref.identifier()));
    }

    Map<String, ActorMaterials.Effective> effective() {
        var result = new HashMap<String, ActorMaterials.Effective>();
        for (String id : entity.getMaterials().values()) {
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
