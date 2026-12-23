/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UiDefinitionsTest {
    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }

    @Test void appliesNineSliceDefaultsOrAnimationWithoutMutatingSourceMetadata() {
        var source = json("{nineslice_size:[2,3],base_size:[32,64]}");
        var control = new JsonObject();
        UiTextureMetadata.apply(control, source);
        control.getAsJsonArray("base_size").set(0, null);
        assertEquals(32, source.getAsJsonArray("base_size").get(0).getAsInt());
        source.add("meta", new JsonObject());
        var animated = new JsonObject();
        UiTextureMetadata.apply(animated, source);
        assertFalse(animated.has("nineslice_size"));
        assertTrue(animated.getAsJsonObject("aseprite").getAsJsonArray("frames").isEmpty());
    }

    @Test void handlesCyclesAndLongParentChainsWithoutRecursion() {
        var ui = new UiDefinitions();
        var document = json("""
                {"namespace":"hud","a@b":{"visible":true},"b@a":{"text":"cycle"},"c0@a":{}}
                """);
        for (int i = 1; i < 5000; i++) document.add("c" + i + "@c" + (i - 1), new JsonObject());
        ui.add("ui/hud.json", document);
        var control = ui.templates().resolve("hud.c4999");
        assertTrue(control.get("visible").getAsBoolean());
        assertEquals("cycle", control.get("text").getAsString());
    }

    @Test void resolvesOnlyDeclaredPathsAndOverlaysTheSameFileBeforeInheritance() {
        var files = UiDefinitions.paths(json("""
                {"ui_defs":["ui/a.json",7,"other.json","ui/b.json"]}
                """), 4, path -> path.startsWith("ui/"));
        assertEquals(List.of("ui/a.json","ui/b.json"), files);
        var ui = new UiDefinitions();
        ui.add("ui/_global_variables.json", json("{\"$label\":\"Hi\"}"));
        ui.add(files.get(0), json("""
                {"namespace":"hud","base":{"controls":[{"child@common.label":{"text":"$label"}}],"size":[5,8]}}
                """), true, (name, edits) -> fail());
        ui.add(files.get(0), json("""
                {"base":{"modifications":[{"operation":"insert_after","control_name":"child","value":{"extra":{}}}]}}
                """));
        ui.add(files.get(1), json("""
                {"namespace":"custom","derived@hud.base":{"size":[1,2]}}
                """));
        assertEquals("Hi", ui.globals().get("$label").getAsString());
        assertEquals(1, ui.baseTemplates().resolve("hud.base").getAsJsonArray("controls").size());
        var templates = ui.templates();
        var result = templates.resolve("custom.derived");
        assertEquals(2, result.getAsJsonArray("controls").size());
        assertEquals(1, result.getAsJsonArray("size").get(0).getAsInt());
        result.remove("controls");
        assertTrue(templates.resolve("custom.derived").has("controls"));
    }
}
