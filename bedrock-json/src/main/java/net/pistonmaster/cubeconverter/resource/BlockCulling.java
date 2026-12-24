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
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.List;
import java.util.Set;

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

    private static final JsonDecoder<Direction> DIRECTION = BedrockCodecs.DIRECTION;

    private static final JsonDecoder<String> CONDITION = JsonCodecs.STRING.validate(
            Set.of("same_block", "same_block_permutation", "same_culling_layer")::contains,
            "Unknown culling condition");

    private static final JsonDecoder<Rule> RULE = input -> {
        var part = input.field("geometry_part");
        return new Rule(part.get("bone", JsonCodecs.STRING), part.get("cube", JsonCodecs.INT.range(0, Integer.MAX_VALUE), -1),
                part.get("face", DIRECTION, null), input.get("direction", DIRECTION),
                input.get("condition", CONDITION, null), input.get("cull_against_full_and_opaque", JsonCodecs.BOOLEAN, true));
    };

    public static final JsonDecoder<BlockCulling> DECODER = decoder(Integer.MAX_VALUE);

    public static JsonDecoder<BlockCulling> decoder(int maxRules) {
        var rules = RULE.list(0, maxRules);
        return input -> {
            var definition = input.field("minecraft:block_culling_rules");
            return new BlockCulling(definition.field("description").get("identifier", JsonCodecs.STRING),
                    definition.get("rules", rules));
        };
    }

    public static BlockCulling read(JsonObject document) { return DECODER.decode(document); }
}
