package net.pistonmaster.cubeconverter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LegacyRollTest {
    private JsonObject element(String rotation, ItemExportOptions mode) {
        return BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[{
                  "size":[2,4,6],"rotation":[%s],"uv":{"north":{"uv":[0,0]},"east":{"uv":[2,3]}}
                }]}]}]}
                """.formatted(rotation)).get(0).toJavaItemModel("test", mode)
                .toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
    }

    @Test
    void bakesSignedTurnsAndMovesFacesWithTheBox() {
        for (var mode : new ItemExportOptions[]{new ItemExportOptions(ItemExportOptions.JavaModelTarget.PRE_1_21_6, ItemExportOptions.RotationFallback.APPROXIMATE), new ItemExportOptions(ItemExportOptions.JavaModelTarget.V1_21_6, ItemExportOptions.RotationFallback.APPROXIMATE)}) {
            var tilted = element("90,22.5,0", mode);
            assertEquals(-1F, tilted.getAsJsonArray("from").get(1).getAsFloat());
            assertEquals(-22.5F, tilted.getAsJsonObject("rotation").get("angle").getAsFloat());
            assertTrue(tilted.getAsJsonObject("faces").has("down"));
            assertTrue(element("-90,0,0", mode).getAsJsonObject("faces").has("up"));
            assertTrue(element("0,180,0", mode).getAsJsonObject("faces").has("south"));
            assertTrue(element("0,90,0", mode).getAsJsonObject("faces").has("east"));
            var rolled = element("22.5,0,90", mode);
            assertTrue(rolled.getAsJsonObject("faces").has("up"));
            assertEquals("y", rolled.getAsJsonObject("rotation").get("axis").getAsString());
            assertEquals(-22.5F, rolled.getAsJsonObject("rotation").get("angle").getAsFloat());
        }
    }
}
