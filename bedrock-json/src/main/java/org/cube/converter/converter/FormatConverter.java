package org.cube.converter.converter;

import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.geometry.ModelFit;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Direction;

import java.util.List;
import java.util.Map;

public class FormatConverter {
    /** Available distances from the model origin, before adding Java's horizontal offset. */
    public record Fitting(float horizontal, float below, float above) {
        public static final Fitting JAVA_ITEM = new Fitting(24, 16, 32);
        public static final Fitting UNBOUNDED = new Fitting(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE);

        public Fitting {
            new ModelFit(horizontal, below, above);
        }
    }

    public static List<JavaItemModel> geometryToMultiItemModel(String texture, BedrockGeometryModel geometry) {
        return ItemExporter.geometryToMultiItemModel(texture, geometry);
    }

    public static JavaItemModel geometryToItemModel(String texture, BedrockGeometryModel geometry, RotationType type) {
        return ItemExporter.geometryToItemModel(texture, geometry, type);
    }

    public static JavaItemModel geometryToItemModel(Map<Direction, String> textures, BedrockGeometryModel geometry,
                                                    RotationType type) {
        return ItemExporter.geometryToItemModel(textures, geometry, type);
    }

    public static JavaItemModel geometryToItemModel(Map<Direction, String> textures, BedrockGeometryModel geometry,
                                                    RotationType type, Fitting fitting) {
        return ItemExporter.geometryToItemModel(textures, geometry, type,
                new ModelFit(fitting.horizontal(), fitting.below(), fitting.above()));
    }

    public static void convertTo1Axis(Cube cube) {
        ItemExporter.convertTo1Axis(cube);
    }
}
