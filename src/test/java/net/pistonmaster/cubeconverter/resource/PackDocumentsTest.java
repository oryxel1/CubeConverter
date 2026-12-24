package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.particle.ParticleComponents;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PackDocumentsTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test void skippedSkinEntriesRetainTheirOriginalSlotsAndCapeBasenames() {
        var pack = SkinPack.read(json("""
                {"localization_name":"pack","skins":[false,{"localization_name":"one","cape":"folder/cape.png"}]}
                """), Map.of("skin.pack.one", "First"));
        var skin = pack.skins().get(0);
        assertEquals(1, skin.index());
        assertEquals("First", skin.name());
        assertEquals("cape.png", skin.cape());
    }

    @Test void modulesDoNotBecomePackDependencies() {
        var manifest = new PackManifestReader.Document(json("""
                {"format_version":3,"header":{"name":"pack","uuid":"00000000-0000-0000-0000-000000000001",
                "version":{"major":1,"minor":2,"patch":3,"preRelease":"rc","buildMeta":"4"},"min_engine_version":"1.26.70"},
                "modules":[{"type":"script","language":"javascript","entry":"scripts/main.js",
                  "uuid":"00000000-0000-0000-0000-000000000002","version":"1.0.0"}],
                "dependencies":[{"module_name":"@minecraft/server","version":"2.0.0"}],
                "capabilities":["raytraced"],"metadata":{"generated_with":{"editor":["1.0"]}}}
                """));
        assertTrue(manifest.graph().dependencies().isEmpty());
        assertEquals("1.2.3-rc+4", manifest.graph().id().version());
        assertEquals("scripts/main.js", manifest.modules().get(0).entry());
        assertEquals("@minecraft/server", manifest.scripts().get(0).moduleName());
        assertEquals(List.of("raytraced"), manifest.capabilities());
        assertEquals(List.of("1.0"), manifest.metadata().generatedWith().get("editor"));
        assertEquals("1.26.70", manifest.minimumEngineVersion());
    }

    @Test void soundDefaultsAndSurfacesDoNotMutateThePack() {
        var input = json("""
                {"interactive_sounds":{"entity_sounds":{"defaults":{"pitch":[0.8,1.2],"events":{"step":{"default":"walk"}}},
                  "entities":{"horse":{"volume":0.4,"events":{"step":{"wood":{"sound":"clop","volume":0.7},"ice":""}}}}}},
                 "individual_named_sounds":{"sounds":{"rain":"weather.rain"}}}
                """);
        var before = input.deepCopy();
        var sounds = SoundEvents.read(input);
        var step = sounds.interactive().entities().get("horse").get("step");
        assertEquals("walk", step.select("stone").name());
        assertEquals(.4F, step.select("stone").volume().min());
        assertEquals(.7F, step.select("wood").volume().max());
        assertEquals(.8F, step.select("wood").pitch().min());
        assertEquals("", step.select("ice").name());
        assertEquals("weather.rain", sounds.named().get("rain").name());
        assertEquals(before, input);
    }

    @Test void collisionUsesClientBoundsAndKeepsLongEventLists() {
        var value = json("""
                {"collision_radius":9,"collision_drag":40000,"events":{"event":"bounce","min_speed":0.2}}
                """);
        var single = ParticleComponents.Collision.read(value);
        assertEquals(.5F, single.radius());
        assertEquals(40000, single.drag());
        assertEquals(2, single.events().get(0).minimumSpeed());
        var events = new JsonArray();
        for (int i = 0; i < 300; i++) events.add(json("{\"event\":\"hit\",\"min_speed\":" + i + "}"));
        value.add("events", events);
        assertEquals(299, ParticleComponents.Collision.read(value).events().get(299).minimumSpeed());
    }

    @Test void motionKeepsExpressionsAndRateOrder() {
        var components = new ParticleComponents(json("""
                {"minecraft:emitter_rate_steady":{"spawn_rate":"v.rate","max_particles":2000},
                 "minecraft:emitter_rate_instant":{"num_particles":17},
                 "minecraft:particle_motion_parametric":{"relative_position":[0,"v.height",0]},
                 "minecraft:particle_kill_plane":[0,1,0,-1],"minecraft:particle_expire_if_in_blocks":["water"]}
                """));
        assertEquals(new Expression.Script("v.rate"), components.rates().get(0).spawnRate());
        assertEquals(new Expression.Constant(17), components.rates().get(1).count());
        assertEquals(new Expression.Script("v.height"), components.parametric().position().get(1));
        assertEquals(-1, components.killPlane().d());
        assertEquals(List.of("water"), components.expireInBlocks());
    }

    @Test void incompleteDistanceDoesNotOverrideTheActiveFogColor() {
        var fog = FogSettings.settings(json("""
                {"description":{"identifier":"demo:fog"},"distance":{
                    "air":{"fog_color":"#abcdef","fog_start":0,"fog_end":8,"render_distance_type":"fixed"},
                    "water":{"fog_color":"#abcdef","fog_start":0,"fog_end":8,"render_distance_type":"invalid"},
                    "weather":{"fog_color":"#abcdef","fog_end":8,"render_distance_type":"fixed"},
                    "lava":{"fog_color":"#abcdef","fog_start":0,"render_distance_type":"fixed"},
                    "lava_resistance":{"fog_color":"#abcdef","fog_start":0,"fog_end":8}}}
                """));
        assertEquals(0xabcdef, fog.color("air", 0));
        for (String medium : List.of("water", "weather", "lava", "lava_resistance"))
            assertEquals(0x112233, fog.color(medium, 0x112233));
    }

    @Test void partialFogAndFaceVariantsSurviveParsing() {
        var fog = FogSettings.settings(json("""
                {"description":{"identifier":"demo:fog"},"distance":{"air":{"fog_color":"#abcdef"}},
                 "volumetric":{"density":{"water":{"max_density":0.75}},"media_coefficients":{"air":{"scattering":[1,0,0]}}}}
                """));
        assertNull(fog.distances().get("air").end());
        assertEquals(.75F, fog.density().get("water").maxDensity());
        assertEquals(1, fog.media().get("air").scattering().getAsJsonArray().get(0).getAsInt());
        var block = BlockEntry.read(json("""
                {"format_version":[1,1,0],"demo:log":{"textures":"bark","carried_textures":{"up":"end"},"isotropic":{"up":true}}}
                """)).get("demo:log");
        assertEquals("bark", block.textures().get("*"));
        assertEquals("end", block.carriedTextures().get("up"));
        assertTrue(block.isotropic().get("up"));
    }

    private static JsonObject sample(Path root, String file) throws IOException {
        return json(Files.readString(root.resolve(file)));
    }

    // Point BEDROCK_SAMPLES at a local Mojang/bedrock-samples checkout (v1.21.80.3 or v1.26.70.3).
    @Test @EnabledIfEnvironmentVariable(named = "BEDROCK_SAMPLES", matches = ".+")
    void vanillaDocumentsMatchTheirPublishedSchemas() throws IOException {
        var root = Path.of(System.getenv("BEDROCK_SAMPLES"));
        var pack = root.resolve("resource_pack");
        var schemas = root.resolve("metadata/json_schemas/client");
        var manifest = new PackManifestReader.Document(sample(pack, "manifest.json"));
        assertEquals("resources", manifest.modules().get(0).type());
        boolean legacy = manifest.minimumEngineVersion().equals("1.21.80");
        var collision = sample(schemas, legacy ? "1.21.0/Particle Motion Collision.json"
                : "particles/1.26.70/particle_motion_collision.json");
        var radius = collision.getAsJsonObject("properties").getAsJsonObject("collision_radius");
        for (String bound : List.of("minimum", "maximum")) {
            var input = new JsonObject();
            input.addProperty("collision_radius", bound.equals("minimum") ? -1 : 1);
            assertEquals(radius.get(bound).getAsFloat(), ParticleComponents.Collision.read(input).radius());
        }
        var smoke = ParticleDefinition.read(sample(pack, "particles/campfire_smoke.json")).parsedComponents();
        assertEquals(.25F, smoke.collision().radius());
        assertEquals(3, smoke.dynamic().acceleration().size());
        var biomeDoc = sample(pack, "biomes/plains.client_biome.json");
        var biome = ClientBiome.read(biomeDoc);
        var version = biomeDoc.get("format_version").getAsString();
        var schema = sample(schemas, (legacy ? version + "/biome" : "biome/" + version) + "/Client Biome Components.json");
        assertTrue(schema.getAsJsonObject("properties").keySet().containsAll(biome.components().keySet()));
        var fog = FogSettings.read(sample(pack, "fogs/plains_fog_setting.json"));
        assertEquals(fog.identifier(), biome.fogIdentifier());
        assertEquals(fog.identifier(), ClientBiome.legacy(sample(pack, "biomes_client.json")).get(biome.identifier()).fogIdentifier());
        assertEquals(.01F, fog.distances().get("water").transition().initial().end());
        assertEquals("door_upper", BlockEntry.read(sample(pack, "blocks.json")).get("acacia_door").textures().get("side"));
        var sounds = SoundEvents.read(sample(pack, "sounds.json"));
        assertEquals("mob.horse.wood", sounds.interactive().entities().get("donkey").get("step").select("wood").name());
        assertEquals("dig.stone", sounds.regular().blocks().get("stone").get("break").fallback().name());
    }
}
