package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.List;
import java.util.Map;

public final class BlockExporter {
    private BlockExporter() {}

    /** One source per emitted element, in JSON order. */
    public record Source(String bone, int cube, Map<Direction, String> materials) {}
    public record Block(JsonObject model, List<Source> sources) {}

    public static Block export(BedrockGeometryModel geometry, Map<Direction, String> textures,
                               Map<String, String> materials) {
        var result = JavaBlockModel.export(geometry, textures, materials);
        return new Block(result.model(), result.sources().stream()
                .map(source -> new Source(source.bone(), source.cube(), source.materials())).toList());
    }
}
