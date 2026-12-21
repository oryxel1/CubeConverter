package org.cube.converter.model.element;

import com.google.gson.JsonParser;
import org.cube.converter.util.element.Position3V;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CoreGeometryTest {
    @Test
    void clonedBonesKeepIndependentAttachmentData() {
        var bone = new Parent("head", Position3V.zero(), Position3V.zero());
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
