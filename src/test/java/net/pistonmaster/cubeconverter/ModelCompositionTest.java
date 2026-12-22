package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.resource.ModelComposition;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelCompositionTest {
    @Test void resolvesTheVanillaPillagerHandToItsMixedCaseArm() {
        var part = BedrockGeometryParser.parse("""
                {"geometry.part":{"texturewidth":16,"textureheight":16,
                "bones":[{"name":"rightarm"},{"name":"rightItem","parent":"rightArm"}]}}
                """).get(0);
        var result = ModelComposition.attach(FittingTest.model(), part, "part.", "root");
        assertEquals("part.rightarm", result.bones().get(2).getParent());
    }

    @Test void attachesIndependentCopiesAndRejectsBrokenChains() {
        var base = FittingTest.model();
        var part = FittingTest.model();
        var result = ModelComposition.attach(base, part, "hat.", "root");
        var attached = result.bones().get(1);
        assertEquals("root", attached.getParent());
        assertEquals("hat.root", attached.getCubes().values().iterator().next().getParent());
        attached.getPivot().setX(12);
        assertEquals(0, part.bones().get(0).getPivot().getX());
        assertEquals(1, base.bones().size());
        assertThrows(IllegalArgumentException.class, () -> ModelComposition.attach(base, part, "", "root"));
        part.bones().get(0).setParent("root");
        assertThrows(IllegalArgumentException.class, () -> ModelComposition.attach(base, part, "hat.", "root"));
    }
}
