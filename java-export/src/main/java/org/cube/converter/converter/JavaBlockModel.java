package org.cube.converter.converter;

import com.google.gson.JsonObject;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.geometry.ModelFit;
import org.cube.converter.util.element.Direction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Preserve the source bone and material bindings of each emitted element. */
public record JavaBlockModel(JsonObject model, List<Source> sources) {
    public record Source(String bone, int cube, Map<Direction, String> materials) {}

    public static JavaBlockModel export(ExportGeometry geometry, Map<Direction, String> textures,
                                        Map<String, String> materials) {
        var names = new HashSet<String>();
        for (var bone : geometry.getParents())
            if (!names.add(bone.getName())) throw new IllegalArgumentException("Duplicate geometry bone");

        var converted = ItemExporter.geometryToItemModel(textures, geometry, RotationType.POST_1_21_11,
                ModelFit.UNBOUNDED);
        converted.getMaterialTextures().putAll(materials);
        var model = converted.compile();
        model.remove("groups");
        model.remove("display");
        var elements = model.getAsJsonArray("elements");
        var sources = new ArrayList<Source>();
        for (var bone : converted.getParents()) {
            for (var entry : bone.getCubes().entrySet()) {
                var uv = entry.getValue().getUvMap();
                if (uv.getUvMap().values().stream().noneMatch(Objects::nonNull)) continue;
                var element = elements.get(sources.size()).getAsJsonObject();
                element.remove("name");
                var faces = element.getAsJsonObject("faces");
                var bindings = new EnumMap<Direction, String>(Direction.class);
                uv.getMaterialInstances().forEach((side, material) -> {
                    if (faces.has(side.name().toLowerCase(Locale.ROOT))) bindings.put(side, material);
                });
                sources.add(new Source(bone.getName(), entry.getKey(), Map.copyOf(bindings)));
            }
        }
        return new JavaBlockModel(model, List.copyOf(sources));
    }
}
