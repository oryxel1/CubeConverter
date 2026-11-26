package org.cube.converter.parser.bedrock.geometry;

import org.cube.converter.util.element.Position3V;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BedrockGeometryBindPoseTest {
    @Test
    void legacyBindPoseRotationLaysTheVillagerBrimFlat() {
        // geometry.villager_v2 from the vanilla resource pack, reduced to the head and brim.
        final var model = BedrockGeometryParser.parse("""
                {"format_version":"1.8.0","geometry.villager_v2":{"texturewidth":64,"textureheight":64,"bones":[
                  {"name":"head","pivot":[0.0,24.0,0.0],"cubes":[{"origin":[-4.0,24.0,-4.0],"size":[8,10,8],"uv":[0,0]}]},
                  {"name":"brim","parent":"head","pivot":[0.0,24.0,0.0],"bind_pose_rotation":[-90.0,0.0,0.0],
                   "cubes":[{"origin":[-8.0,16.0,-6.0],"size":[16.0,16.0,1.0],"uv":[30.0,47.0],"inflate":0.1}]}]}}
                """).get(0);
        assertRotation(0, 0, 0, model.getParents().get(0).getRotation());
        assertRotation(-90, 0, 0, model.getParents().get(1).getRotation());
    }

    @Test
    void explicitRotationTakesPrecedenceOverTheBindPose() {
        final var model = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.cape"},"bones":[
                  {"name":"cape","pivot":[0.0,24.0,3.0],"rotation":[0.0,180.0,0.0],"bind_pose_rotation":[0.0,90.0,0.0]}]}]}
                """).get(0);
        assertRotation(0, 180, 0, model.getParents().get(0).getRotation());
    }

    private static void assertRotation(final float x, final float y, final float z, final Position3V rotation) {
        assertEquals(x, rotation.getX());
        assertEquals(y, rotation.getY());
        assertEquals(z, rotation.getZ());
    }
}
