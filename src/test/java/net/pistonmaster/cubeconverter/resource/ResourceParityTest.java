package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionReader;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.MoLangParser;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.particle.ParticleComponents;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ResourceParityTest {
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    private static PackResources.Layer layer(Map<String, byte[]> files) {
        return new PackResources.Layer("test", PackFiles.of(files));
    }

    @Test void versionedParticleExpressionsSurviveMotionAndFlipbookDecoding() {
        var components = new ParticleComponents(PackJson.object("""
                {"minecraft:particle_motion_dynamic":{"linear_acceleration":[true,{"expression":"v.wind","version":12},false]},
                 "minecraft:particle_appearance_billboard":{"size":[1,1],"uv":{"flipbook":{
                   "base_UV":[{"expression":"v.x","version":12},0],"max_frame":{"expression":"4","version":12}}}}}
                """));
        var wind = new Expression.Script("v.wind", 12);
        assertEquals(List.of(new Expression.Constant(1), wind, new Expression.Constant(0)), components.dynamic().acceleration());
        assertEquals(PackJson.object("{\"expression\":\"v.wind\",\"version\":12}"), ExpressionReader.MOLANG.encode(wind));
        var flipbook = components.billboard().flipbook();
        assertEquals("v.x", flipbook.base().get(0).script());
        assertEquals(12, flipbook.maxFrame().version());
        assertEquals("4", flipbook.maxFrame().script());
        assertThrows(CodecException.class, () -> ExpressionReader.MOLANG.decode(
                PackJson.object("{\"expression\":\"1\",\"version\":32768}")));
    }

    @Test void sourcePackControlsConditionalAndLogicalPrecedence() throws IOException {
        var pack = layer(Map.of("manifest.json", bytes("{\"header\":{\"min_engine_version\":[1,18,0]}}")));
        var legacy = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack(pack.minimumEngineVersion()));
        var intermediate = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack("1.18.10"));
        var modern = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack("1.18.20"));
        var scope = Scope.standard();
        String nested = "1 ? 2 : 3 ? 4 : 5";
        assertEquals(4, legacy.eval(scope, nested).getAsNumber());
        assertEquals(2, intermediate.eval(scope, nested).getAsNumber());
        assertEquals(0, intermediate.eval(scope, "0 && 1 || 1").getAsNumber());
        assertEquals(1, modern.eval(scope, "0 && 1 || 1").getAsNumber());
        legacy.runPreAnimation(scope, List.of("v.result = " + nested + ";"));
        assertEquals(4, modern.eval(scope, "v.result").getAsNumber());
    }

    @Test void materialImagesStayWithTheirDefiningPack() {
        var errors = new ArrayList<PackResources.Problem>();
        var lower = layer(Map.of("textures/a.texture_set.json", bytes("""
                {"minecraft:texture_set":{"color":"a","metalness_emissive_roughness":"#ff0080"}}
                """), "textures/a.png", new byte[]{1}));
        var upper = layer(Map.of("textures/a.tga", new byte[]{2}));
        var resources = new PackResources(List.of(lower, upper), "1.26.70", errors::add);
        var set = resources.textureSet("textures/a");
        assertArrayEquals(new byte[]{1}, set.texture((TextureSet.Image) set.definition().color()).bytes());
        assertEquals(new TextureSet.Uniform(List.of(255, 0, 128)), set.definition().metalnessEmissiveRoughness());
        assertTrue(errors.isEmpty());
        var incomplete = layer(Map.of("textures/a.texture_set.json", bytes("{\"minecraft:texture_set\":{\"color\":\"a\"}}")));
        resources = new PackResources(List.of(lower, incomplete), "1.26.70", errors::add);
        assertNotNull(resources.textureSets().get("textures/a"));
        assertNull(resources.textureSet("textures/a"));
        assertEquals(1, errors.size());
        assertThrows(CodecException.class, () -> TextureSet.read(PackJson.object("""
                {"minecraft:texture_set":{"color":"a","normal":"n","heightmap":"h"}}
                """)));
    }

    @Test void resolvesBiomeReferencesAndKeepsOrderedTimeKeys() {
        var resources = new PackResources(List.of(layer(Map.of(
                "lighting/desert.json", bytes("""
                {"minecraft:lighting_settings":{"description":{"identifier":"test:desert"},
                 "directional_lights":{"orbital":{"sun":{"illuminance":{"1":5,"0":2}}}}}}
                """),
                "sounds/music_definitions.json", bytes("""
                {"desert":{"event_name":"music.desert","min_delay":30,"max_delay":60}}
                """)))), "1.26.70", error -> fail(error.cause()));
        var biome = new ClientBiome("test:sand", PackJson.object("""
                {"minecraft:lighting_identifier":{"lighting_identifier":"test:desert"},
                 "minecraft:grass_appearance":{"color":[255,128,0]},
                 "minecraft:biome_music":{"music_definition":"desert"},
                 "minecraft:ambient_sounds":{"underwater_addition":{"asset":"water","chance":0.1}}}
                """));
        assertEquals(0xff8000, biome.grass().color().rgb());
        assertEquals("water", biome.ambience(true).addition().asset());
        assertEquals("music.desert", resources.musicDefinitions().get(biome.music().definition()).eventName());
        assertEquals(2F, resources.environment(biome).lighting().sun().illuminance().keys().firstEntry().getValue());
    }

    @Test void legacySubpacksDefaultToTheLastDeclaredFolder() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"format_version":2,"subpacks":[{"folder_name":"first","memory_tier":1},
                                                {"folder_name":"last","memory_tier":0}]}
                """));
        assertEquals("last", doc.preferredSubpack(5).folder());
    }

    @Test void serverSelectionOverridesAutomaticSubpacksAndLegacyTiersTakePrecedence() {
        var files = PackFiles.of(Map.of("manifest.json", """
                {"format_version":2,"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                 "subpacks":[{"folder_name":"one","memory_tier":1,"memory_performance_tier":1},
                             {"folder_name":"two","memory_tier":1,"memory_performance_tier":0}]}
                """, "label", "base", "subpacks/one/label", "first", "subpacks/two/label", "second"));
        var pack = BedrockResourcePack.open(files, PackJson::object);
        assertEquals("second", pack.selectForDevice("", 4).get("label"));
        assertEquals("second", pack.selectForDevice("ghost", 4).get("label"));
        assertEquals("first", pack.selectForDevice("one", 4).get("label"));
        assertEquals("base", pack.selectOrBase("").get("label"));
    }

    @Test void automaticSelectionUsesTheHighestSupportedTierUnlessTheServerNamesAFolder() {
        var files = PackFiles.of(Map.of("manifest.json", """
                {"format_version":2,"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                 "subpacks":[{"folder_name":"one","memory_performance_tier":1},
                             {"folder_name":"two","memory_performance_tier":0}]}
                """));
        var pack = BedrockResourcePack.open(files, PackJson::object);
        assertEquals("one", pack.selectForDevice("", 4).selectedSubpack());
        assertEquals("one", pack.selectForDevice("ghost", 4).selectedSubpack());
        assertEquals("two", pack.selectForDevice("two", 4).selectedSubpack());
        assertEquals("two", pack.selectForDevice("", 0).selectedSubpack());
    }

    @Test void performanceTiersDoNotOverwriteLegacyTiers() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"format_version":3,"settings":[{"type":"toggle","name":"demo:enabled","text":"Enable","default":true}],
                 "subpacks":[{"name":"First","folder_name":"first","memory_performance_tier":4},
                             {"name":"HQ","folder_name":"hq","memory_performance_tier":4},
                             {"name":"Low","folder_name":"low","memory_performance_tier":1}]}
                """));
        assertEquals("low", doc.preferredSubpack(3).folder());
        assertEquals("hq", doc.preferredSubpack(5).folder());
        assertNull(doc.preferredSubpack(5).memoryTier());
        assertTrue(((PackManifestReader.Toggle) doc.settings().get(0)).defaultValue());
    }

    @Test void keepsAtlasAndSoundMetadataSeparateFromSampleProperties() {
        var atlas = TextureAtlas.read(PackJson.object("""
                {"texture_name":"atlas.terrain","num_mip_levels":4,"padding":8,
                 "texture_data":{"flowing_lava":{"quad":1,"textures":"textures/blocks/lava_flow"}}}
                """));
        assertEquals(4, atlas.mipLevels());
        assertEquals(8, atlas.padding());
        assertEquals(1, atlas.tiles().get("flowing_lava").quad());
        var sound = SoundDefinition.read(PackJson.object("""
                {"category":"neutral","pitch":0.5,"sounds":[{"name":"example","pitch":1.5}]}
                """));
        assertEquals(.5F, sound.pitch());
        assertEquals(1.5F, sound.samples().get(0).pitch());
    }

    @Test void readsBothOffsetFormsAndDefaultCompanionBoundaries() {
        var components = AtomicEntityComponents.DECODER.decode(PackJson.object("""
                {"minecraft:companion_block_avoidance":{"backup_anchor_offsets":[[1,0,0],{"x":1}]},
                 "minecraft:companion_block_clipping":{}}
                """));
        var anchors = components.avoidance().backupAnchors();
        assertEquals(anchors.get(0), anchors.get(1));
        assertEquals(.5F, components.clipping().hide().margin());
        assertEquals(2F, components.clipping().minHidden());
    }

    @Test void distinguishesAbsentCubeFromInvalidAuthoredIndices() {
        JsonObject doc = PackJson.object("""
                {"minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"up","geometry_part":{"bone":"root"}}]}}
                """);
        assertEquals(-1, BlockCulling.read(doc).rules().get(0).cube());
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        rule.addProperty("condition", "unknown");
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
        rule.addProperty("condition", "same_block_permutation");
        rule.getAsJsonObject("geometry_part").addProperty("cube", -1);
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
    }
}
