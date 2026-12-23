package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.codec.CodecException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AnimationControllerTest {
    @Test
    void programmaticStatesMatchDecodedStatesWithoutEffects() {
        var state = new AnimationController.State(List.of(), List.of(), Map.of(), List.of("v.x=1;"),
                List.of(), 0.5F, true);
        var source = JsonParser.parseString("""
                {"states":{"idle":{"on_entry":"v.x=1;","blend_transition":0.5,"blend_via_shortest_path":true}}}
                """);
        assertEquals(state, AnimationController.decoder(1, 0).decode(source).states().get("idle"));
    }

    @Test
    void groupsShareTheReferenceBudgetAndEventsHaveIndependentLimits() {
        var source = JsonParser.parseString("""
                {"states":{"idle":{"animations":["base",{"walk":1,"look":0}],
                  "sound_effects":[{"effect":"step"}],"particle_effects":[{"effect":"dust"}]}}}
                """);
        var controller = AnimationController.decoder(new AnimationController.Limits(1, 3, 1, 60)).decode(source);
        var state = controller.states().get("idle");
        assertEquals("look", state.animations().get(2).name());
        assertEquals("step", state.events().sounds().get(0).effect());
        assertEquals("dust", state.events().particles().get(0).effect());
        var shortList = AnimationController.decoder(new AnimationController.Limits(1, 2, 1, 60));
        assertEquals("$.states.idle.animations[1]",
                assertThrows(CodecException.class, () -> shortList.decode(source)).diagnostic().path());
        var noEvents = AnimationController.decoder(new AnimationController.Limits(1, 3, 0, 60));
        assertEquals("$.states.idle.sound_effects",
                assertThrows(CodecException.class, () -> noEvents.decode(source)).diagnostic().path());
    }

    @Test
    void reportsAnExcessiveBlendOnItsState() {
        var source = JsonParser.parseString("""
                {"states":{"idle":{"blend_transition":601}}}
                """);
        var decoder = AnimationController.decoder(new AnimationController.Limits(1, 0, 0, 600));
        assertEquals("$.states.idle.blend_transition",
                assertThrows(CodecException.class, () -> decoder.decode(source)).diagnostic().path());
    }

    @Test
    void keepsTransitionPriorityAndSortsNumericRemapPoints() {
        var json = JsonParser.parseString("""
                {"states":{"walk":{},"idle":{"transitions":[{"walk":"q.speed"},{"idle":1}],
                 "animations":["look",{"walk":"v.speed"}],
                 "variables":{"speed":{"input":"q.speed","remap_curve":{"10":1,"2":0}}}}}}
                """).getAsJsonObject();
        var controller = AnimationController.read(json, 2, 2);
        assertEquals("idle", controller.initial());
        var idle = controller.states().get("idle");
        assertEquals("walk", idle.transitions().get(0).target());
        assertEquals(.5F, idle.variables().get("speed").remap(6));
        assertEquals(new Expression.Script("v.speed"), idle.animations().get(1).weight());
        json.getAsJsonObject("states").remove("walk");
        assertThrows(IllegalArgumentException.class, () -> AnimationController.read(json, 2, 2));
    }
}
