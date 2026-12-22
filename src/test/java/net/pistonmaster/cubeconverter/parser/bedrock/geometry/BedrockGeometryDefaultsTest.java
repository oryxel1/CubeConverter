package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BedrockGeometryDefaultsTest {
    private static Bone bone() {
        return BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"arm","mirror":true,"inflate":0.25,"cubes":[
                    {"origin":[0,0,0],"size":[4,8,2],"uv":[0,0]},
                    {"origin":[0,0,0],"size":[4,8,2],"uv":[0,0],"mirror":false,"inflate":0}
                  ]}]}]}
                """).get(0).bones().get(0);
    }

    @Test
    void mirrorsBoxUvsUnlessTheCubeOptsOut() {
        final var cubes = bone().getCubes();
        assertArrayEquals(new Float[]{6F, 2F, 2F, 10F}, cubes.get(0).getUvMap().getUvMap().get(Direction.NORTH));
        assertArrayEquals(new Float[]{2F, 2F, 6F, 10F}, cubes.get(1).getUvMap().getUvMap().get(Direction.NORTH));
        assertTrue(cubes.get(0).isMirror());
        assertFalse(cubes.get(1).isMirror());
    }

    @Test
    void inheritsBoneInflationUnlessTheCubeSpecifiesZero() {
        final var cubes = bone().getCubes();
        assertEquals(0.25F, cubes.get(0).getInflate());
        assertEquals(0F, cubes.get(1).getInflate());
    }
}
