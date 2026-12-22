package net.pistonmaster.cubeconverter.model.element;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolygonMeshTest {
    @Test
    void joinsDifferentAtlasesWithoutExpandingSharedNormals() {
        var source = JsonParser.parseString("""
                {"positions":[[0,0,0],[1,0,0],[1,1,0]],"normals":[[0,0,1]],"uvs":[[4,2],[0,0]],
                 "polys":[[[0,0,0],[1,0,1],[2,0,0]]]}
                """).getAsJsonObject();
        var a = PolygonMesh.read(source, 4, 2, 3, 1);
        var b = PolygonMesh.read(source, 8, 8, 3, 1);
        var joined = a.join(b, 6, 2).toJson();
        assertEquals("[3,1,2]", joined.getAsJsonArray("polys").get(1).getAsJsonArray().get(0).toString());
        assertEquals(.25, joined.getAsJsonArray("uvs").get(2).getAsJsonArray().get(1).getAsDouble());
        assertThrows(IllegalArgumentException.class, () -> a.join(b, 5, 2));
        assertThrows(IllegalArgumentException.class, () -> PolygonMesh.read(source, 4, 2, 3, 0));
        source.getAsJsonArray("normals").remove(0);
        assertThrows(IllegalArgumentException.class, () -> PolygonMesh.read(source, 4, 2, 3, 1));
        assertEquals(1, a.toJson().getAsJsonArray("normals").size());
    }
}
