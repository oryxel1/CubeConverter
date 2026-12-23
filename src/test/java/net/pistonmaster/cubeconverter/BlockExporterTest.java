package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlockExporterTest {
    @Test void skippedCubesDoNotShiftMaterialSources() {
        var model = FittingTest.model();
        var cubes = model.bones().get(0).getCubes();
        var first = cubes.values().iterator().next();
        cubes.put(7, first.clone());
        first.getUvMap().getUvMap().clear();
        var block = BlockExporter.export(model, Map.of(), Map.of("trim", "block/gold"));
        assertEquals(1, block.model().getAsJsonArray("elements").size());
        assertEquals(7, block.sources().get(0).cube());
        assertEquals("trim", block.sources().get(0).materials().get(Direction.NORTH));
    }

    @Test void exportsUnscaledBlocksWithStableMaterialSources() {
        var model = FittingTest.model();
        var result = BlockExporter.export(model, Map.of(), Map.of("trim", "block/gold"));
        var element = result.model().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(-32, element.getAsJsonArray("from").get(1).getAsInt());
        assertEquals(64, element.getAsJsonArray("to").get(1).getAsInt());
        assertEquals("#material_trim", element.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
        assertEquals("trim", result.sources().get(0).materials().get(Direction.NORTH));
        assertEquals("root", result.sources().get(0).bone());
        assertFalse(result.model().has("groups"));
        model.bones().add(model.bones().get(0).clone());
        assertThrows(IllegalArgumentException.class, () -> BlockExporter.export(model, Map.of(), Map.of()));
    }
}
