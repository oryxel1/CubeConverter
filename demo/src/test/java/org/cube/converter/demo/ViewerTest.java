package org.cube.converter.demo;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
    void proceduralWalkBlendsDistanceAndRotatesTheArmOutward() {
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
        viewer.movementWeight(0.5f, 3);
        var pose = JsonParser.parseString(viewer.pose(1, 2)).getAsJsonArray().get(0).getAsJsonArray();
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
}
