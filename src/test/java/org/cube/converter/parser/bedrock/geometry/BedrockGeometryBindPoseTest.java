package org.cube.converter.parser.bedrock.geometry;

import org.cube.converter.util.element.Position3V;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BedrockGeometryBindPoseTest {
    @Test
    void minecartWallsRotateAroundTheirCentersUnlessTheCubeSpecifiesAPivot() {
        final var walls = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.cart"},"bones":[
                  {"name":"wall","pivot":[0,6,0],"cubes":[
                    {"origin":[-17,2.5,-1],"size":[16,8,2],"rotation":[0,270,0],"uv":[0,0]},
                    {"origin":[1,2.5,-1],"size":[16,8,2],"rotation":[0,90,0],"pivot":[0,0,0],"uv":[0,0]}]}]}]}
                """).get(0).getParents().get(0).getCubes();
        assertRotation(-9, 6.5F, 0, walls.get(0).getPivot());
        assertRotation(0, 0, 0, walls.get(1).getPivot());
    }

    @Test
    void legacyBindPoseRotationLaysTheVillagerBrimFlat() {
        // geometry.villager_v2 from the vanilla resource pack, reduced to the head and brim.
        final var model = BedrockGeometryParser.parse("""
                {"format_version":"1.8.0","geometry.villager_v2":{"texturewidth":64,"textureheight":64,"bones":[
                  {"name":"head","pivot":[0.0,24.0,0.0],"cubes":[{"origin":[-4.0,24.0,-4.0],"size":[8,10,8],"uv":[0,0]}]},
                  {"name":"brim","parent":"head","pivot":[0.0,24.0,0.0],"bind_pose_rotation":[-90.0,0.0,0.0],
                   "cubes":[{"origin":[-8.0,16.0,-6.0],"size":[16.0,16.0,1.0],"uv":[30.0,47.0],"inflate":0.1}]}]}}
                """).get(0);
        final var brim = model.getParents().get(1).getCubes().get(0);
        assertRotation(-90, 0, 0, brim.getRotation());
        assertRotation(0, 24, 0, brim.getPivot());
    }

    @Test
    void legacyBindPoseRotationLeavesChildBonesUpright() {
        // geometry.llama.v1.8 from the vanilla resource pack, reduced to the body and one leg.
        final var model = BedrockGeometryParser.parse("""
                {"format_version":"1.8.0","geometry.llama.v1.8":{"texturewidth":128,"textureheight":64,"bones":[
                  {"name":"body","pivot":[0.0,19.0,2.0],"bind_pose_rotation":[90.0,0.0,0.0],
                   "cubes":[{"origin":[-6.0,11.0,-5.0],"size":[12,18,10],"uv":[29,0]}]},
                  {"name":"leg0","parent":"body","pivot":[-3.5,14.0,6.0],
                   "cubes":[{"origin":[-5.5,0.0,4.0],"size":[4,14,4],"uv":[29,29]}]}]}}
                """).get(0);
        final var body = model.getParents().get(0);
        final var leg = model.getParents().get(1);
        assertRotation(0, 0, 0, body.getRotation());
        assertRotation(90, 0, 0, body.getCubes().get(0).getRotation());
        assertRotation(0, 0, 0, leg.getRotation());
        assertRotation(0, 0, 0, leg.getCubes().get(0).getRotation());
    }

    @Test
    void explicitRotationTakesPrecedenceOverTheBindPose() {
        final var model = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.cape"},"bones":[
                  {"name":"cape","pivot":[0.0,24.0,3.0],"rotation":[0.0,180.0,0.0],"bind_pose_rotation":[0.0,90.0,0.0],
                   "cubes":[{"origin":[-5.0,8.0,3.0],"size":[10,16,1],"uv":[0,0]}]}]}]}
                """).get(0);
        final var cape = model.getParents().get(0);
        assertRotation(0, 180, 0, cape.getRotation());
        assertRotation(0, 0, 0, cape.getCubes().get(0).getRotation());
    }

    private static void assertRotation(final float x, final float y, final float z, final Position3V rotation) {
        assertEquals(x, rotation.getX());
        assertEquals(y, rotation.getY());
        assertEquals(z, rotation.getZ());
    }
}
