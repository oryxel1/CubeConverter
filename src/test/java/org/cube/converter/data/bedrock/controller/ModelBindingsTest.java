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
package org.cube.converter.data.bedrock.controller;

import org.cube.converter.data.bedrock.BedrockEntityData;
import org.cube.converter.data.bedrock.controller.BedrockRenderController;
import org.cube.converter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ModelBindingsTest {

    @Test
    void variantBannersSharingGeometryUseTheSameFirstAliasAsTheDisplay() {
        final var geometries = new LinkedHashMap<String, String>();
        geometries.put("small", "geometry.banner");
        geometries.put("large", "geometry.banner");
        final var entity = new BedrockEntityData("example:banner", null, entity().getControllers(), Map.of(), Map.of(),
                Map.of("red", "textures/red", "blue", "textures/blue"), geometries);
        final var controller = controller("query.variant", "query.variant");
        assertEquals(Set.of(new ModelBindings.Binding("small", "red"),
                new ModelBindings.Binding("small", "blue")), ModelBindings.collect(entity, ignored -> controller));
    }

    @Test
    void sharedTexturesRemainReachableThroughTheFirstTextureAlias() {
        final var textures = new LinkedHashMap<String, String>();
        textures.put("blue", "textures/banner");
        textures.put("red", "textures/banner");
        final var entity = new BedrockEntityData("example:banner", null, entity().getControllers(), Map.of(), Map.of(),
                textures, entity().getGeometries());
        final var controller = controller("query.variant", "query.variant");
        assertEquals(Set.of(new ModelBindings.Binding("small", "blue"),
                new ModelBindings.Binding("large", "blue")), ModelBindings.collect(entity, ignored -> controller));
    }

    @Test
    void matchingPropertySelectorsRetainOnlyTheirPairedModelsAndTextures() {
        final var controller = controller("query.property('example:index')", "q.property('example:index')");
        final var bindings = ModelBindings.collect(entity(), ignored -> controller);
        assertEquals(Set.of(new ModelBindings.Binding("small", "red"),
                new ModelBindings.Binding("large", "blue")), bindings);
    }

    @Test
    void independentQueriesPreserveCrossedModelAndTextureSelections() {
        final var controller = controller("query.variant", "query.mark_variant");
        final var bindings = ModelBindings.collect(entity(), ignored -> controller);
        assertEquals(4, bindings.size());
        assertTrue(bindings.contains(new ModelBindings.Binding("small", "blue")));
        assertTrue(bindings.contains(new ModelBindings.Binding("large", "red")));
    }

    @Test
    void equalRandomExpressionsStillPermitIndependentSelections() {
        final var controller = controller("math.random(0,1)", "math.random(0,1)");
        assertEquals(4, ModelBindings.collect(entity(), ignored -> controller).size());
    }

    @Test
    void anUnresolvedControllerPreservesTheConservativeAliasCombinations() {
        final var bindings = ModelBindings.collect(entity(), ignored -> null);
        assertEquals(9, bindings.size());
        assertTrue(bindings.contains(new ModelBindings.Binding("unused", "unused")));
    }

    private static BedrockEntityData entity() {
        return new BedrockEntityData("example:actor", null,
                List.of(new BedrockEntityData.RenderController("controller.render.example", "")), Map.of(), Map.of(),
                Map.of("red", "textures/red", "blue", "textures/blue", "unused", "textures/unused"),
                Map.of("small", "geometry.small", "large", "geometry.large", "unused", "geometry.unused"));
    }

    private static BedrockRenderController controller(final String geometryIndex, final String textureIndex) {
        return BedrockControllerParser.parse("""
                {"render_controllers":{"controller.render.example":{
                  "geometry":"Array.geometries[%s]","textures":["Array.textures[%s]"],
                  "arrays":{"geometries":{"Array.geometries":["Geometry.small","Geometry.large"]},
                            "textures":{"Array.textures":["Texture.red","Texture.blue"]}}
                }}}
                """.formatted(geometryIndex, textureIndex)).get(0);
    }

}
