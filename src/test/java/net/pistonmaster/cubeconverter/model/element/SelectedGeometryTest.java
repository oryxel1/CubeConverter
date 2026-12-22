package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.LegacyGeometry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SelectedGeometryTest {
    @Test
    void foldsAsciiNamesWithoutCollapsingDistinctUnicodeBones() {
        var source = JsonParser.parseString("""
                {"geometry.base":{"bones":[{"name":"Ä"},{"name":"ä"}]}}
                """).getAsJsonObject();
        assertEquals(2, LegacyGeometry.resolve(source, "geometry.base", name -> null,
                new LegacyGeometry.Limits(1, 2, 0, 0, 0)).getAsJsonArray("bones").size());
    }

    @Test
    void resolvesOnlyTheRequestedChainAndEnforcesMergedLimits() {
        var source = JsonParser.parseString("""
                {"geometry.unrelated:geometry.missing":{},
                 "geometry.hat:geometry.base":{"custom":7,"bones":[{"name":"Head","cubes":[{}]}]}}
                """).getAsJsonObject();
        var library = JsonParser.parseString("""
                {"geometry.base":{"bones":[{"name":"head","mirror":true,"cubes":[{}]}]}}
                """).getAsJsonObject();
        var model = LegacyGeometry.resolve(source, "geometry.hat", name -> {
            assertEquals("geometry.base", name);
            return library;
        }, new LegacyGeometry.Limits(2, 1, 2, 0, 0));
        assertEquals(7, model.get("custom").getAsInt());
        var cubes = model.getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("cubes");
        assertTrue(cubes.get(0).getAsJsonObject().get("mirror").getAsBoolean());
        assertFalse(library.toString().contains("inflate"));
        assertThrows(IllegalArgumentException.class, () -> LegacyGeometry.resolve(source, "geometry.hat",
                name -> library, new LegacyGeometry.Limits(2, 1, 1, 0, 0)));
    }
}
