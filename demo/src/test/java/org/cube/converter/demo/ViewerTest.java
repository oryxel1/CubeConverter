package org.cube.converter.demo;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ViewerTest {
    @Test
    void samplingUsesLiveQueriesAndKeepsTheOriginalExport() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[2,0,0],"cubes":[{"origin":[1,0,0],"size":[2,2,2],"uv":[0,0]}]}]
                }]}
                """, 0);
        String original = viewer.exportItem();
        viewer.animate("""
                {"bones":{"arm":{"position":[0,"q.anim_time * q.ground_speed",0],"scale":2}}}
                """);
        var pose = JsonParser.parseString(viewer.pose(1, 3)).getAsJsonArray().get(0).getAsJsonArray();
        assertEquals(-2, pose.get(12).getAsFloat());
        assertEquals(3, pose.get(13).getAsFloat());
        var next = JsonParser.parseString(viewer.pose(2, 4)).getAsJsonArray().get(0).getAsJsonArray();
        assertEquals(8, next.get(13).getAsFloat());
        assertEquals(original, viewer.exportItem());
    }

    @Test
    void proceduralWalkUsesDistanceAndRotatesTheArmOutward() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[5,0,0],"cubes":[{"origin":[5,-2,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
        assertEquals(4, viewer.animate("""
                {"loop":true,"anim_time_update":"query.modified_distance_moved",
                 "bones":{"arm":{"rotation":[0,0,"-30 * query.anim_time"]}}}
                """));
        var pose = JsonParser.parseString(viewer.pose(1, 3)).getAsJsonArray().get(0).getAsJsonArray();
        // The hand starts two units below the pivot and ends two units to its right.
        float handX = 5 * pose.get(0).getAsFloat() - 2 * pose.get(4).getAsFloat() + pose.get(12).getAsFloat();
        assertEquals(7, handX, 0.001f);
    }

    @Test
    void aDependentPackOverridesItsBaseEvenWhenSelectedFirst() {
        String visible = Viewer.visible("""
                [{"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                  "dependencies":[{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}]},
                  "paths":["skin.png"]},
                 {"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}},
                  "paths":["skin.png","model.json"]}]
                """);
        assertEquals(JsonParser.parseString("[[1,\"model.json\"],[0,\"skin.png\"]]"), JsonParser.parseString(visible));
    }

    private Viewer actorViewer() {
        return new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[0,0,0],"cubes":[{"origin":[0,0,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
    }

    private float height(Viewer viewer, float time, String inputs) {
        return JsonParser.parseString(viewer.frame(time, 1, inputs)).getAsJsonArray().get(0)
                .getAsJsonArray().get(13).getAsFloat();
    }

    @Test
    void nestedControllersBlendChildPosesAndResetScriptsOnRewind() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child",
                    "idle":"animation.idle","hit":"animation.hit"},
                  "scripts":{"initialize":["v.base = 2;"],"pre_animation":["v.height = v.base + q.is_swimming;"],
                    "animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0","controller.animation.child":"1.10.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":[{"child":"0.5"}]}}},
                   "controller.animation.child":{"states":{
                     "default":{"animations":["idle"],"blend_transition":1,"transitions":[{"attack":"q.is_attacking"}]},
                     "attack":{"on_entry":["v.base = 10;"],"animations":["hit"]}}}},
                 "clips":{"animation.idle":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}},
                          "animation.hit":{"loop":true,"bones":{"arm":{"position":[0,"8 + q.anim_time",0]}}}}}
                """);
        String idle = "{\"is_swimming\":1,\"is_attacking\":0}";
        assertEquals(1.5f, height(viewer, 0, idle));
        assertEquals(2.75f, height(viewer, .5f, "{\"is_attacking\":1}"));
        assertEquals(4.25f, height(viewer, 1, idle));
        assertEquals(1.5f, height(viewer, 0, idle));
    }

    @Test
    void attachableScriptsControlClipWeightAndChargeInsteadOfElapsedTime() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:item",
                  "animations":{"use":"animation.use"},"scripts":{
                  "pre_animation":["v.charge_amount = q.main_hand_item_use_duration * 2;"],
                  "animate":[{"use":"q.is_using_item"}]}}}},
                 "versions":{},"controllers":{},"clips":{"animation.use":{"loop":true,
                   "bones":{"arm":{"position":[0,"v.charge_amount",0]}}}}}
                """);
        assertEquals(0, height(viewer, 1, "{}"));
        assertEquals(6, height(viewer, 1, "{\"is_using_item\":1,\"main_hand_item_use_duration\":3}"));
    }

    @Test
    void rejectControllerCyclesBeforeSampling() {
        var viewer = actorViewer();
        assertThrows(IllegalArgumentException.class, () -> viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"self":"controller.animation.self"},"scripts":{"animate":["self"]}}}},
                 "versions":{},"controllers":{"controller.animation.self":{"states":{"default":{"animations":["self"]}}}},
                 "clips":{}}
                """));
    }
}
