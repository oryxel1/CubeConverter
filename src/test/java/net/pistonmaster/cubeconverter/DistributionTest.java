package net.pistonmaster.cubeconverter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DistributionTest {
    @Test
    void exportsPackGeometryThroughTheViaBedrockEntryPoints() {
        var models = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"root","pivot":[0,0,0],
                            "cubes":[{"origin":[-1,0,-1],"size":[2,2,2],"uv":[0,0]}]}]
                }]}
                """);
        JsonObject model = models.get(0).toJavaItemModel("viabedrock:test", ItemExportOptions.MODERN).toJson();
        var box = model.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(7, box.getAsJsonArray("from").get(0).getAsInt());
        assertEquals(9, box.getAsJsonArray("to").get(2).getAsInt());
        assertEquals(6, box.getAsJsonObject("faces").size());
    }
}
