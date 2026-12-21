package org.cube.converter;

import org.cube.converter.parser.bedrock.data.BedrockDataParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EntityOptionsTest {
    @Test
    void readsSulfurCubeHeldItemScaleAndDefaultsInvalidFactorsToOne() {
        var entity = BedrockDataParser.parseEntity("""
                {"minecraft:client_entity":{"description":{"identifier":"minecraft:sulfur_cube","held_item_scale":2.678}}}
                """);
        assertEquals(2.678F, entity.getOptions().heldItemScale());
        for (String field : List.of("", ",\"held_item_scale\":0", ",\"held_item_scale\":-1", ",\"held_item_scale\":null")) {
            var other = BedrockDataParser.parseEntity("""
                    {"minecraft:client_entity":{"description":{"identifier":"test:mob"%s}}}
                    """.formatted(field));
            assertEquals(1F, other.getOptions().heldItemScale());
        }
    }

    @Test
    void scalarInitializationIsOneStatementForActorsAndAttachables() {
        var entity = BedrockDataParser.parseEntity("""
                {"minecraft:client_entity":{"description":{"identifier":"test:actor",
                  "scripts":{"initialize":"v.x=1;v.y=2;"}}}}
                """);
        var attachable = BedrockDataParser.parseAttachable("""
                {"minecraft:attachable":{"description":{"identifier":"test:hat",
                  "scripts":{"initialize":"v.x=1;v.y=2;"}}}}
                """);
        assertEquals(List.of("v.x=1;v.y=2;"), entity.getScripts().initialize());
        assertEquals(entity.getScripts().initialize(), attachable.getScripts().initialize());
        var array = BedrockDataParser.parseEntity("""
                {"minecraft:client_entity":{"description":{"identifier":"test:actor",
                  "scripts":{"initialize":["v.x=1;","v.y=2;"]}}}}
                """);
        assertEquals(List.of("v.x=1;", "v.y=2;"), array.getScripts().initialize());
    }

    @Test
    void keepsConditionalEquipmentInPackOrderAndAcceptsScalarSetup() {
        var armor = BedrockDataParser.parseAttachable("""
                {"minecraft:attachable":{"description":{"identifier":"test:armor.stand",
                "item":{"test:chest":"q.is_standing","test:alternate":"!q.is_standing"},
                "scripts":{"pre_animation":"v.x=1;","scalex":2,"scaleY":3,"scalez":"q.anim_time"}}}}
                """);
        var bindings = armor.getOptions().itemBindings();
        assertEquals(List.of("test:chest", "test:alternate"), List.copyOf(bindings.keySet()));
        assertEquals("!q.is_standing", bindings.get("test:alternate"));
        assertEquals(List.of("v.x=1;"), armor.getScripts().pre_animation());
        var scale = armor.getScripts().scale();
        assertEquals("2", scale.scaleX());
        assertEquals("3", scale.scaleY());
        assertEquals("q.anim_time", scale.scaleZ());
        var single = BedrockDataParser.parseAttachable("""
                {"minecraft:attachable":{"description":{"identifier":"test:hat","item":"test:helmet"}}}
                """);
        assertEquals("", single.getOptions().itemBindings().get("test:helmet"));
        assertNull(single.getOptions().hideArmor());
    }

    @Test
    void preservesOffscreenAndHeldItemConditionsWithoutEvaluatingThem() {
        var entity = BedrockDataParser.parseEntity("""
                {"minecraft:client_entity":{"description":{"identifier":"test:player","enable_attachables":true,
                "hide_armor":false,"held_item_ignores_lighting":true,
                "scripts":{"hide_held_items":"v.hidden","should_update_bones_and_effects_offscreen":"q.mark_variant == 206",
                "should_update_effects_offscreen":1,"variables":{"variable.spear_angle":"public"}}}}}
                """);
        var scripts = entity.getScripts();
        assertEquals("v.hidden", scripts.hideHeldItems());
        assertEquals("q.mark_variant == 206", scripts.shouldUpdateBonesAndEffectsOffscreen());
        assertEquals("1", scripts.shouldUpdateEffectsOffscreen());
        assertEquals("public", scripts.variables().get("variable.spear_angle"));
        assertTrue(entity.getOptions().enableAttachables());
        assertFalse(entity.getOptions().hideArmor());
        assertTrue(entity.getOptions().heldItemIgnoresLighting());
    }

    @Test
    void retainsEffectAliasesVersionAndSpawnEggForTheSelectedDefinition() {
        var options = BedrockDataParser.parseEntity("""
                {"minecraft:client_entity":{"description":{"identifier":"test:bug","queryable_geometry":"geometry.bug",
                "min_engine_version":[1,26,0],"particle_effects":{"dust":"test:trail"},
                "sound_effects":{"walk":"test.step"},"particle_emitters":{"wings":"test:glow"},
                "spawn_egg":{"base_color":"#abcdef","overlay_color":"#ffffff","texture":"egg","texture_index":4}}}}
                """).getOptions();
        assertEquals("test:trail", options.particleEffects().get("dust"));
        assertEquals("test.step", options.soundEffects().get("walk"));
        assertEquals("test:glow", options.particleEmitters().get("wings"));
        assertEquals("geometry.bug", options.queryableGeometry());
        assertEquals(26, options.minEngineVersion().getAsJsonArray().get(1).getAsInt());
        assertEquals("#abcdef", options.spawnEgg().baseColor());
        assertEquals("#ffffff", options.spawnEgg().overlayColor());
        assertEquals("egg", options.spawnEgg().texture());
        assertEquals(4, options.spawnEgg().textureIndex());
    }
}
