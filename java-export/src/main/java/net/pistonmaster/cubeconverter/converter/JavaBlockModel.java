package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Preserve the source bone and material bindings of each emitted element. */
public record JavaBlockModel(JsonObject model, List<Source> sources) {
    public record Source(String bone, int cube, Map<Direction, String> materials) {}

    public static JavaBlockModel export(ExportGeometry geometry, Map<Direction, String> textures,
                                        Map<String, String> materials) {
        var names = new HashSet<String>();
        for (var bone : geometry.bones())
            if (!names.add(bone.getName())) throw new IllegalArgumentException("Duplicate geometry bone");

        var converted = ItemExporter.exportItem(textures, geometry, ItemExportOptions.MODERN,
                ModelFit.UNBOUNDED);
        converted.materialTextures().putAll(materials);
        return converted.toBlockModel();
    }
}
