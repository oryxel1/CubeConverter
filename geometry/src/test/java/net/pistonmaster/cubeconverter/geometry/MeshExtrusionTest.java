package net.pistonmaster.cubeconverter.geometry;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MeshExtrusionTest {
    @Test
    void skipsTransparentPixelsBeforeCountingTheVoxelBudget() {
        var positions = new ArrayList<Float>();
        MeshExtrusion.extrude(new Vector3f(3, 0, 0), new Vector3f(2, 1, 1), false,
                8, 4, 2, 1, (x, z) -> x + 1, 1,
                (x, y, z, w, h, d, u, v) -> positions.add(x));
        assertEquals(List.of(11f), positions);
    }
}
