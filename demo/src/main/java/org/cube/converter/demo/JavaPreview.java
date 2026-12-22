package org.cube.converter.demo;

import com.google.gson.JsonObject;
import org.cube.converter.model.element.ItemDisplayTransform;
import org.cube.converter.model.element.Parent;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Position3V;

import java.util.HashSet;
import java.util.Locale;

/** Keep the imported model intact so the reader can preserve face metadata and group ordering on export. */
final class JavaPreview {
    private JavaPreview() {}

    static BedrockGeometryModel geometry(String id, JavaItemModel item, JsonObject source) {
        var result = new BedrockGeometryModel(id, item.getTextureSize());
        var names = new HashSet<String>();
        var elements = source.getAsJsonArray("elements");
        for (var group : item.getParents()) {
            String name = group.getName();
            int suffix = 2;
            while (!names.add(name)) name = group.getName() + "." + suffix++;
            // Java groups are organizational. Element rotations already use model-space pivots.
            var pivot = group.getPivot().clone();
            pivot.setX(-pivot.getX());
            var bone = new Parent(name, pivot, Position3V.zero());
            result.getParents().add(bone);
            group.getCubes().forEach((index, original) -> {
                var cube = original.clone();
                cube.setParent(bone.getName());
                cube.getPivot().setX(-cube.getPivot().getX());
                cube.getRotation().setX(-cube.getRotation().getX());
                cube.getRotation().setY(-cube.getRotation().getY());
                var faces = elements.get(index).getAsJsonObject().getAsJsonObject("faces");
                if (faces == null) return;
                var uv = cube.getUvMap();
                uv.getUvMap().forEach((side, rect) -> {
                    if (rect == null) return;
                    var face = faces.getAsJsonObject(side.name().toLowerCase(Locale.ROOT));
                    if (face != null && face.has("texture")) {
                        String path = resolve(source.getAsJsonObject("textures"), face.get("texture").getAsString());
                        uv.getMaterialInstances().put(side, path);
                    }
                });
                bone.getCubes().put(index, cube);
            });
        }
        item.getDisplay().entrySet().forEach(entry -> result.getItemDisplayTransforms()
                .put(entry.getKey(), ItemDisplayTransform.parse(entry.getValue().getAsJsonObject())));
        return result;
    }

    private static String resolve(JsonObject textures, String value) {
        var seen = new HashSet<String>();
        while (value.startsWith("#") && textures != null && seen.add(value)) {
            String key = value.substring(1);
            if (!textures.has(key)) return key;
            value = textures.get(key).getAsString();
        }
        return value;
    }
}
