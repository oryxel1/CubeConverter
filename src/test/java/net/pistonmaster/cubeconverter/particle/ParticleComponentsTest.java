package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParticleComponentsTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test void authoredExpressionsSurviveParsingWithoutAWorldOrEvaluator() {
        var emitter = new ParticleComponents(json("""
                {"minecraft:emitter_shape_disc":{"direction":"inwards","radius":"v.size","plane_normal":"z"},
                 "minecraft:emitter_local_space":{"position":true},
                 "minecraft:particle_lifetime_expression":{"max_lifetime":"v.life"},
                 "minecraft:emitter_lifetime_looping":{"active_time":"v.active","sleep_time":2}}
                """));
        assertEquals(ParticleComponents.Direction.INWARDS, emitter.shape().direction());
        assertEquals("v.size", emitter.shape().radius().getAsString());
        assertEquals("v.active", emitter.emitterLifetime().activeTime().getAsString());
        assertEquals("v.life", emitter.particleLifetime().maximum().getAsString());
        assertTrue(emitter.localSpace().position());
        assertFalse(emitter.localSpace().velocity());
        var billboard = ParticleComponents.billboard(json("""
                {"uv":{"texture_width":32,"flipbook":{"base_UV":[0,0],"step_UV":[4,0],"max_frame":"v.frames"}}}
                """));
        var flipbook = ParticleComponents.Flipbook.read(billboard.flipbook().getAsJsonObject());
        assertEquals("v.frames", flipbook.maxFrame().getAsString());
        var tint = ParticleComponents.Tint.read(json("""
                {"gradient":{"1":"#ffffff","0.2":"#ff0000"},"interpolant":"v.age"}
                """));
        assertEquals("#ff0000", tint.stops().get(0).color().getAsString());
    }

    @Test void eventBudgetsSpanAllRootsAndWeightedChoicesPreserveSequences() {
        var document = json("""
                {"spawn":{"randomize":[{"weight":0,"log":"skip"},{"weight":2,
                    "sequence":[{"expression":"v.x=1;"},{"sound_effect":{"event_name":"pop"}}]}]},"done":{}}
                """);
        var event = ParticleEvents.read(document, 2, 6).get("spawn").choose(0);
        assertEquals("pop", event.sequence().get(1).sound());
        assertThrows(IllegalArgumentException.class, () -> ParticleEvents.read(document, 2, 5));
        assertThrows(IllegalArgumentException.class, () -> ParticleEvents.read(document, 1, 6));
        var lifetime = ParticleEvents.lifetime(json("""
                {"creation_event":"spawn","timeline":{"10":"done","2":["a","b"]}}
                """));
        assertEquals(List.of("a", "b"), lifetime.timeline().get(0).names());
    }

    @Test void equalTimesRetainTheirAuthoredKeysAndOrder() {
        var events = ParticleEvents.lifetime(JsonParser.parseString("""
                {"timeline":{"1":"first","0":"start","1.0":["second"]}}
                """).getAsJsonObject());
        assertEquals(List.of("0", "1", "1.0"), events.timeline().stream().map(ParticleEvents.Timed::key).toList());
        assertEquals(List.of("second"), events.timeline().get(2).names());
    }

    @Test void durationAndExpressionCoexistButTwoDurationsConflict() {
        var data = JsonParser.parseString("""
                {"minecraft:emitter_lifetime_once":{"active_time":3},
                 "minecraft:emitter_lifetime_expression":{"activation_expression":"q.active"}}
                """).getAsJsonObject();
        var components = new ParticleComponents(data);
        assertEquals(ParticleComponents.Duration.ONCE, components.emitterLifetime().kind());
        assertTrue(components.emitterLifetime().hasExpression());
        data.add("minecraft:emitter_lifetime_looping", new JsonObject());
        var failure = assertThrows(IllegalArgumentException.class, components::emitterLifetime);
        assertTrue(failure.getMessage().contains("emitter_lifetime_looping"));
        assertTrue(failure.getMessage().contains("emitter_lifetime_once"));
    }

    @Test void emptyGroupsSuppressMalformedLeafActionsAndValidLeavesRetainScripts() {
        var events = ParticleEvents.read(json("""
                {"group":{"sequence":[],"particle_effect":false},"child":{"log":"start",
                "particle_effect":{"effect":"test:spark","type":"emitter","pre_effect_expression":"v.x=1;"},
                "sound_effect":{"event_name":"pop"},"expression":"v.y=2;"}}
                """));
        assertTrue(events.get("group").composite());
        var leaf = events.get("child").leaf();
        assertEquals("v.x=1;", leaf.spawn().initialization().getAsString());
        assertEquals("v.y=2;", leaf.expression().getAsString());
        assertEquals("pop", leaf.sound());
        assertEquals("start", leaf.log());
    }
}
