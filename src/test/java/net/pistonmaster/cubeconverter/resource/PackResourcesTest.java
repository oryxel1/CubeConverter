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
import net.pistonmaster.cubeconverter.animation.ActorScripts;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;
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
    void shortAtlasArraysKeepUnchangedLowerSlots() {
        var base = bytes("""
                {"texture_data":{"crop":{"textures":["seed","grown"]},"tool":{"textures":["a","b"]}}}
                """);
        var top = bytes("""
                {"texture_data":{"crop":{"textures":["new"]},"tool":{"textures":"single"}}}
                """);
        var packs = resources(PackFiles.of(Map.of("textures/terrain_texture.json", base, "textures/item_texture.json", base)),
                PackFiles.of(Map.of("textures/terrain_texture.json", top, "textures/item_texture.json", top)));
        assertEquals("new", packs.terrainTextures().get("crop").path(0));
        assertEquals("grown", packs.terrainTextures().get("crop").path(1));
        assertEquals("grown", packs.itemTextures().get("crop").path(1));
        assertEquals("single", packs.itemTextures().get("tool").path(1));
    }

    @Test
    void firstItemPathWinsWithinEachPackRegardlessOfArchiveOrder() {
        String item = """
                {"minecraft:item":{"description":{"identifier":"minecraft:RaBBiT_HiDe"},"components":{"minecraft:icon":"%s"}}}
                """;
        var files = new LinkedHashMap<String, byte[]>();
        files.put("items/z.json", bytes(item.formatted("last")));
        files.put("items/a.json", bytes(item.formatted("First")));
        var lower = PackFiles.of(Map.of("items/0.json", bytes(item.formatted("base"))));
        for (int i = 0; i < 2; i++) {
            var packs = resources(lower, PackFiles.of(files));
            assertEquals("First", packs.items().get("minecraft:rabbit_hide").icon());
            assertTrue(packs.itemsWithOverrides(List.of("RABBIT_HIDE"), List.of()).isEmpty());
            files.put("items/z.json", files.remove("items/z.json"));
        }
    }

    @Test
    void onlyCompatibleLayersContributeResources() {
        var base = PackFiles.of(Map.of("manifest.json", bytes("""
                {"header":{"min_engine_version":[1,21,0]}}
                """), "texts/en_US.lang", bytes("key=base")));
        var future = PackFiles.of(Map.of("manifest.json", bytes("""
                {"header":{"min_engine_version":[1,21,1]}}
                """), "texts/en_US.lang", bytes("key=future")));
        assertEquals("base", resources(base, future).language("en_US").get("key"));
        assertEquals(List.of("layer1"), problems.stream().map(PackResources.Problem::pack).toList());
    }

    @Test
    void performanceTiersAboveFiveTieAtTheHighestProfile() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"subpacks":[{"folder_name":"first","memory_performance_tier":7},
                             {"folder_name":"second","memory_performance_tier":6},
                             {"folder_name":"low","memory_performance_tier":4}]}
                """));
        assertEquals("second", doc.preferredSubpack(5).folder());
        assertEquals("low", doc.preferredSubpack(4).folder());
    }

    @Test
    void malformedAtlasTilesDoNotHideOtherTilesOrValidLowerDefinitions() {
        var lower = PackFiles.of(Map.of("textures/item_texture.json", bytes("""
                {"texture_data":{"tool":{"textures":"textures/base"}}}
                """)));
        var atlas = bytes("""
                {"padding":null,"texture_data":{
                  "tool":{"textures":"textures/bad","quad":false},
                  "icon":{"textures":"textures/icon"},
                  "broken":{"textures":[{"path":"textures/other","weight":1.5}]}
                }}
                """);
        var packs = resources(lower, PackFiles.of(Map.of("textures/item_texture.json", atlas,
                "textures/terrain_texture.json", atlas)));
        assertEquals("textures/base", packs.itemTextures().get("tool").path(0));
        assertEquals("textures/icon", packs.itemTextures().get("icon").path(0));
        assertEquals("textures/icon", packs.terrainTextures().get("icon").path(0));
        assertFalse(packs.itemTextures().containsKey("broken"));
        assertTrue(problems.stream().anyMatch(problem -> problem.cause().getMessage().contains("tool.quad")));
    }

    @Test
    void rawGeometryUsesTheUpperLayerAndIsolatesConflictingDefinitions() {
        var lower = new GeometryCatalog(null, List.of(PackFiles.of(Map.of(
                "models/base.json", bytes("{\"geometry.a\":{\"bones\":[]}}")))));
        var upper = new GeometryCatalog(lower, List.of(PackFiles.of(Map.of(
                "models/new.json", bytes("""
                        {"minecraft:geometry":[{"description":{"identifier":"geometry.a"}}],
                         "geometry.b":{"texturewidth":16}}
                        """),
                "models/conflict.json", bytes("{\"geometry.b\":{\"texturewidth\":32}}")))));
        assertFalse(upper.shares("geometry.a", lower));
        assertTrue(upper.model("geometry.a").has("minecraft:geometry"));
        assertTrue(lower.model("geometry.a").has("geometry.a"));
        assertThrows(IllegalArgumentException.class, () -> upper.model("geometry.b"));
        assertNull(lower.model("geometry.b"));
    }

    @Test
    void rawEntitiesUseTheTopPackVersionAndResolveOnlyTheRequestedIdentifier() {
        var files = PackFiles.of(Map.of(
                "entity/a.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"probe","min_engine_version":"1.0.0"}}}
                        """),
                "entity/b.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"probe","min_engine_version":"1.20.0"}}}
                        """)));
        var top = PackFiles.of(Map.of("manifest.json", bytes("{header:{min_engine_version:[1,15,0]}}")));
        var actors = new EntityCatalog(List.of(files, top), "1.21.0");
        assertEquals("1.0.0", actors.resolve("probe").getAsJsonObject("description").get("min_engine_version").getAsString());
        assertNull(actors.resolve("missing"));
    }

    @Test
    void preservesLegacyControllersBeforeModernRootsAndAppliesOverrides() {
        var plan = ActorScripts.read(PackJson.object("""
                {"animations":{"walk":"animation.walk"},"animation_controllers":[{"old":"controller.animation.old"}],
                 "scripts":{"initialize":"variable.ready = 1;","animate":[{"walk":"query.speed"}]}}
                """), Map.of("walk", "animation.run"));
        assertEquals("animation.run", plan.aliases().get("walk"));
        assertEquals(List.of("variable.ready = 1;"), plan.scripts().initialize());
        assertEquals(List.of(new ActorScripts.Root("controller.animation.old", "", true),
                new ActorScripts.Root("walk", "query.speed", false)), plan.roots());
    }

    @Test
    void indexesAnimationLayersWithoutFoldingControllerNames() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("animations/a.json", bytes("{animations:{Walk:{loop:true}}}"));
        files.put("animations/b.json", bytes("{animations:{walk:{loop:false}}}"));
        files.put("animation_controllers/a.json", bytes("{animation_controllers:{Mixed:{initial_state:'a'}}}"));
        files.put("animation_controllers/b.json", bytes("{animation_controllers:{Mixed:{initial_state:'b'}}}"));
        var pack = PackFiles.of(files);
        assertFalse(ActorDefinitions.ANIMATIONS.layer(pack, true).get("walk").value().get("loop").getAsBoolean());
        assertThrows(IllegalArgumentException.class, () -> ActorDefinitions.CONTROLLERS.layer(pack, true));
        assertEquals("b", ActorDefinitions.CONTROLLERS.layer(pack, false).get("Mixed").value().get("initial_state").getAsString());
    }

    @Test
    void resolvesNestedLocalizedSkinsAndCustomGeometryWithoutLeavingThePack() throws Exception {
        var assets = new ClassicSkinPack(PackFiles.of(Map.of(
                "a/manifest.json", bytes("{modules:[{type:'skin_pack'}]}"),
                "a/skins.json", bytes("{localization_name:'crew',skins:[{localization_name:'pilot',texture:'pilot.png'}]}"),
                "a/texts/en_US.lang", bytes("skin.crew.pilot=Captain\n"),
                "a/geometry.json", bytes("{'geometry.pilot:geometry.base':{}}"),
                "a/pilot.png", new byte[0], "a/../outside.png", new byte[0])), "en_US");
        var pilot = assets.catalog().skins().get(0);
        assertEquals("Captain", pilot.name());
        assertTrue(assets.definesGeometry("geometry.pilot"));
        assertEquals("a/pilot.png", assets.image(pilot.texture()));
        assertNull(assets.image("../outside.png"));
    }

    @Test
    void decodesParticleAppearanceSeparatelyFromMotion() throws Exception {
        var effect = ParticleDefinition.read(PackJson.object("""
                {"particle_effect":{"description":{"identifier":"test:smoke",
                  "basic_render_parameters":{"material":"particles_blend","texture":"textures/smoke"}},
                  "components":{"minecraft:particle_appearance_lighting":{},
                  "minecraft:particle_appearance_tinting":{"color":[1,0,0,1]}}}}
                """));
        assertEquals("textures/smoke", effect.appearance().texture());
        assertTrue(effect.appearance().lighting());
        assertEquals(1, effect.appearance().tint().stops().size());
    }

    @Test
    void mapsTheLastGlyphAndMeasuresOnlyInsideTheCell() {
        assertEquals(Character.MAX_VALUE, BitmapFont.rows(255).get(15).charAt(15));
        assertEquals(3, BitmapFont.inkWidth((x, y) -> y == 4 && (x == 10 || x == 16) ? 0xff000000 : 0, 8, 3, 8, 2));
        assertEquals(0, BitmapFont.inkWidth((x, y) -> 0x00ffffff, 0, 0, 8, 8));
    }

    @Test
    void numericIconValuesDoNotResolveStringAtlasKeys() {
        var packs = resources(PackFiles.of(Map.of(
                "items/brick.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"brick"},"components":{"minecraft:icon":42}}}
                    """),
                "items/feather.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"feather"},"components":{"minecraft:icon":"42"}}}
                    """),
                "textures/item_texture.json", bytes("""
                    {"texture_name":"atlas.items","texture_data":{"42":{"textures":"textures/items/custom"}}}
                    """))));
        assertTrue(packs.itemIcon("minecraft:brick", "default").isEmpty());
        assertEquals("textures/items/custom", packs.itemIcon("minecraft:feather", "default").orElseThrow().path(0));
    }

    @Test
    void keepsItemIconsWhenIndividualGameplayComponentsFail() {
        var pack = resources(PackFiles.of(Map.of(
                "items/stick.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"minecraft:stick"},"components":{
                        "minecraft:icon":"diamond","minecraft:cooldown":{"duration":2},
                        "minecraft:use_modifiers":{"use_duration":3}}}}
                    """),
                "items/carrot.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"minecraft:carrot"},"components":{
                        "minecraft:icon":"emerald","minecraft:use_modifiers":{"use_duration":"oops"}}}}
                    """))));
        var stick = pack.items().get("minecraft:stick");
        assertEquals("diamond", stick.icon());
        assertNull(stick.cooldown());
        assertEquals(3F, stick.useModifiers().useDuration());
        var carrot = pack.items().get("minecraft:carrot");
        assertEquals("emerald", carrot.icon());
        assertNull(carrot.useModifiers());
        assertEquals(List.of("items/carrot.json", "items/stick.json"),
                problems.stream().map(PackResources.Problem::path).sorted().toList());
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
    void mixedGeometryFormatsFollowPackOrderForEntitiesAndInheritedModels() {
        var legacy = PackFiles.of(Map.of("models/entity/base.json", bytes("""
                {"format_version":"1.8.0","geometry.base":{"texturewidth":32,"bones":[]}}
                """)));
        var modern = PackFiles.of(Map.of("models/entity/override.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[
                  {"description":{"identifier":"geometry.base","texture_width":64},"bones":[]}]}
                """)));
        var child = PackFiles.of(Map.of("models/entity/child.json", bytes("""
                {"geometry.child:geometry.base":{}}
                """)));

        var modernOnTop = resources(legacy, modern, child);
        var legacyOnTop = resources(modern, legacy, child);
        for (String id : List.of("geometry.base", "geometry.child")) {
            assertEquals(64F, modernOnTop.entityModel(id).textureSize().getX());
            assertEquals(32F, legacyOnTop.entityModel(id).textureSize().getX());
        }
        assertTrue(problems.isEmpty(), problems::toString);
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
    void searchesEveryLocalizedLayerBeforeFallingBackToEnglish() {
        var pack = resources(PackFiles.of(Map.of("texts/de_DE.lang", bytes("key=Deutsch\nempty=\n"))),
                PackFiles.of(Map.of("texts/en_US.lang", bytes("key=English\nonly=Fallback\nempty=Hidden\n"))));
        var german = pack.language("de_DE");
        assertEquals("Deutsch", german.get("key"));
        assertEquals("Fallback", german.get("only"));
        assertEquals("Hidden", german.get("empty"));
        assertEquals("Fallback", pack.language("fr_FR").get("only"));
        assertFalse(pack.translations("de_DE").containsKey("only"));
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
        assertNull(pack.texture("textures/a", (layer, path) -> path.endsWith(".png") ? path : null));
        assertNull(pack.texture("textures/absent"));
    }

    @Test
    void evaluatesControllerConditionsAndIsolatesGeometryAndTextureArrays() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig"},"scripts":{"pre_animation":["v.enabled = 1;"]},
                 "render_controllers":[{"controller.render.pig":"0"},{"controller.render.pig":"v.enabled"}]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{"controller.render.pig":{
                "arrays":{"geometries":{"Array.parts":["Geometry.body"]},"textures":{"Array.parts":["Texture.skin"]}},
                "geometry":"Array.parts[0]","textures":["Array.parts[0]"]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var models = context.frame(scope.copy(), pack.renderControllers(), (name, error) -> fail(error));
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
