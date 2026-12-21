package org.cube.converter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.cube.converter.util.element.Direction;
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
        var map = item.getParents().get(0).getCubes().get(0).getUvMap();
        assertEquals("trim", map.getMaterialInstances().get(Direction.NORTH));
        assertEquals("gold", item.getMaterialTextures().put("trim", "iron"));
        var saved = item.compile();
        assertEquals("iron", saved.getAsJsonObject("textures").get("material_trim").getAsString());
        assertEquals("#material_trim", saved.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("up").get("texture").getAsString());
        item.getMaterialTextures().clear();
        var cleared = item.compile();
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
        var cube = item.getParents().get(0).getCubes().get(0);
        cube.getSize().setX(7);
        cube.getUvMap().getUvMap().get(Direction.SOUTH)[0] = 12F;
        var faces = item.compile().getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(JsonParser.parseString("[1,1,8,4]"), faces.getAsJsonObject("up").get("uv"));
        assertEquals(JsonParser.parseString("[2,3,4,5]"), faces.getAsJsonObject("down").get("uv"));
        assertEquals(3F, faces.getAsJsonObject("south").getAsJsonArray("uv").get(0).getAsFloat());
    }

    @Test
    void removingAnImportedBindingKeepsOnlyTheOtherAliases() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"textures":{"NORTH":"stone","layer0":"iron"}}
                """).getAsJsonObject());
        item.getTextures().remove(Direction.NORTH);
        assertEquals(JsonParser.parseString("{\"layer0\":\"iron\"}"), item.compile().get("textures"));
    }

    @Test
    void preservesAbsentAndExplicitEmptyGeometryOnParentReferences() {
        for (String json : new String[]{"{\"parent\":\"block/cube\"}",
                "{\"parent\":\"block/cube\",\"elements\":[],\"groups\":[]}"}) {
            var input = JsonParser.parseString(json).getAsJsonObject();
            var out = JavaItemModel.fromJson(input).compile();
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
        item.getParents().get(0).getCubes().remove(0);
        var children = item.compile().getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children");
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
        var before = parts.get(1).compile();
        parts.get(0).getTextureSize().setX(32);
        source.toJavaItemModel("base", RotationType.POST_1_21_11).getTextureSize().setY(8);
        assertEquals(64, source.getTextureSize().getX());
        assertEquals(64, source.getTextureSize().getY());
        assertEquals(before, parts.get(1).compile());
    }

    @Test
    void addingGroundKeepsImportedGuiAndRemovingGuiIsEffective() {
        var source = JsonParser.parseString("""
                {"parent":"item/generated","display":{"gui":{"scale":[2,2,2]}}}
                """).getAsJsonObject();
        var item = JavaItemModel.fromJson(source);
        item.getDisplay().add("ground", new JsonObject());
        assertEquals(source.getAsJsonObject("display").get("gui"), item.compile().getAsJsonObject("display").get("gui"));
        item.getDisplay().remove("gui");
        assertFalse(item.compile().getAsJsonObject("display").has("gui"));
        assertTrue(source.getAsJsonObject("display").has("gui"));
    }

    @Test
    void preservesNestedOrderAndReindexesElementsAfterEditing() {
        var item = JavaItemModel.fromJson(JsonParser.parseString("""
                {"groups":[{"name":"arm","children":[1,{"name":"hand","color":5,"children":[0]}]}],
                 "elements":[{"from":[0,1,2],"to":[2,2,3],"faces":{"up":{"texture":"#a"}}},
                 {"from":[3,4,5],"to":[5,5,6],"faces":{"east":{"texture":"#b"}}}]}
                """).getAsJsonObject());
        var hand = item.getParents().get(1);
        assertEquals("arm", hand.getParent());
        hand.getCubes().get(0).getPosition().setY(7);
        var saved = item.compile();
        var arm = saved.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children");
        assertEquals(0, arm.get(0).getAsInt());
        var nested = arm.get(1).getAsJsonObject();
        assertEquals(5, nested.get("color").getAsInt());
        int index = nested.getAsJsonArray("children").get(0).getAsInt();
        assertEquals(7, saved.getAsJsonArray("elements").get(index).getAsJsonObject().getAsJsonArray("from").get(1).getAsInt());
        assertEquals(saved, JavaItemModel.fromJson(saved).compile());
    }
}
