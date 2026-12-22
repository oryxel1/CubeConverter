package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EntityLayersTest {
    @Test void selectsWithinEachPackBeforeReplacingLegacyRoots() {
        var layers = new EntityLayers(new int[]{1, 21, 0});
        var old = JsonParser.parseString("""
            {"description":{"animation_controllers":["old"],"textures":{"a":"base"}}}
            """).getAsJsonObject();
        var next = JsonParser.parseString("""
            {"description":{"min_engine_version":[1,20],"scripts":{"animate":["new"]}}}
            """).getAsJsonObject();
        var future = JsonParser.parseString("""
            {"description":{"min_engine_version":"1.22.0"}}
            """).getAsJsonObject();
        layers.add(List.of(old));
        layers.add(List.of(next, future, old));
        var result = layers.result().getAsJsonObject("description");
        assertFalse(result.has("animation_controllers"));
        assertEquals("base", result.getAsJsonObject("textures").get("a").getAsString());
        assertEquals("new", result.getAsJsonObject("scripts").getAsJsonArray("animate").get(0).getAsString());
        var other = next.deepCopy();
        other.addProperty("extra", true);
        assertThrows(IllegalArgumentException.class, () -> layers.add(List.of(next, other)));
        assertEquals(result, layers.result().getAsJsonObject("description"));
    }
}
