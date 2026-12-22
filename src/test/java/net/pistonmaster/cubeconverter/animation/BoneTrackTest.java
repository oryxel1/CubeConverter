package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoneTrackTest {
    @Test
    void sortsFramesAndKeepsOrderedAxisSteps() {
        var json = JsonParser.parseString("""
                {"rotation":[{"z":45},{"x":"v.pitch"},{"z":10}],"relative_to":{"rotation":"entity"},
                 "position":{"1":{"pre":2,"post":3},"0":0}}
                """).getAsJsonObject();
        var bone = BoneTrackReader.read(json, 2, 1);
        assertTrue(bone.entityRelative());
        var steps = (BoneTrack.Rotations) bone.rotation().frames().get(0).post();
        assertEquals(new BoneTrack.Step('x', new Expression.Script("v.pitch")), steps.steps().get(1));
        assertEquals(3, steps.steps().size());
        assertEquals(1, bone.position().end());
        assertThrows(IllegalArgumentException.class, () -> BoneTrackReader.read(json, 1, 1));
        json.getAsJsonObject("position").addProperty("1.0", 9);
        assertThrows(IllegalArgumentException.class, () -> BoneTrackReader.read(json, 3, 1));
    }
}
