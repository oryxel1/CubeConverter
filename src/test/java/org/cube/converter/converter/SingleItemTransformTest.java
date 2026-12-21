package org.cube.converter.converter;

import com.google.gson.JsonArray;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.parser.bedrock.geometry.BedrockGeometryParser;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SingleItemTransformTest {
    private static Vector3d point(JsonArray values) {
        return new Vector3d(values.get(0).getAsDouble(), values.get(1).getAsDouble(), values.get(2).getAsDouble());
    }

    @Test
    void rejectsCyclicParentChains() {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[{"name":"a","parent":"b"},{"name":"b","parent":"a"}]}]}
                """).get(0);
        assertThrows(IllegalArgumentException.class, () -> geometry.toJavaItemModel("test", RotationType.POST_1_21_11));
    }

    @Test
    void appliesCubeThenParentRotationsAroundDifferentPivots() {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[
                  {"name":"arm","parent":"body","cubes":[
                    {"origin":[1,2,0],"size":[2,2,2],"pivot":[1,1,0],"rotation":[90,0,0],"uv":[0,0]}]},
                  {"name":"body","pivot":[2,3,0],"rotation":[0,0,90]}]}]}
                """).get(0);
        final var model = geometry.toJavaItemModel("test", RotationType.POST_1_21_11);
        final var element = model.compile().getAsJsonArray("elements").get(0).getAsJsonObject();
        final var rotation = element.getAsJsonObject("rotation");
        final var pivot = point(rotation.getAsJsonArray("origin"));
        final var corner = point(element.getAsJsonArray("from")).sub(pivot)
                .rotateX(Math.toRadians(rotation.get("x").getAsDouble()))
                .rotateY(Math.toRadians(rotation.get("y").getAsDouble()))
                .rotateZ(Math.toRadians(rotation.get("z").getAsDouble())).add(pivot);
        // (5,2,8) turns about (7,1,8) to (5,1,7), then about (6,3,8) to (8,2,7).
        assertTrue(corner.equals(new Vector3d(8, 2, 7), 1E-5), corner::toString);
        assertArrayEquals(new float[]{1, 2, 0}, geometry.getParents().get(0).getCubes().get(0).getPosition().toArray());
    }

    @Test
    void retainsRollWhenAnInheritedQuarterTurnAlignsTwoAxes() {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[
                  {"name":"body","rotation":[0,90,30],"cubes":[
                    {"origin":[0,0,0],"size":[2,2,2],"rotation":[10,0,0],"uv":[0,0]}]}]}]}
                """).get(0);
        final var model = geometry.toJavaItemModel("test", RotationType.POST_1_21_11);
        final var rotation = model.compile().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation");
        assertEquals(-90, rotation.get("y").getAsFloat(), 0.0001F);
        assertEquals(20, rotation.get("z").getAsFloat(), 0.0001F);
    }
}
