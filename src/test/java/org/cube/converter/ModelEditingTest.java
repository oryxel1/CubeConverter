package org.cube.converter;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.model.impl.java.JavaItemModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModelEditingTest {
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
