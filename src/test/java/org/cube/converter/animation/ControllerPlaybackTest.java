package org.cube.converter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ControllerPlaybackTest {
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
