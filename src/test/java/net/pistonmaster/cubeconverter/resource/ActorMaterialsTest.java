package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ActorMaterialsTest {
    @Test void starInsideBoneNameDoesNotConsumeTheWildcard() {
        assertTrue(BoneMaterials.matches("*", "*arm"));
        assertTrue(BoneMaterials.matches("*x", "*xx"));
        assertFalse(BoneMaterials.matches("*x", "*arm"));
    }

    @Test void overridesParentFlagsAndIsolatesCycles() {
        var library = new ActorMaterials();
        library.add(JsonParser.parseString("""
            {"materials":{"base":{"defines":["A","B"],"states":["X"]},"a:b":{},"b:a":{},
              "child:base":{"-defines":["A"],"+defines":["C"],"states":[]}}}
            """).getAsJsonObject());
        assertNull(library.resolve("a"));
        assertEquals(Set.of("B","C"), library.resolve("child").defines());
        assertTrue(library.resolve("child").states().isEmpty());
        library.add(JsonParser.parseString("""
            {"materials":{"base":{"defines":["D"]}}}
            """).getAsJsonObject());
        assertEquals(Set.of("D","C"), library.resolve("child").defines());
    }

    @Test void lastMatchingBoneRuleWins() {
        var rules = new LinkedHashMap<String,String>();
        rules.put("*", "base");
        rules.put("arm.*", "glow");
        assertEquals(Map.of("base", Set.of("arm1"), "glow", Set.of("arm.L")),
                BoneMaterials.partition(List.of("arm1","arm.L"), rules));
    }
}
