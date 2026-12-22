package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnimationClipTest {
    @Test
    void includesLateEffectsAndPreservesEqualTimeOrder() {
        var json = JsonParser.parseString("""
                {"timeline":{"2":["v.a=1;","v.b=2;"],"2.0":"v.c=3;","1":"v.d=4;"},
                 "sound_effects":{"3":{"effect":"step","locator":"foot"}},
                 "particle_effects":{"4":{"effect":"dust","bind_to_actor":false,"pre_effect_script":"v.x=1;"}}}
                """).getAsJsonObject();
        var clip = AnimationClip.read(json, 1, 4, 4, 10);
        assertEquals(4, clip.length());
        assertEquals("v.c=3;", clip.events().scripts().get(3).source());
        assertEquals("foot", clip.events().sounds().get(0).locator());
        assertFalse(clip.events().particles().get(0).attached());
        assertThrows(IllegalArgumentException.class, () -> AnimationClip.read(json, 1, 4, 3, 10));
    }
}
