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
package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Rules in authored order. The selected face and the neighbor direction are independent. */
public record BlockCulling(String identifier, List<Rule> rules) {
    public BlockCulling {
        rules = List.copyOf(rules);
    }

    public record Rule(String bone, int cube, Direction face, Direction direction, String condition,
                       boolean cullAgainstFullAndOpaque) {
        public boolean matches(String boneName, int cubeIndex, Direction cubeFace) {
            return bone.equals(boneName) && (cube == -1 || cube == cubeIndex) && (face == null || face == cubeFace);
        }
    }

    public List<Rule> matching(BlockExporter.Source source, Direction face) {
        return rules.stream().filter(rule -> rule.matches(source.bone(), source.cube(), face)).toList();
    }

    public static BlockCulling read(JsonObject document) {
        var definition = document.getAsJsonObject("minecraft:block_culling_rules");
        var rules = new ArrayList<Rule>();
        for (var element : definition.getAsJsonArray("rules")) {
            var rule = element.getAsJsonObject();
            var part = rule.getAsJsonObject("geometry_part");
            int cube = part.has("cube") ? part.get("cube").getAsBigDecimal().intValueExact() : -1;
            if (cube < -1) throw new IllegalArgumentException("Invalid culling cube index");
            rules.add(new Rule(part.get("bone").getAsString(), cube,
                    part.has("face") ? direction(part, "face") : null, direction(rule, "direction"),
                    rule.has("condition") ? rule.get("condition").getAsString() : null,
                    !rule.has("cull_against_full_and_opaque") || rule.get("cull_against_full_and_opaque").getAsBoolean()));
        }
        return new BlockCulling(definition.getAsJsonObject("description").get("identifier").getAsString(), rules);
    }

    private static Direction direction(JsonObject object, String field) {
        return Direction.valueOf(object.get(field).getAsString().toUpperCase(Locale.ROOT));
    }
}
