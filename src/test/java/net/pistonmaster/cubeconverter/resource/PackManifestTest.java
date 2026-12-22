package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PackManifestTest {
    @Test void resolvesExactPackVersionsBeforeDependentsAndIgnoresScriptModules() {
        var child = PackManifestReader.read(JsonParser.parseString("""
                {"header":{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]},
                "dependencies":[{"module_name":"@minecraft/server","version":"2.0.0"},
                {"uuid":"00000000-0000-0000-0000-000000000001","version":"1.0.0"}]}
                """).getAsJsonObject());
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1.0.0"), List.of());
        assertEquals(List.of(base.id(), child.id()), PackManifest.order(List.of(child, base)));
        var wrong = new PackManifest(new PackManifest.Id(base.id().uuid(), "1.0.1"), List.of());
        assertEquals(List.of(base.id(), child.id(), wrong.id()), PackManifest.order(List.of(child, base, wrong)));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(base, base)));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(child, wrong)));
        var cycle = new PackManifest(base.id(), List.of(child.id()));
        assertThrows(IllegalArgumentException.class, () -> PackManifest.order(List.of(child, cycle)));
    }
}
