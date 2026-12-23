/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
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

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ParticleTest {
    @Test void authoredEffectsPreserveExtensionComponentsAndDoNotRequireAGameVersion() throws IOException {
        var document = JsonParser.parseString("""
                {"format_version":"1.10.0","particle_effect":{
                  "description":{"identifier":"demo:spark","basic_render_parameters":{"material":"particles_alpha","texture":"textures/spark"}},
                  "components":{"demo:custom":{"count":7}},"events":{"burst":{"expression":"v.x=1;"}}}}
                """).getAsJsonObject();
        var effect = ParticleDefinition.read(document);
        assertEquals("demo:spark", effect.identifier());
        assertEquals(7, effect.components().getAsJsonObject("demo:custom").get("count").getAsInt());
        assertTrue(effect.events().has("burst"));
        assertTrue(effect.curves().isEmpty());
        document.getAsJsonObject("particle_effect").addProperty("curves", false);
        assertThrows(IOException.class, () -> ParticleDefinition.read(document));
    }

    @Test void curveSizeIsNotAFormatRestriction() throws IOException {
        var nodes = new JsonArray();
        for (int i = 0; i <= 256; i++) nodes.add(i);
        var curve = new JsonObject();
        curve.addProperty("type", "linear");
        curve.addProperty("input", .5);
        curve.add("nodes", nodes);
        var curves = new JsonObject();
        for (int i = 0; i <= 128; i++) curves.add("variable.c" + i, curve);
        var bound = ParticleCurves.<Map<String, Float>>read(curves, (source, fallback) -> fail(),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<String, Float>();
        bound.apply(variables);
        assertEquals(128F, variables.get("c128"));
    }

    @Test void bezierChainUsesSortedTimesAndIgnoresHorizontalRange() throws IOException {
        var document = JsonParser.parseString("""
                {"particle_effect":{"description":{"identifier":"demo:chain"},"components":{},
                  "curves":{"variable.height":{"type":"bezier_chain","input":0.5,"horizontal_range":10,
                    "nodes":{"1":{"value":"4","slope":"0"},"0":{"value":"2","slope":"0"}}}}}}
                """).getAsJsonObject();
        var effect = ParticleDefinition.read(document);
        var curves = ParticleCurves.<Map<String, Float>>read(effect.curves(), (source, fallback) -> fail(),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<String, Float>();
        curves.apply(variables);
        assertEquals(3F, variables.get("height"));
    }

    @Test void laterCurvesReadEarlierVariablesAndEmptyChainsKeepTheirValue() throws IOException {
        var curves = ParticleCurves.<Map<String, Float>>read(JsonParser.parseString("""
                {"v.b":{"type":"bezier","nodes":[0,0,1,1],"input":"a"},
                 "v.a":{"type":"linear","nodes":[0,2],"input":0.25},
                 "variable.c":{"type":"bezier_chain","nodes":{}}}
                """), (source, fallback) -> variables -> variables.getOrDefault(source, fallback),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<>(Map.of("c", 2F));
        curves.apply(variables);
        assertEquals(Map.of("a", .5F, "b", .5F, "c", 2F), variables);
    }

    @Test
    void curveAliasesConflictBeforeAnyHostCodeRuns() {
        var input = JsonParser.parseString("""
                {"v.Speed":{"type":"linear","nodes":["q.start",1]},
                 "VARIABLE.speed":{"type":"linear","nodes":[0,1]}}
                """);
        assertThrows(IOException.class, () -> ParticleCurves.read(input,
                (source, fallback) -> fail("Compiled invalid document"), name -> fail("Bound invalid document")));
    }
}
