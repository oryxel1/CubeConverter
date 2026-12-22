package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceLibraryTest {
    private static JsonObject json(String source) {
        return JsonParser.parseString(source).getAsJsonObject();
    }

    @Test void overlaysByFileBeforeResolvingGeometryAndDetachesLookups() {
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1.0.0"), List.of());
        var child = new PackManifest(new PackManifest.Id(new UUID(0, 2), "1.0.0"), List.of(base.id()));
        var low = new ResourceLibrary.Pack(base, Map.of(
                "base.json", json("""
                        {"geometry.base":{"bones":[{"name":"torso"}]}}
                        """),
                "animations.json", json("""
                        {"animations":{"removed":{}}}
                        """)));
        var high = new ResourceLibrary.Pack(child, Map.of(
                "child.json", json("""
                        {"geometry.child:geometry.base":{"bones":[{"name":"head","parent":"torso"}]}}
                        """),
                "animations.json", json("""
                        {"animations":{"new":{"loop":true}}}
                        """)));
        var library = new ResourceLibrary(List.of(high, low));
        assertEquals(2, library.geometry("geometry.child").orElseThrow().bones().size());
        assertTrue(library.find("animations", "removed").isEmpty());
        library.find("animations", "new").orElseThrow().value().remove("loop");
        assertTrue(library.find("animations", "new").orElseThrow().value().has("loop"));
    }
}
