package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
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
            assertThrows(IllegalArgumentException.class, () -> ItemExporter.exportItem(
                    Map.of(), model(), ItemExportOptions.MODERN, new ModelFit(24, below, 64)));
        }
    }

    @Test void limitsEachSideIndependentlyAndPreservesTheInput() {
        var geometry = model();
        var type = ItemExportOptions.MODERN;
        assertEquals(2, ItemExporter.exportItem(Map.of(), geometry, type).scale(), 1e-5);
        assertEquals(4, ItemExporter.exportItem(Map.of(), geometry, type, new ModelFit(24, 8, 64)).scale(), 1e-5);
        assertEquals(1, ItemExporter.exportItem(Map.of(), geometry, type, ModelFit.UNBOUNDED).scale());
        assertThrows(IllegalArgumentException.class, () -> new ModelFit(1, Float.NaN, 1));
    }
}
