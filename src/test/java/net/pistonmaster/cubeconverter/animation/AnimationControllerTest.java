package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnimationControllerTest {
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
