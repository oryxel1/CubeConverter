package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PackViewTest {
    private static final String MANIFEST = """
            {"format_version":2,"header":{"name":"wrapped","uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
             "dependencies":[{"uuid":"00000000-0000-0000-0000-000000000002","version":[2,0,0]}],
             "subpacks":[{"folder_name":"high","name":"High"}]}
            """;

    @Test void rootAndVariantWritesStayLocalAndExportsRemainLive() {
        var files = new HashMap<>(Map.of("manifest.json", MANIFEST, "a", "base"));
        var pack = BedrockResourcePack.open(PackFiles.of(files), text -> JsonParser.parseString(text).getAsJsonObject());
        pack.files().put("a", "decoded");
        assertEquals("base", files.get("a"));
        var view = pack.select("high");
        var export = view.source();
        assertEquals("decoded", view.get("a"));
        view.put("a", "edited");
        assertEquals("edited", export.get("subpacks/high/a"));
        assertFalse(pack.files().contains("subpacks/high/a"));
    }

    @Test void wrappedPackOnlyReadsTheManifestUntilAnAssetIsRequested() {
        var entries = Map.of("dir/pack_manifest.json", MANIFEST, "outside", "ignore",
                "dir/textures/a.png", "base", "dir/textures/n/b.png", "shared",
                "dir/subpacks/high/textures/a.png", "selected", "dir/subpacks/low/other", "hidden");
        var reads = new ArrayList<String>();
        var store = new PackFiles<String>() {
            public String get(String path) { reads.add(path); return entries.get(path); }
            public boolean contains(String path) { return entries.containsKey(path); }
            public List<String> files() { return List.copyOf(entries.keySet()); }
        };
        var pack = BedrockResourcePack.open(store, text -> JsonParser.parseString(text).getAsJsonObject());
        assertEquals("2.0.0", pack.dependencies().get(0).version());
        assertThrows(IllegalArgumentException.class, () -> pack.select("High"));
        var view = pack.select("high");
        assertFalse(view.contains("outside"));
        assertTrue(view.contains("textures/n/b.png"));
        assertEquals(List.of("textures/a.png"), view.shallowFiles("textures/", ".png"));
        assertEquals(Set.of("textures/a.png", "textures/n/b.png"), Set.copyOf(view.files("textures/", ".png")));
        assertEquals(List.of("dir/pack_manifest.json"), reads);
        assertEquals("selected", view.get("textures/a.png"));
        assertEquals("shared", view.get("textures/n/b.png"));
        assertEquals("base", pack.select("").get("textures/a.png"));
    }

    @Test void aMissingManifestRetainsThePackLoadingError() {
        var files = PackFiles.of(Map.of("loose.png", "data"));
        var error = assertThrows(IllegalStateException.class, () -> BedrockResourcePack.open(files, text -> fail()));
        assertEquals("Missing manifest.json", error.getMessage());
    }

    @Test void directoryAliasesCannotEscapeTheView() {
        var view = PackFiles.of(Map.of("dir/subpacks/other/a", 1)).rootedAt("dir/").select("high");
        assertThrows(IllegalArgumentException.class, () -> view.get("../other/a"));
        assertThrows(IllegalArgumentException.class, () -> view.put("./subpacks/other/a", 2));
        assertThrows(IllegalArgumentException.class, () -> view.contains("/other"));
    }

    @Test void physicalExportRetainsSiblingVariantsAndIsolatesChanges() {
        var files = PackFiles.of(Map.of("a", 1, "subpacks/other/a", 2));
        var view = files.select("high/nested");
        assertTrue(view.put("a", 3));
        assertFalse(view.put("b", 4));
        assertEquals(3, view.get("a"));
        assertEquals(1, files.get("a"));
        assertFalse(files.contains("subpacks/high/nested/a"));
        assertEquals(3, view.source().get("subpacks/high/nested/a"));
        assertEquals(2, view.source().get("subpacks/other/a"));
        assertEquals(2, view.select("other").get("a"));
        assertNull(view.get("subpacks/other/a"));
        assertThrows(IllegalArgumentException.class, () -> view.put("subpacks/other/a", 5));
        assertEquals(List.of("a", "b"), view.files().stream().sorted().toList());
    }
}
