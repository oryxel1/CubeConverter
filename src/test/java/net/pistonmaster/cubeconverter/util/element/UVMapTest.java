package net.pistonmaster.cubeconverter.util.element;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class UVMapTest {
    @Test
    void invalidRotationsKeepTheFaceWithZeroTurns() {
        for (String value : new String[]{"45", "-90", "90.5", "true", "{}", "null"}) {
            var map = UVMap.fromPerfaceUV(JsonParser.parseString("""
                    {"size":[4,2,3],"uv":{"north":{"uv":[1,2],"uv_rotation":%s}}}
                    """.formatted(value)).getAsJsonObject());
            assertArrayEquals(new Float[]{1F,2F,5F,4F}, map.getUvMap().get(Direction.NORTH));
            assertEquals(0F, map.getUvRotation().getOrDefault(Direction.NORTH, 0F));
        }
    }

    @Test
    void repeatedNormalizationKeepsTheOriginalAndPreviousResultsIndependent() {
        final var map = UVMap.fromPerfaceUV(JsonParser.parseString("""
                {"size":[4,4,4],"uv":{"north":{"uv":[8,12],"uv_size":[-4,8]}}}
                """).getAsJsonObject());
        final var first = map.toJavaPerfaceUV(64, 32);
        final var second = map.toJavaPerfaceUV(32, 64);
        assertArrayEquals(new Float[]{8F, 12F, 4F, 20F}, map.getUvMap().get(Direction.NORTH));
        assertArrayEquals(new Float[]{2F, 6F, 1F, 10F}, first.getUvMap().get(Direction.NORTH));
        assertArrayEquals(new Float[]{4F, 3F, 2F, 5F}, second.getUvMap().get(Direction.NORTH));
    }

    @Test
    void preservesAuthoredFaceRotationsThroughParsingCloningAndItemExport() {
        for (final Direction direction : Direction.values()) {
            for (final int rotation : new int[]{0, 90, 180, 270}) {
                final var document = JsonParser.parseString("""
                        {"format_version":"1.21.0","minecraft:geometry":[{
                          "description":{"identifier":"geometry.rotated","texture_width":64,"texture_height":32},
                          "bones":[{"name":"root","cubes":[{"origin":[0,0,0],"size":[4,6,8],"uv":{
                            "%s":{"uv":[12,10],"uv_size":[-4,6],"uv_rotation":%d}}}]}]}]}
                        """.formatted(direction.name().toLowerCase(Locale.ROOT), rotation)).getAsJsonObject();
                final var original = document.deepCopy();
                final var geometry = BedrockGeometryModel.fromJson(document).get(0);
                final var uv = geometry.bones().get(0).getCubes().get(0).getUvMap();
                assertEquals((float) rotation, uv.getUvRotation().getOrDefault(direction, 0F));
                final var copy = uv.clone();
                assertEquals(uv.getUvRotation(), copy.getUvRotation());
                copy.rotate(direction, 1);
                assertEquals((float) ((rotation + 90) % 360), copy.getUvRotation().get(direction));
                assertEquals((float) rotation, uv.getUvRotation().getOrDefault(direction, 0F));
                final var normalized = uv.clone().toJavaPerfaceUV(64, 32);
                assertEquals(uv.getUvRotation(), normalized.getUvRotation());
                assertArrayEquals(new Float[]{3F, 5F, 2F, 8F}, normalized.getUvMap().get(direction));
                final var exported = geometry.toJavaItemModel("test:actor", ItemExportOptions.MODERN).toJson();
                final var faces = exported.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
                assertEquals(1, faces.size());
                final var face = faces.getAsJsonObject(direction.name().toLowerCase(Locale.ROOT));
                assertEquals(rotation, face.has("rotation") ? face.get("rotation").getAsInt() : 0);
                assertEquals(original, document);
            }
        }
    }

    @Test
    void omittedFaceSizesUseTheTwoAxesOfEachSide() {
        var map = UVMap.fromPerfaceUV(JsonParser.parseString("""
                {"size":[2,3,5],"uv":{"up":{"uv":[1,2]},"east":{"uv":[1,2]},"north":{"uv":[1,2]},
                 "south":{"uv":[1,2],"uv_size":[-6,7]},"extension":false}}
                """).getAsJsonObject());
        assertArrayEquals(new Float[]{1F, 2F, 3F, 7F}, map.getUvMap().get(Direction.UP));
        assertArrayEquals(new Float[]{1F, 2F, 6F, 5F}, map.getUvMap().get(Direction.EAST));
        assertArrayEquals(new Float[]{1F, 2F, 3F, 5F}, map.getUvMap().get(Direction.NORTH));
        assertArrayEquals(new Float[]{1F, 2F, -5F, 9F}, map.getUvMap().get(Direction.SOUTH));
    }
}
