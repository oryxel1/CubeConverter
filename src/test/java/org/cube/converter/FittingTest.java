package org.cube.converter;

import org.cube.converter.converter.FormatConverter;
import org.cube.converter.converter.FormatConverter.Fitting;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.parser.bedrock.geometry.BedrockGeometryParser;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class FittingTest {
    static BedrockGeometryModel model() {
        return BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                 "bones":[{"name":"root","cubes":[{"origin":[0,-32,0],"size":[2,96,2],
                  "uv":{"north":{"uv":[0,0],"uv_size":[2,2],"material_instance":"trim"}}}]}]}]}
                """).get(0);
    }

    @Test void rejectsFittingThatWouldInvertOrOverflowTheModelScale() {
        for (float below : new float[]{Float.MIN_VALUE, Float.MIN_NORMAL}) {
            assertThrows(IllegalArgumentException.class, () -> FormatConverter.geometryToItemModel(
                    Map.of(), model(), RotationType.POST_1_21_11, new Fitting(24, below, 64)));
        }
    }

    @Test void limitsEachSideIndependentlyAndPreservesTheInput() {
        var geometry = model();
        var type = RotationType.POST_1_21_11;
        assertEquals(2, FormatConverter.geometryToItemModel(Map.of(), geometry, type).getScale(), 1e-5);
        assertEquals(4, FormatConverter.geometryToItemModel(Map.of(), geometry, type, new Fitting(24, 8, 64)).getScale(), 1e-5);
        assertEquals(1, FormatConverter.geometryToItemModel(Map.of(), geometry, type, Fitting.UNBOUNDED).getScale());
        assertThrows(IllegalArgumentException.class, () -> new Fitting(1, Float.NaN, 1));
    }
}
