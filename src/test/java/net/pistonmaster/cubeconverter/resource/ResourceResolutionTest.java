package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.RenderVisibility;
import net.pistonmaster.cubeconverter.parser.bedrock.data.BedrockDataParser;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.LegacyGeometry;
import net.pistonmaster.cubeconverter.render.RenderArrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceResolutionTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    private static ResourceLibrary library(Map<String, JsonObject> files) {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1.0.0"), List.of());
        return new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, files)));
    }

    @Test void followsItemAndBlockTextureAliases() {
        var library = library(Map.of(
                "items/tool.json", json("""
                    {"minecraft:item":{"description":{"identifier":"demo:tool"},"components":{
                      "minecraft:icon":{"textures":{"default":"tool","dyed":"red"}},
                      "minecraft:display_name":{"value":"item.tool"},"minecraft:hand_equipped":true,
                      "minecraft:use_modifiers":{"use_duration":2},"minecraft:cooldown":{"category":"tools","duration":3}}}}
                    """),
                "textures/item_texture.json", json("""
                    {"texture_data":{"tool":{"textures":"items/tool"},"red":{"textures":"items/red"}}}
                    """),
                "blocks.json", json("""
                    {"demo:box":{"textures":{"side":"wood","up":"lid"}}}
                    """),
                "textures/terrain_texture.json", json("""
                    {"texture_data":{"wood":{"textures":"blocks/wood"}}}
                    """)));
        var item = library.item("demo:tool").orElseThrow();
        assertTrue(item.handEquipped());
        assertEquals("item.tool", item.displayName());
        assertEquals(new ClientItem.UseModifiers(1, true, 2F), item.useModifiers());
        assertEquals(new ClientItem.Cooldown("tools", 3), item.cooldown());
        assertEquals("items/red", library.itemIcon("demo:tool", "dyed").orElseThrow().choices(0).get(0).path());
        assertEquals("blocks/wood", library.blockTexture("demo:box", "north").orElseThrow().choices(0).get(0).path());
        assertTrue(library.blockTexture("demo:box", "up").isEmpty());
    }

    @Test void resolvesNamedSoundsAndCarriesPositionalStateInMemberOrder() {
        var library = library(Map.of("sounds.json", json("""
                {"individual_named_sounds":{"sounds":{"click":{"sound":"demo"}}}}
                """), "sounds/sound_definitions.json", json("""
                {"demo":{"category":"UI","__use_legacy_max_distance":true,
                  "sounds":{"\uD800\uDC00":"second","\uE000":{"name":"first","is3D":true,"stream":true,
                    "allow_concurrent_streaming":false,"interruptible":false}}}}
                """)));
        var sound = library.namedSound("click").orElseThrow();
        assertTrue(sound.legacyMaxDistance());
        assertEquals(new SoundDefinition.Sample("first", 1, 1, 1, true, true, false, false), sound.samples().get(0));
        assertTrue(sound.select(bound -> 1).positional());
    }

    @Test void preservesSkinIndicesAndUsesLanguageKeysAndCapeBasenames() {
        var language = LanguageFile.parse(("\ufeffskinpack.Demo=Demo Pack\ninvalid\nskin.Demo.One=Alex\t## note\n")
                .getBytes(StandardCharsets.UTF_8));
        assertEquals(1, language.missingSeparators().size());
        var pack = library(Map.of("skins.json", json("""
                {"localization_name":"Demo","skins":[null,{"localization_name":"One","texture":"skin.png",
                 "geometry":"geometry.humanoid.customSlim","cape":"folder/cape.png"}]}
                """))).skins(language.translations()).orElseThrow();
        assertEquals("Demo Pack", pack.name());
        var skin = pack.skins().get(0);
        assertEquals(1, skin.index());
        assertEquals("Alex", skin.name());
        assertEquals("cape.png", skin.cape());
        assertTrue(skin.slim());
    }

    @Test void resolvesDeepSkinInheritanceAndKeepsExplicitCubeOverrides() {
        var document = new JsonObject();
        for (int i = 0; i < 128; i++) document.add("geometry." + i + ":geometry." + (i + 1), new JsonObject());
        document.add("geometry.128", json("""
                {"bones":[{"name":"Head","mirror":true,"inflate":2,"cubes":[{"mirror":false}]}]}
                """));
        var model = LegacyGeometry.resolveSkin(document, "geometry.0", name -> null);
        var cube = model.getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("cubes").get(0).getAsJsonObject();
        assertFalse(cube.get("mirror").getAsBoolean());
        assertEquals(2, cube.get("inflate").getAsInt());
        document.remove("geometry.128");
        document.add("geometry.128:geometry.0", new JsonObject());
        assertThrows(IllegalArgumentException.class, () -> LegacyGeometry.resolveSkin(document, "geometry.0", name -> null));
    }

    @Test void followsDeepArrayAliasesAndRejectsCycles() {
        var arrays = new LinkedHashMap<String, List<String>>();
        for (int i = 0; i < 128; i++) arrays.put("a" + i, List.of("Array.A" + (i + 1)));
        arrays.put("a128", List.of("geometry.body"));
        assertArrayEquals(new String[]{"geometry.body"}, RenderArrays.resolve(arrays, value -> value).get("a0"));
        arrays.put("a128", List.of("array.a0"));
        assertThrows(IllegalArgumentException.class, () -> RenderArrays.resolve(arrays, value -> value));
    }

    @Test void keepsOverlaysSeparateAndSkipsDisabledControllers() {
        var actor = json("""
                {"geometry":{"default":"body"},"render_controllers":["main",{"disabled":false},"effect"]}
                """);
        var visibility = RenderVisibility.read(actor, name -> name.equals("main") ? json("""
                {"geometry":"pick","arrays":{"geometries":{"Array.parts":["body"]}},"part_visibility":[{"arm":false}]}
                """) : json("""
                {"geometry":"overlay","part_visibility":[{"*":false}]}
                """), source -> source, pattern -> pattern);
        var layers = visibility.sample(new RenderVisibility.Scope<>() {
            Map<String, ?> arrays;
            public void bind(String name, Map<String, ?> values) { if (name.equals("array")) arrays = values; }
            public boolean test(String program) { return !program.equals("0"); }
            public String value(String program) {
                return program.equals("pick") ? ((String[]) arrays.get("parts"))[0] : program;
            }
        }, true);
        assertEquals(List.of(new RenderVisibility.Layer<>("main", "body", true, List.of(new RenderVisibility.Part<>("arm", false))),
                new RenderVisibility.Layer<>("effect", "overlay", false, List.of())), layers);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "BEDROCK_SAMPLES", matches = ".+")
    void resolvesVanillaActorSoundAndItemResources() throws IOException {
        var pack = Path.of(System.getenv("BEDROCK_SAMPLES"), "resource_pack");
        var files = new HashMap<String, JsonObject>();
        for (String file : List.of("entity/creeper.entity.json", "render_controllers/creeper.render_controllers.json",
                "models/entity/creeper.geo.json", "biomes/plains.client_biome.json", "fogs/plains_fog_setting.json",
                "textures/item_texture.json", "sounds/sound_definitions.json"))
            files.put(file, json(Files.readString(pack.resolve(file))));
        files.put("items/apple.json", json("""
                {"minecraft:item":{"description":{"identifier":"minecraft:apple"},"components":{"minecraft:icon":"apple"}}}
                """));
        var library = library(files);
        var plains = ClientBiome.read(files.get("biomes/plains.client_biome.json"));
        assertEquals(.01F, library.biomeFog(plains.identifier()).orElseThrow().distances().get("water").transition().initial().end());
        assertFalse(library.actorGeometry("minecraft:creeper", "default").orElseThrow().bones().isEmpty());
        assertFalse(library.actorVisibility("minecraft:creeper", source -> source, pattern -> pattern).orElseThrow().isEmpty());
        assertFalse(library.sound("dig.stone").orElseThrow().samples().isEmpty());
        assertEquals("textures/items/apple", library.itemIcon("minecraft:apple", "default").orElseThrow().choices(0).get(0).path());
        var language = LanguageFile.parse(Files.readAllBytes(pack.resolve("texts/en_US.lang")));
        assertEquals("Apple", language.translations().get("item.apple.name"));
    }

    @Test void soundDefaultsSurviveIgnoredSamplesAndDoNotLeakIntoAnotherDefinition() {
        var first = SoundDefinition.read(json("""
                {"category":"ui","sounds":[{"name":"a","is3D":true,"volume":null,"weight":false},
                3,null,{"name":"b","is3D":null,"pitch":true},"c"]}
                """));
        assertEquals(3, first.samples().size());
        assertEquals(0, first.samples().get(0).weight());
        assertEquals(1F, first.samples().get(0).volume());
        assertTrue(first.samples().stream().allMatch(SoundDefinition.Sample::positional));
        assertEquals(1F, first.samples().get(1).pitch());
        var second = SoundDefinition.read(json("""
                {"category":"ui","sounds":["next"]}
                """));
        assertFalse(second.samples().get(0).positional());
    }

    @Test void visibilityCompilesOnlyReferencedGeometryAndMasksInDeclarationOrder() {
        var description = RenderVisibility.DESCRIPTION.decode(json("""
                {"render_controllers":["missing",{"controller.render.test":true}]}
                """));
        var definition = BedrockControllerParser.VISIBILITY_FIELDS.decode(json("""
                {"geometry":"geometry.default","materials":false,"part_visibility":[{"arm":false},{"*":null}]}
                """));
        var visibility = RenderVisibility.compile(description, name -> name.equals("missing") ? null : definition,
                source -> source, name -> name);
        var layers = visibility.sample(new RenderVisibility.Scope<>() {
            public void bind(String name, Map<String, ?> values) {}
            public boolean test(String program) { return program.equals("1"); }
            public String value(String program) { return program; }
        }, true);
        assertEquals(List.of(new RenderVisibility.Layer<>("controller.render.test", "geometry.default", true,
                List.of(new RenderVisibility.Part<>("arm", false), new RenderVisibility.Part<>("*", true)))), layers);
    }

    @Test void actorBindingsAcceptMultipleNamesButVisibilityRequiresOnePerReference() {
        var document = json("""
                {"minecraft:client_entity":{"description":{"identifier":"demo:actor",
                 "render_controllers":[{"first":"q.a","second":"q.b"}]}}}
                """);
        assertEquals(2, BedrockDataParser.parseEntity(document).controllers().size());
        var actor = document.getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        assertThrows(IllegalArgumentException.class, () -> RenderVisibility.DESCRIPTION.decode(actor));
    }

    @Test void orderedDocumentsRetainTheWinningControllerVersionAndDistinguishEmptyReferences() {
        var documents = json("""
                {"actors":[],"files":[
                  {"format_version":"1.10.0","animation_controllers":{"walk":{}},"animations":{"idle":{}}},
                  {"format_version":"1.20.0","animation_controllers":{"walk":{"initial_state":"go"}}}]}
                """);
        int[] target = {1, 26, 70};
        assertTrue(ResourceLibrary.resolve(LibraryInput.DECODER.decode(documents), target).clips().containsKey("idle"));
        documents.add("references", JsonParser.parseString("[]"));
        assertTrue(ResourceLibrary.resolve(LibraryInput.DECODER.decode(documents), target).clips().isEmpty());
        documents.getAsJsonArray("references").add("walk");
        var selection = ResourceLibrary.resolve(LibraryInput.DECODER.decode(documents), target);
        assertEquals("1.20.0", selection.versions().get("walk"));
        assertEquals("go", selection.controllers().get("walk").get("initial_state").getAsString());
    }
}
