package net.pistonmaster.cubeconverter;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JavaImportTest {
    @Test
    void keepsTheAxisOfAnUnrotatedJavaElementUntilEdited() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"elements":[{"rotation":{"axis":"y","angle":0},"faces":{"north":{"texture":"#x"}}}]}
                """).getAsJsonObject());
        var rotation = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation");
        assertEquals("y", rotation.get("axis").getAsString());
        assertEquals(0F, rotation.get("angle").getAsFloat());
        item.bones().get(0).getCubes().get(0).getRotation().setX(10);
        assertEquals("x", item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("rotation").get("axis").getAsString());
    }

    @Test
    void addsTheFirstFaceToAnElementWithNoAuthoredFaces() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[2,2,2],"shade":false}]}
                """).getAsJsonObject());
        var cube = item.bones().get(0).getCubes().get(0);
        cube.getUvMap().getUvMap().put(Direction.NORTH, new Float[]{0F, 0F, 2F, 2F});
        item.textures().put(Direction.NORTH, "test:stone");
        var element = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertFalse(element.get("shade").getAsBoolean());
        assertEquals("#NORTH", element.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
    }

    @Test
    void materialBindingOverridesOnlyTheSelectedImportedTexture() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"elements":[{"from":[0,0,0],"to":[2,2,2],"faces":{
                  "north":{"texture":"#old","tintindex":2},"south":{"texture":"#old"}}}]}
                """).getAsJsonObject());
        var cube = item.bones().get(0).getCubes().get(0);
        cube.getUvMap().getMaterialInstances().put(Direction.NORTH, "trim");
        item.materialTextures().put("trim", "test:gold");
        var faces = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals("#material_trim", faces.getAsJsonObject("north").get("texture").getAsString());
        assertEquals(2, faces.getAsJsonObject("north").get("tintindex").getAsInt());
        assertEquals("#old", faces.getAsJsonObject("south").get("texture").getAsString());
        item.materialTextures().clear();
        var restored = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals("#old", restored.getAsJsonObject("north").get("texture").getAsString());
    }

    @Test
    void keepsExactFractionalBoundsUntilTheCubeMoves() {
        var source = JsonParser.parseString("""
                {"elements":[{"from":[-14.637835,1,2],"to":[-13.340537,3,4],"faces":{"up":{"texture":"#skin"}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(source);
        var original = source.getAsJsonArray("elements").get(0).getAsJsonObject();
        var current = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(original.get("from"), current.get("from"));
        assertEquals(original.get("to"), current.get("to"));
        model.bones().get(0).getCubes().get(0).getPosition().setY(8);
        var moved = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(8F, moved.getAsJsonArray("from").get(1).getAsFloat());
    }

    @Test
    void importsNamedTexturesGroupedAndUngroupedElementsAndEditablePoses() {
        var source = JsonParser.parseString("""
                {"texture_size":[64,32],"textures":{"skin":"test:skin"},"ambientocclusion":false,
                 "groups":[{"name":"arm","origin":[7,2,9],"children":[0]}],
                 "elements":[{"from":[2,1,3],"to":[6,4,8],"rotation":{"axis":"y","angle":22.5,"origin":[5,2,7],"rescale":true},
                   "faces":{"east":{"texture":"#skin","uv":[12,4,2,6],"rotation":90,"tintindex":1}}},
                   {"from":[1,2,3],"to":[4,5,6],"rotation":{"x":4,"y":3,"z":1},
                   "faces":{"up":{"texture":"#skin"}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(source);
        var arm = model.bones().get(0);
        assertEquals("arm", arm.getName());
        assertEquals(-1F, arm.getPivot().getX());
        var cube = arm.getCubes().get(0);
        assertEquals(22.5F, cube.getRotation().getY());
        cube.getRotation().setY(-22.5F);
        var out = model.toJson();
        assertFalse(out.get("ambientocclusion").getAsBoolean());
        assertEquals(source.get("textures"), out.get("textures"));
        var first = out.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(source.getAsJsonArray("elements").get(0).getAsJsonObject().get("faces"), first.get("faces"));
        assertEquals(-22.5F, first.getAsJsonObject("rotation").get("angle").getAsFloat());
        assertTrue(first.getAsJsonObject("rotation").get("rescale").getAsBoolean());
        var second = out.getAsJsonArray("elements").get(1).getAsJsonObject();
        assertEquals(4F, second.getAsJsonObject("rotation").get("x").getAsFloat());
        assertEquals(JsonParser.parseString("[1,3,4,6]"), second.getAsJsonObject("faces").getAsJsonObject("up").get("uv"));
        assertEquals(out, JavaItemModel.fromJson(out).toJson());
    }

    @Test
    void previewFollowsEditedMaterialsWithoutFlatteningAuthoredAliases() {
        var input = JsonParser.parseString("""
                {"textures":{"layer0":"#material_trim","material_trim":"test:gold","a":"#b","b":"#a"},
                 "elements":[{"faces":{"up":{"texture":"#layer0"},"north":{"texture":"#material_trim"},
                 "west":{"texture":"#a"},"east":{"texture":"#missing"}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(input);
        var cube = model.bones().get(0).getCubes().get(0);
        model.materialTextures().put("trim", "test:silver");
        assertEquals("test:silver", model.resolvedTexture(cube, Direction.UP));
        assertEquals("test:silver", model.resolvedTexture(cube, Direction.NORTH));
        assertEquals("#a", model.resolvedTexture(cube, Direction.WEST));
        assertEquals("missing", model.resolvedTexture(cube, Direction.EAST));
        var exported = model.toJson();
        assertEquals("#layer0", exported.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("up").get("texture").getAsString());
        assertEquals("test:gold", input.getAsJsonObject("textures").get("material_trim").getAsString());
    }

    @Test
    void switchingRotationRepresentationRemovesOnlyOwnedFields() {
        var input = JsonParser.parseString("""
                {"elements":[{"rotation":{"axis":"y","angle":30,"rescale":true},"faces":{"north":{"texture":"#x"}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(input);
        model.bones().get(0).getCubes().get(0).getRotation().setX(12);
        var rotation = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation");
        assertFalse(rotation.has("axis"));
        assertFalse(rotation.has("angle"));
        assertTrue(rotation.get("rescale").getAsBoolean());
        assertEquals(12F, rotation.get("x").getAsFloat());
    }
}
