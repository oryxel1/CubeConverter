package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoreGeometryTest {
    @Test
    void clonedBonesKeepIndependentAttachmentData() {
        var bone = new Bone("head", Vec3.zero(), Vec3.zero());
        bone.getGeometry().read(JsonParser.parseString("""
                {"locators":{"hat":[0,8,0]}}
                """).getAsJsonObject());
        var copy = bone.clone();
        bone.getGeometry().read(JsonParser.parseString("""
                {"locators":{}}
                """).getAsJsonObject());
        assertEquals(8F, copy.getGeometry().locators().get("hat").offset().getY());
    }
}
