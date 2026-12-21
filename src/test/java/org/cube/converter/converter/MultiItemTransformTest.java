package org.cube.converter.converter;

import org.cube.converter.parser.bedrock.geometry.BedrockGeometryParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiItemTransformTest {
    private static Vector3f transform(String bones, Vector3f point) {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[%s]}]}
                """.formatted(bones)).get(0);
        final var transform = geometry.toJavaMultiItemModel("test").get(0).getDefaultTransformation();
        return point.rotate(transform.right()).mul(transform.scale()).rotate(transform.left()).add(transform.translation());
    }

    @Test
    void rejectsSelfReferencesAndLongerCyclesButAllowsMissingParents() {
        for (String bones : new String[]{
                """
                {"name":"body","parent":"body"}
                """,
                """
                {"name":"a","parent":"b"},{"name":"b","parent":"a"}
                """}) {
            final var geometry = BedrockGeometryParser.parse("""
                    {"minecraft:geometry":[{"bones":[%s]}]}
                    """.formatted(bones)).get(0);
            assertThrows(IllegalArgumentException.class, () -> geometry.toJavaMultiItemModel("test"));
        }
        final var point = transform("""
                {"name":"body","parent":"missing","rotation":[0,0,90],"cubes":[
                  {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}]}
                """, new Vector3f(1, 0, 0));
        assertTrue(point.equals(new Vector3f(0, 1, 0), 0.0001F), point::toString);
    }

    @Test
    void rotatesAroundTheCubePivotBeforeTheParentRotation() {
        final var point = transform("""
                {"name":"body","rotation":[0,0,90],"cubes":[
                  {"origin":[1,0,0],"size":[2,2,2],"pivot":[1,1,0],"rotation":[90,0,0],"uv":[0,0]}]}
                """, new Vector3f(1, 2, 0));
        assertTrue(point.equals(new Vector3f(-1, 1, 1), 0.0001F), point::toString);
    }

    @Test
    void rotatesChildBonesAroundTheAuthoredParentPivot() {
        final var point = transform("""
                {"name":"root","pivot":[2,3,0],"rotation":[0,0,90]},
                {"name":"arm","parent":"root","pivot":[4,1,0],"cubes":[
                  {"origin":[3,3,0],"size":[1,1,1],"uv":[0,0]}]}
                """, new Vector3f(3, 3, 0));
        assertTrue(point.equals(new Vector3f(2, 4, 0), 0.0001F), point::toString);
    }
}
