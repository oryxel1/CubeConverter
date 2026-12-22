package org.cube.converter;

import org.cube.converter.converter.BlockExporter;
import org.cube.converter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BlockExporterTest {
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
        model.getParents().add(model.getParents().get(0).clone());
        assertThrows(IllegalArgumentException.class, () -> BlockExporter.export(model, Map.of(), Map.of()));
    }
}
