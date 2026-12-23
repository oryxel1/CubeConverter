package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceLibraryTest {
    private static JsonObject json(String source) {
        return JsonParser.parseString(source).getAsJsonObject();
    }

    @Test void namedReadersRetainDocumentVersionsAndIgnoreUnselectedBrokenControllers() {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var document = json("""
                {"format_version":"1.18.10","custom":{"entry":{}},
                 "animation_controllers":{"good":{"states":{"idle":{}}},"bad":{"states":{}}}}
                """);
        var version = ResourceLibrary.ResourceSchema.named("custom", in -> in.context().formatVersion());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("actors.json", document))),
                List.of(version));
        document.addProperty("format_version", "1.0.0");
        assertEquals(new FormatVersion(1, 18, 10), library.get(version, "entry").orElseThrow());
        var reader = ResourceLibrary.controllers(new AnimationController.Limits(1, 0, 0, 0));
        assertEquals("idle", library.get(reader, "good").orElseThrow().initial());
        assertEquals("actors.json.states", assertThrows(CodecException.class,
                () -> library.get(reader, "bad")).diagnostic().path());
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

    @Test void mixedSectionsKeepTheirOrderAndVersionWithoutLeakingSiblingModels() {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("multi.json", json("""
                {"format_version":"1.16.0","animations":{"walk":{},"idle":{}},
                 "minecraft:geometry":[{"description":{"identifier":"geometry.a"}},
                                       {"description":{"identifier":"geometry.b"}}],
                 "geometry.c:geometry.a":{}}
                """)))));
        assertEquals(List.of("walk", "idle"), library.names("animations"));
        assertEquals(List.of("geometry.a", "geometry.b", "geometry.c"), library.names("geometry"));
        var model = library.find("geometry", "geometry.b").orElseThrow().value();
        assertEquals(1, model.getAsJsonArray("minecraft:geometry").size());
        assertEquals("1.16.0", model.get("format_version").getAsString());
        assertTrue(library.find("geometry", "geometry.c").orElseThrow().value().has("geometry.c:geometry.a"));
    }

    @Test void brokenSamplesDoNotBlockMetadataOrTheNextEvent() {
        var catalog = ResourceLibrary.SOUND_ENTRIES.decode(json("""
                {"sound_definitions":{"bad":{"category":"ui","sounds":[{"weight":1e30}]},
                 "good":{"sounds":["sounds/bell"]}}}
                """));
        assertEquals("ui", catalog.get(0).category());
        assertThrows(IllegalArgumentException.class, catalog.get(0)::definition);
        assertEquals("sounds/bell", catalog.get(1).definition().samples().get(0).name());
    }
}
