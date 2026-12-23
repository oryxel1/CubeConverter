package net.pistonmaster.cubeconverter;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelEditingTest {
    @Test
    void materialBindingsCanBeEditedAndRemovedAfterReopening() {
        var source = JsonParser.parseString("""
                {"textures":{"NORTH":"stone","material_trim":"gold","material_unused":"other"},
                 "elements":[{"from":[0,0,0],"to":[2,2,2],"faces":{
                 "north":{"texture":"#material_trim","tintindex":1},"up":{"texture":"#material_trim"}}}]}
                """).getAsJsonObject();
        var item = JavaItemModel.fromJson(source);
        var map = item.bones().get(0).getCubes().get(0).getUvMap();
        assertEquals("trim", map.getMaterialInstances().get(Direction.NORTH));
        assertEquals("gold", item.materialTextures().put("trim", "iron"));
        var saved = item.toJson();
        assertEquals("iron", saved.getAsJsonObject("textures").get("material_trim").getAsString());
        assertEquals("#material_trim", saved.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("up").get("texture").getAsString());
        item.materialTextures().clear();
        var cleared = item.toJson();
        assertFalse(cleared.getAsJsonObject("textures").has("material_trim"));
        assertTrue(cleared.getAsJsonObject("textures").has("material_unused"));
        var face = cleared.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").getAsJsonObject("north");
        assertEquals("#NORTH", face.get("texture").getAsString());
        assertEquals(1, face.get("tintindex").getAsInt());
        assertEquals("gold", source.getAsJsonObject("textures").get("material_trim").getAsString());
    }

    @Test
    void implicitFacesFollowResizedBoundsUnlessEdited() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"texture_size":[64,32],"elements":[{"from":[2,1,1],"to":[8,5,4],
                 "faces":{"up":{"texture":"#a"},"down":{"texture":"#a","uv":[2,3,4,5]},"south":{"texture":"#a"}}}]}
                """).getAsJsonObject());
        var cube = item.bones().get(0).getCubes().get(0);
        cube.getSize().setX(7);
        cube.getUvMap().getUvMap().get(Direction.SOUTH)[0] = 12F;
        var faces = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(JsonParser.parseString("[1,1,8,4]"), faces.getAsJsonObject("up").get("uv"));
        assertEquals(JsonParser.parseString("[2,3,4,5]"), faces.getAsJsonObject("down").get("uv"));
        assertEquals(3F, faces.getAsJsonObject("south").getAsJsonArray("uv").get(0).getAsFloat());
    }

    @Test
    void removingAnImportedBindingKeepsOnlyTheOtherAliases() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"textures":{"NORTH":"stone","layer0":"iron"}}
                """).getAsJsonObject());
        item.textures().remove(Direction.NORTH);
        assertEquals(JsonParser.parseString("{\"layer0\":\"iron\"}"), item.toJson().get("textures"));
    }

    @Test
    void preservesAbsentAndExplicitEmptyGeometryOnParentReferences() {
        for (String json : new String[]{"{\"parent\":\"block/cube\"}",
                "{\"parent\":\"block/cube\",\"elements\":[],\"groups\":[]}"}) {
            var input = JsonParser.parseString(json).getAsJsonObject();
            var out = JavaItemModel.fromJson(input).toJson();
            assertEquals(input.get("elements"), out.get("elements"));
            assertEquals(input.get("groups"), out.get("groups"));
        }
    }

    @Test
    void deletingAnEarlierCubeDoesNotMoveTheNextCubeAheadOfANestedGroup() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"groups":[{"name":"arm","children":[0,{"name":"hand","children":[]},1]}],
                 "elements":[{"from":[0,1,2],"to":[2,2,3],"faces":{"up":{"texture":"#a"}}},
                 {"from":[3,4,5],"to":[5,5,6],"faces":{"east":{"texture":"#b"}}}]}
                """).getAsJsonObject());
        item.bones().get(0).getCubes().remove(0);
        var children = item.toJson().getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals("hand", children.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals(0, children.get(1).getAsInt());
    }

    @Test
    void editingAnExportDoesNotRescaleTheSourceOrSiblingUvs() {
        var source = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"a","cubes":[
                {"size":[4,4,4],"uv":[0,0]},{"size":[4,4,4],"uv":[4,4]}]}]}]}
                """).get(0);
        var parts = source.toJavaMultiItemModel("base");
        var before = parts.get(1).toJson();
        parts.get(0).textureSize().setX(32);
        source.toJavaItemModel("base", ItemExportOptions.MODERN).textureSize().setY(8);
        assertEquals(64, source.textureSize().getX());
        assertEquals(64, source.textureSize().getY());
        assertEquals(before, parts.get(1).toJson());
    }

    @Test
    void addingGroundKeepsImportedGuiAndRemovingGuiIsEffective() {
        var source = JsonParser.parseString("""
                {"parent":"item/generated","display":{"gui":{"scale":[2,2,2]}}}
                """).getAsJsonObject();
        var item = JavaItemModel.fromJson(source);
        item.display().add("ground", new JsonObject());
        assertEquals(source.getAsJsonObject("display").get("gui"), item.toJson().getAsJsonObject("display").get("gui"));
        item.display().remove("gui");
        assertFalse(item.toJson().getAsJsonObject("display").has("gui"));
        assertTrue(source.getAsJsonObject("display").has("gui"));
    }

    @Test
    void preservesNestedOrderAndReindexesElementsAfterEditing() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"groups":[{"name":"arm","children":[1,{"name":"hand","color":5,"children":[0]}]}],
                 "elements":[{"from":[0,1,2],"to":[2,2,3],"faces":{"up":{"texture":"#a"}}},
                 {"from":[3,4,5],"to":[5,5,6],"faces":{"east":{"texture":"#b"}}}]}
                """).getAsJsonObject());
        var hand = item.bones().get(1);
        assertEquals("arm", hand.getParent());
        hand.getCubes().get(0).getPosition().setY(7);
        var saved = item.toJson();
        var arm = saved.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals(0, arm.get(0).getAsInt());
        var nested = arm.get(1).getAsJsonObject();
        assertEquals(5, nested.get("color").getAsInt());
        int index = nested.getAsJsonArray("children").get(0).getAsInt();
        assertEquals(7, saved.getAsJsonArray("elements").get(index).getAsJsonObject().getAsJsonArray("from").get(1).getAsInt());
        assertEquals(saved, JavaItemModel.fromJson(saved).toJson());
    }

    @Test void editingRotationPreservesUnknownFieldsAndExactBoundsWithoutRestoringDeletedFields() {
        var input = JsonParser.parseString("""
                {"elements":[{"from":[0.123456789,0,0],"to":[2,2,2],"rotation":{"origin":[9,1,7],
                 "axis":"y","angle":22.5,"rescale":true,"extra":{"v":1}},
                 "faces":{"north":{"texture":"#layer0","rotation":90,"tintindex":4}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(input);
        var cube = model.bones().get(0).getCubes().get(0);
        cube.getRotation().setX(10);
        cube.getUvMap().getUvRotation().clear();
        var element = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals("0.123456789", element.getAsJsonArray("from").get(0).getAsString());
        var rotation = element.getAsJsonObject("rotation");
        assertFalse(rotation.has("axis"));
        assertTrue(rotation.get("rescale").getAsBoolean());
        assertEquals(1, rotation.getAsJsonObject("extra").get("v").getAsInt());
        assertEquals(JsonParser.parseString("[9,1,7]"), rotation.get("origin"));
        var face = element.getAsJsonObject("faces").getAsJsonObject("north");
        assertFalse(face.has("rotation"));
        assertEquals(4, face.get("tintindex").getAsInt());
        rotation.getAsJsonObject("extra").remove("v");
        assertTrue(input.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("rotation").getAsJsonObject("extra").has("v"));
    }

    @Test void nestedGroupsRespectDepthLimitAndFirstOwnerForRepeatedReferences() {
        var input = JsonParser.parseString("""
                {"elements":[{"faces":{"north":{}}}],"groups":[{"name":"first","children":[-1,8,0]},
                 {"name":"second","children":[0]}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(input);
        assertEquals(1, model.bones().get(0).getCubes().size());
        assertTrue(model.bones().get(1).getCubes().isEmpty());

        var nested = input.getAsJsonArray("groups").get(0).getAsJsonObject();
        for (int i = 1; i < 128; i++) {
            var next = new JsonObject();
            var children = new JsonArray();
            children.add(next);
            nested.add("children", children);
            nested = next;
        }
        assertDoesNotThrow(() -> JavaItemModel.fromJson(input));
        nested.add("children", JsonParser.parseString("[{}]"));
        assertThrows(IllegalArgumentException.class, () -> JavaItemModel.fromJson(input));
    }

    @Test void customDisplayContextsAndFaceExtensionsStayDetachedAcrossEdits() {
        var source = JsonParser.parseString("""
                {"display":{"mod:pose":{"scale":[0.123456789,2,3]}},"elements":[{"faces":{
                 "up":{"uv":[0,0,1,1],"texture":"#top","custom":{"key":"value"}}}}]}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(source);
        var uv = model.bones().get(0).getCubes().get(0).getUvMap();
        uv.getUvRotation().put(Direction.UP, 90F);
        var output = model.toJson();
        assertEquals(source.get("display"), output.get("display"));
        var face = output.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces").getAsJsonObject("up");
        assertEquals(90, face.get("rotation").getAsInt());
        assertEquals("#top", face.get("texture").getAsString());
        face.getAsJsonObject("custom").remove("key");
        assertEquals("value", model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("up").getAsJsonObject("custom").get("key").getAsString());
    }
}
