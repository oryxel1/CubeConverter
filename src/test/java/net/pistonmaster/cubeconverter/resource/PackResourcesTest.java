/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ActorRenderContext;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;


import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PackResourcesTest {
    private final List<PackResources.Problem> problems = new ArrayList<>();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @SafeVarargs
    private final PackResources resources(PackFiles<byte[]>... packs) {
        var layers = new ArrayList<PackResources.Layer>();
        for (var pack : packs) layers.add(new PackResources.Layer("layer" + layers.size(), pack));
        return new PackResources(layers, "1.21.0", problems::add);
    }

    @Test
    void resolvesReplacementItemsWithoutChangingOtherSessions() {
        var pack = resources(PackFiles.of(Map.of("items/base.json", bytes("""
                {"minecraft:item":{"description":{"identifier":"base"},"components":{"minecraft:icon":"old"}}}
                """))));
        var item = new ClientItem("base", Map.of("default", "new", "charged", "spark"), "item.new",
                true, new ClientItem.Cooldown("group", 1), new ClientItem.UseModifiers(0.5F, true, 2F));
        var replaced = pack.itemsWithOverrides(List.of("minecraft:base"), List.of(item));
        assertEquals("spark", replaced.get("minecraft:base").icons().get("charged"));
        assertEquals(2F, replaced.get("minecraft:base").useModifiers().useDuration());
        assertTrue(pack.itemsWithOverrides(List.of("base"), List.of()).isEmpty());
        assertEquals("old", pack.items().get("minecraft:base").icon());
        assertThrows(UnsupportedOperationException.class, replaced::clear);
    }

    @Test
    void exactBytesTakePrecedenceOverCachedLanguageFallbacks() {
        var entries = new LinkedHashMap<String, byte[]>();
        entries.put("name", new byte[]{1});
        var lookup = LanguageTranslations.lookup(key -> entries.get(LanguageFile.decode(key)));
        byte[] key = bytes("NAME");
        lookup.apply(key)[0] = 9;
        entries.get("name")[0] = 2;
        assertArrayEquals(new byte[]{1}, lookup.apply(key));
        entries.put("NAME", new byte[0]);
        assertArrayEquals(new byte[0], lookup.apply(key));
    }

    @Test
    void separatesRawLanguageLookupFromTranslationAndPreservesEmptyValues() {
        var table = new LanguageTable(Map.of("key", "lower", "Key", "exact", "empty", "", "label", "%s/%s"));
        assertEquals("exact", table.get("Key"));
        assertEquals("lower", table.lookup().apply("KEY"));
        assertEquals("", table.get("EMPTY"));
        assertEquals("Missing", table.get("Missing"));
        assertEquals("%s/%s", table.get("LABEL"));
        assertEquals("5/exact", table.translate("LABEL", 5, "%Key"));
    }

    @Test
    void appliesSamplerAndBlendOverridesAcrossMaterialFiles() {
        var base = PackFiles.of(Map.of("materials/base.material", bytes("""
                {"materials":{"base":{"states":["Blending"],"blendSrc":"One","blendDst":"One",
                  "samplerStates":[{"samplerIndex":0,"textureFilter":"Point"},{"samplerIndex":1,"textureWrap":"Repeat"}]}}}
                """)));
        var overlay = PackFiles.of(Map.of("materials/extra.material", bytes("""
                {"materials":{"glow:base":{"-samplerStates":[1],"+samplerStates":[{"samplerIndex":2,"textureWrap":"Clamp"}]},
                  "opaque:glow":{"-states":["Blending"]}}}
                """)));
        var materials = resources(base, overlay).materials();
        assertTrue(materials.isAdditive("glow"));
        assertFalse(materials.isAdditive("opaque"));
        assertEquals(Map.of(0, new ActorMaterials.Sampler(0, "Point", null),
                2, new ActorMaterials.Sampler(2, null, "Clamp")), materials.samplers("glow"));
        assertTrue(materials.samplers("base").containsKey(1));
    }

    @Test
    void keepsLowerCullingRulesWhenTheOverrideExceedsTheHostLimit() {
        var rule = """
                {"geometry_part":{"bone":"panel"},"direction":"north"}
                """;
        var file = """
                {"minecraft:block_culling_rules":{"description":{"identifier":"acme:panel"},"rules":[%s]}}
                """;
        var pack = resources(PackFiles.of(Map.of("block_culling/base.json", bytes(file.formatted(rule)))),
                PackFiles.of(Map.of("block_culling/extra.json", bytes(file.formatted(rule + "," + rule)))));
        assertEquals(1, pack.blockCulling(1).get("acme:panel").rules().size());
        assertEquals("block_culling/extra.json", problems.get(0).path());
        assertEquals(2, pack.blockCulling().get("acme:panel").rules().size());
    }

    @Test
    void readsOnlyRequestedFamiliesAndKeepsLowerItemsAfterInvalidOverrides() {
        var base = PackFiles.of(Map.of("items/base.json", bytes("""
                {"minecraft:item":{"description":{"identifier":"apple"},"components":{"minecraft:icon":"fruit"}}}
                """)));
        var files = new LinkedHashMap<String, byte[]>();
        files.put("items/base.json", bytes("{"));
        files.put("subpacks/hd/textures/item_texture.json", bytes("""
                {"texture_data":{"fruit":{"textures":["normal","gold"]}}}
                """));
        var pack = resources(base, PackFiles.of(files).select("hd"));
        assertEquals("gold", pack.itemTextures().get("fruit").path(1));
        assertTrue(problems.isEmpty());
        assertEquals("fruit", pack.items().get("minecraft:apple").icon());
        assertEquals("normal", pack.itemIcon("apple", "unknown").orElseThrow().path(0));
        assertSame(pack.items(), pack.items());
        assertEquals(List.of("layer1/items/base.json"), problems.stream().map(p -> p.pack() + "/" + p.path()).toList());
    }

    @Test
    void selectsVersionsBeforeLayeringAliasesAndKeepsSnapshotsIndependent() {
        String actor = """
                {"minecraft:client_entity":{"description":{"identifier":"%s","min_engine_version":"%s","animations":{"%s":"%s"}}}}
                """;
        var pack = resources(PackFiles.of(Map.of(
                "entity/a.json", bytes(actor.formatted("pig", "1.20.0", "walk", "current")),
                "entity/future.json", bytes(actor.formatted("pig", "1.22.0", "walk", "future")),
                "entity/bad.json", bytes(actor.formatted("pig", "bad", "walk", "broken")))),
                PackFiles.of(Map.of("entity/a.json", bytes(actor.formatted("minecraft:pig", "1.8.0", "run", "fast")))));
        assertEquals(Map.of("walk", "current", "run", "fast"), pack.entities().get("minecraft:pig").resources().animations());
        pack.entityDescription("minecraft:pig").remove("animations");
        assertTrue(pack.entityDescription("minecraft:pig").has("animations"));
        assertEquals(List.of("entity/bad.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void resolvesParentsOutsideTheEntityDirectoryWithoutPublishingThemAsEntities() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("models/entity/child.json", bytes("""
                {"geometry.child:geometry.base":{}}
                """));
        files.put("models/base.json", bytes("""
                {"geometry.base":{"texturewidth":64}}
                """));
        var pack = resources(PackFiles.of(files));
        assertEquals(64F, pack.entityModels().get("geometry.child").textureSize().getX());
        assertFalse(pack.entityModels().containsKey("geometry.base"));
        assertTrue(pack.models().containsKey("geometry.base"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void combinesSoundLayersWithoutLosingSurfaceFallbacksOrSilence() {
        var pack = resources(PackFiles.of(Map.of(
                "sounds/sound_definitions.json", bytes("""
                        {"sound_definitions":{"step":{"category":"neutral","sounds":["step"]}}}
                        """),
                "sounds.json", bytes("""
                        {"entity_sounds":{"entities":{"pig":{"events":{"step":{"sound":"walk","volume":[0.2,0.5]}}}}},
                         "individual_event_sounds":{"events":{"hit":"hit"}}}
                        """))), PackFiles.of(Map.of(
                "__brarchive/sounds/sound_definitions.json", bytes("""
                        {"sound_definitions":{"step":{"category":"player","sounds":{"0":{"name":"broken","weight":1e22},"z":"other","a":{"name":"first","weight":3,"stream":true}}}}}
                        """),
                "sounds.json", bytes("""
                        {"interactive_sounds":{"entity_sounds":{"entities":{"minecraft:pig":{"events":{"step":{"grass":"soft"}}}}}},
                         "individual_event_sounds":{"events":{"hit":""}}}
                        """))));
        var sounds = pack.sounds();
        assertTrue(problems.isEmpty(), problems::toString);
        assertEquals("player", sounds.definitions().get("step").category());
        var definition = sounds.definitions().get("step");
        assertTrue(definition.samples(1).isEmpty());
        var first = definition.samples(3).get(0);
        assertEquals("first", first.name());
        assertEquals(3, first.weight());
        assertTrue(first.stream());
        var step = sounds.entities().get("minecraft:pig").get("step");
        assertEquals("soft", step.select("grass").name());
        assertEquals("walk", step.select("stone").name());
        assertEquals(new SoundEvents.Range(0.2F, 0.5F), step.fallback().volume());
        assertEquals(step.fallback(), SoundEvents.Sound.read(step.fallback().toJson()));
        assertTrue(sounds.individual().get("hit").silent());
    }

    @Test
    void resolvesLanguageAndTextureOverridesByLayerBeforeExtension() {
        var pack = resources(PackFiles.of(Map.of("textures/a.png", bytes("base"),
                "texts/en_US.lang", bytes("key=original\nother=kept\n"))),
                PackFiles.of(Map.of("textures/a.tga", bytes("overlay"),
                        "texts/en_US.lang", bytes("key=changed\n"))));
        assertEquals(Map.of("key", "changed", "other", "kept"), pack.translations("en_US"));
        assertTrue(pack.translations("de_DE").isEmpty());
        assertEquals("textures/a.tga", pack.texture("textures/a").path());
        assertEquals("textures/a.png", pack.texture("textures/a", (layer, path) -> path.endsWith(".png") ? path : null));
        assertNull(pack.texture("textures/absent"));
    }

    @Test
    void evaluatesControllerConditionsAndIsolatesGeometryAndTextureArrays() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig"},"render_controllers":[{"controller.render.pig":"0"},"controller.render.pig"]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{"controller.render.pig":{
                "arrays":{"geometries":{"Array.parts":["Geometry.body"]},"textures":{"Array.parts":["Texture.skin"]}},
                "geometry":"Array.parts[0]","textures":["Array.parts[0]"]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var models = context.models(scope.copy(), pack.renderControllers(), (name, error) -> fail(error));
        assertTrue(problems.isEmpty(), problems::toString);
        assertEquals(List.of(new ActorRenderContext.Model("body_skin", "geometry.pig", "textures/pig")), models);
    }

    @Test
    void preservesAuthoredDisplayFields() {
        var model = new JsonObject();
        var display = new JsonObject();
        var gui = new JsonObject();
        gui.addProperty("custom", true);
        display.add("gui", gui);
        model.add("display", display);
        JavaItemModel.applyDisplayScale(model, 0.5F);
        assertTrue(gui.get("custom").getAsBoolean());
        assertEquals(0.5F, display.getAsJsonObject("fixed").getAsJsonArray("scale").get(2).getAsFloat());
    }

    @Test
    void roundTripsPackKeysWithUnderscoresInTheVersion() {
        String key = "12345678-1234-1234-1234-123456789abc_1.2.3_test";
        assertEquals(key, PackManifest.Id.parse(key).toString());
    }

    @Test
    void defersValueErrorsAndReportsTheWinningLayer() {
        var base = PackFiles.of(Map.of("samples/root.json", bytes("""
                {"format_version":"1.0", "entries":{"one":{"value":4},"two":{"value":2}}}
                """)));
        var overlay = PackFiles.of(Map.of("samples/top.json", bytes("""
                {"format_version":"1.1", "entries":{"one":{},"two":{"value":5}}}
                """)));
        var packs = resources(base, overlay);
        var type = ResourceIndex.Type.<Integer>named("samples/", "entries", in -> in.get("value", JsonCodecs.INT));
        var index = packs.index(type);
        assertEquals(5, index.get("two"));
        assertTrue(problems.isEmpty());
        var first = index.find("one").orElseThrow();
        assertEquals(4, first.value());
        assertEquals("1.0", first.source().formatVersion());
        assertEquals("layer0", first.source().layer().name());
        assertEquals("samples/top.json", problems.get(0).path());
        assertEquals(4, packs.index(type).get("one"));
        assertEquals(1, problems.size());
    }

    @Test
    void bindsAnAnimationAliasWithoutDecodingUnusedClips() {
        var packs = resources(PackFiles.of(Map.of("animations/test.json", bytes("""
                {"animations":{"animation.walk":{"loop":true},"animation.bad":{"bones":false}}}
                """))));
        var graph = packs.animations().bind(Map.of("walk", "animation.walk"));
        assertTrue(graph.resolve("walk", false));
        assertNotNull(graph.resolvedClip("animation.walk"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void resolvesTexturesByLayerThenBedrockExtensionPriority() {
        var base = PackFiles.of(Map.of("a.png", bytes("png"), "a.tga", bytes("tga"), "a.jpg", bytes("jpg")));
        assertEquals("a.tga", resources(base).texture("a").path());
        assertEquals("a.png", resources(base).texture("a.png").path());
        var top = PackFiles.of(Map.of("a.jpeg", bytes("jpeg"), "b.jpg", bytes("short"), "b.jpeg", bytes("long")));
        assertEquals("a.jpeg", resources(base, top).texture("a").path());
        assertEquals("b.jpg", resources(top).texture("b").path());
    }

    @Test
    void selectsFilesByLayerBeforeFormatAndPreservesTheOriginalPath() {
        var packs = resources(PackFiles.of(Map.of("sounds/test.fsb", bytes("base"), "font/glyph_AF.png", bytes("old"))),
                PackFiles.of(Map.of("sounds/test.ogg", bytes("top"), "font/glyph_af.png", bytes("new"))));
        var extensions = List.of("fsb", "ogg");
        assertEquals("sounds/test.ogg", packs.soundFile("sounds/test", extensions).path());
        assertEquals("sounds/test.fsb", packs.soundFile("sounds/test", extensions, layer -> layer.name().equals("layer0")).path());
        assertEquals("font/glyph_af.png", packs.glyphPages().get(175).path());
    }

    @Test
    void requiresAnUnambiguousSkinPackPairAndSubstitutesLiteralArgumentsOnce() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("wrapped/manifest.json", bytes("{}"));
        files.put("wrapped/skins.json", bytes("{}"));
        assertEquals("wrapped/", SkinPack.root(PackFiles.of(files)));
        files.put("manifest.json", bytes("{}"));
        files.put("skins.json", bytes("{}"));
        assertThrows(IllegalArgumentException.class, () -> SkinPack.root(PackFiles.of(files)));
        assertEquals("5 Alex 5", LanguageTable.format("%2$d %1$s %2", List.of("Alex", "5")));
        assertEquals("B %d B %%3", LanguageTable.format("%%2 %s %d %%3", List.of("%d", "B")));
    }

    @Test
    void acceptsEndCommentsWithoutAllowingASecondDocument() {
        var packs = resources(PackFiles.of(Map.of(
                "textures/terrain_texture.json", bytes("""
                        {"texture_data":{"tile":{"textures":"textures/blocks/test"}}} // end
                        """),
                "biomes_client.json", bytes("""
                        {"biomes":{"default":{"fog_identifier":"demo:blue"}}} /* end */
                        """),
                "textures/flipbook_textures.json", bytes("""
                        [{"atlas_tile":"tile","atlas_index":1,"ticks_per_frame":3,
                          "flipbook_texture":"textures/blocks/strip"}] // end
                        """))));
        assertEquals("textures/blocks/test", packs.terrainTextures().get("tile").path(0));
        assertEquals(List.of("demo:blue"), packs.legacyFog(layer -> true).get("default"));
        assertEquals("textures/blocks/strip", packs.flipbook("tile", 1, 0).path());
        assertNull(packs.flipbook("tile", 1, 1));
        assertTrue(problems.isEmpty());
        assertThrows(RuntimeException.class, () -> PackJson.object("{} // end\n{}"));
    }

    @Test
    void keepsLaterClipsAndReportsMalformedEntries() {
        var packs = resources(PackFiles.of(Map.of("animations/test.json", bytes("""
                {"animations":{"animation.a":{},"bad":false,"animation.b":{}}}
                """))));
        assertEquals(List.of("animation.a", "animation.b"), List.copyOf(packs.animations().clips().values().keySet()));
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).cause().getMessage().contains("bad"));
    }

    @Test
    void translatesEscapedLanguageBytesWithoutCorruptingSupplementaryCharacters() {
        var table = new LanguageTable(LanguageFile.parse(new byte[]{(byte) 0xFE, '=', (byte) 0xFF, '%', 's'}).translations());
        assertEquals("\uDCFF\uD800\uDC80\uDC81", table.translate("\uDCFE", List.of("\uD800\uDC80\uDC81")));
    }

    @Test
    void handlesIndexedAndTranslatedArgumentsInVanillaLanguageFiles() {
        var packs = resources(PackFiles.of(Map.of("texts/en_US.lang", bytes("""
                commands.give.success=Gave %1$s * %2$d to %3$s
                death.attack.mob=%1$s was slain by %2$s
                entity.skeleton.name=Skeleton
                mixed=%s/%1/%2
                """))));
        var language = packs.language("en_US");
        assertEquals("Gave stone * 5 to Alex", language.translate("commands.give.success", List.of("stone", "5", "Alex")));
        assertEquals("Alex was slain by Skeleton", language.translate("death.attack.mob", List.of("Alex", "%entity.skeleton.name")));
        assertEquals("A/B/C", language.translate("mixed", List.of("A", "B", "C")));
    }
}
