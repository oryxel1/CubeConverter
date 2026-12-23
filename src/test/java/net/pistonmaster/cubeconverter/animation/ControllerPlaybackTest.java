package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ControllerPlaybackTest {
    @Test void requiresResetAfterAnEntryScriptFailsWithoutRepeatingSideEffects() {
        var controller = AnimationController.read(JsonParser.parseString("""
                {"states":{"default":{"on_exit":"start","transitions":[{"walk":1}]},
                "walk":{"on_entry":"fail","animations":["move"]}}}
                """).getAsJsonObject(), 4, 4);
        var player = new ControllerPlayback(controller);
        var events = new ArrayList<String>();
        Molang.Numbers<IOException> engine = source -> {
            events.add(source);
            if (source.equals("fail")) throw new IOException("Host error");
            return 0;
        };
        var vars = new HashMap<String, Float>();
        assertThrows(IOException.class, () -> player.advance(0, engine, vars::put));
        assertThrows(IllegalStateException.class, () -> player.advance(0, engine, vars::put));
        assertEquals(List.of("start", "fail"), events);
        player.reset();
        assertEquals("walk", player.advance(0, source -> 0, vars::put).current());
    }

    @Test void submitsWholeEntryAndExitBlocksInTransitionOrder() {
        var controller = AnimationController.read(JsonParser.parseString("""
                {"states":{"default":{"on_entry":["v.ready ? {","v.a=1;","};"],
                  "on_exit":["t.x=1;","v.b=t.x;"],"transitions":[{"next":1}]},
                  "next":{"on_entry":["1 ? (","v.c=2;","v.d=3;",");"]}}}
                """).getAsJsonObject(), 4, 4);
        var calls = new ArrayList<String>();
        new ControllerPlayback(controller).advance(0, source -> { calls.add(source); return 0; }, (name, value) -> {});
        assertEquals(List.of("v.ready ? {\nv.a=1;\n};", "t.x=1;\nv.b=t.x;", "1 ? (\nv.c=2;\nv.d=3;\n);"), calls);
    }

    @Test void interpolatesOutgoingCurveInSecondsAndAcceptsBooleanWeights() {
        var controller = AnimationController.read(JsonParser.parseString("""
                {"states":{"default":{"animations":[{"idle":true},{"hidden":false}],
                "blend_transition":{"1":0,"0":1,"0.5":0.8},"transitions":[{"next":1}]},
                "next":{"animations":["move"]}}}
                """).getAsJsonObject(), 4, 4);
        var player = new ControllerPlayback(controller);
        var frame = player.advance(.25F, source -> 0, (key, value) -> {});
        assertEquals(.9F, frame.outgoingWeight(), .0001F);
        assertEquals(0F, frame.animations().get(1).weight());
        assertEquals(.1F, frame.animations().get(2).weight(), .0001F);
        assertNull(player.advance(.75F, source -> 0, (key, value) -> {}).outgoing());
    }

    @Test void firstTrueTransitionRunsScriptsOnceAndBlendsUsingOutgoingDuration() {
        var controller = AnimationController.read(JsonParser.parseString("""
                {"states":{"default":{"on_entry":"enter","on_exit":"leave","animations":["idle"],
                "blend_transition":2,"transitions":[{"walk":"go"},{"default":"unexpected"}]},
                "walk":{"on_entry":"start","animations":[{"move":"speed"}],
                "variables":{"speed":{"input":0.5,"remap_curve":{"0":0,"1":4}}}}}}
                """).getAsJsonObject(), 4, 4);
        var events = new ArrayList<String>();
        var vars = new HashMap<String, Float>();
        Molang.Numbers<RuntimeException> engine = source -> {
            if (vars.containsKey(source)) return vars.get(source);
            events.add(source);
            return 1;
        };
        var player = new ControllerPlayback(controller);
        var frame = player.advance(0.5F, engine, vars::put);
        assertEquals(List.of(new ControllerPlayback.Weighted("idle", .75F),
                new ControllerPlayback.Weighted("move", .5F)), frame.animations());
        assertNull(player.advance(1.5F, engine, vars::put).outgoing());
        assertEquals(List.of("enter", "go", "leave", "start"), events);
        player.reset();
        assertEquals("default", player.advance(0, source -> 0, vars::put).current());
    }
}
