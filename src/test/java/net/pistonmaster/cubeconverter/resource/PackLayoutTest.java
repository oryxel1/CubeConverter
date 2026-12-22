package net.pistonmaster.cubeconverter.resource;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PackLayoutTest {
    @Test void wrappedArchivesRequireOneUnambiguousManifestUnlessTheRootWins() {
        var path = PackLayout.normalize("pack\\inner//pack_manifest.json");
        assertEquals("pack/inner/pack_manifest.json", PackLayout.manifest(List.of(path)));
        assertThrows(IllegalArgumentException.class, () -> PackLayout.manifest(List.of(path, "other/manifest.json")));
        assertEquals("manifest.json", PackLayout.manifest(List.of(path, "manifest.json")));
    }

    @Test void selectedVariantOverridesOnlyItsOwnPaths() {
        var pack = new PackLayout("winter");
        var files = Map.of("a", "base", "b", "shared", "subpacks/winter/a", "snow", "subpacks/summer/c", "sun");
        assertEquals(Map.of("a", "subpacks/winter/a", "b", "b"), pack.files(files.keySet()));
        assertEquals("snow", pack.get("a", files::get));
        assertEquals("shared", pack.get("b", files::get));
        assertNull(pack.get("subpacks/summer/c", files::get));
        assertEquals("base", new PackLayout("").get("a", files::get));
    }

    @Test void explicitBindingsFollowDefinitionOrderAndReevaluateConditions() {
        var items = new LinkedHashMap<String, Map<String, String>>();
        items.put("sword", Map.of());
        items.put("first", Map.of("sword", "a"));
        items.put("second", Map.of("sword", "b"));
        var index = new AttachableIndex<>(items, bindings -> bindings);
        assertSame(items.get("second"), index.select("sword", key -> true));
        assertSame(items.get("first"), index.select("sword", "a"::equals));
        assertSame(items.get("sword"), index.select("sword", key -> false));
        assertNull(index.select("first", key -> true));
    }
}
