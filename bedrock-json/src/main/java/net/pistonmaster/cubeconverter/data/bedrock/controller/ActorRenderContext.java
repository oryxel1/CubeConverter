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
package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.render.RenderArrays;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Optional MoLang integration. Each actor keeps its own scope and compiled expressions. */
public final class ActorRenderContext {
    public record Model(String key, String geometry, String texture) {}
    public record Selection(BedrockRenderController controller, String geometry, List<String> textures,
                            Map<String, String> materials, float lightMultiplier) {}

    private final BedrockActorData actor;
    private final MoLangEngine.CompiledExpressions expressions;
    private final Map<String, String> geometries;
    private final Map<String, String> textures;

    public ActorRenderContext(BedrockActorData actor, MoLangEngine.CompiledExpressions expressions, Scope scope) {
        this.actor = actor;
        this.expressions = expressions;
        var resources = actor.resources();
        geometries = bind(scope, "geometry", resources.geometries());
        textures = bind(scope, "texture", resources.textures());
        bind(scope, "material", resources.materials());
    }

    private static Map<String, String> bind(Scope scope, String name, Map<String, String> aliases) {
        var binding = new MutableObjectBinding();
        var inverse = new HashMap<String, String>();
        aliases.forEach((key, value) -> {
            binding.set(key, Value.of(value));
            inverse.putIfAbsent(value, key);
        });
        binding.block();
        scope.set(name, binding);
        return inverse;
    }

    public String key(String geometry, String texture) {
        String model = geometries.get(geometry);
        String image = textures.get(texture);
        return model == null || image == null ? null : model + "_" + image;
    }

    /** Run pre-animation once before selecting models. The host can report a bad script and continue. */
    public List<Model> frame(Scope scope, Map<String, BedrockRenderController> controllers,
                             BiConsumer<String, Exception> report) throws IOException {
        try {
            expressions.runPreAnimation(scope, actor.scripts().preAnimation());
        } catch (IOException error) {
            report.accept("pre_animation", error);
        }
        return models(scope, controllers, report);
    }

    /** Resolve all texture passes without evaluating material or lighting expressions. */
    public List<Model> models(Scope scope, Map<String, BedrockRenderController> controllers,
                              BiConsumer<String, Exception> invalidCondition) throws IOException {
        var models = new ArrayList<Model>();
        for (var selection : evaluate(scope, controllers, false, invalidCondition)) {
            for (String texture : selection.textures()) {
                String key = key(selection.geometry(), texture);
                if (key != null) models.add(new Model(key, selection.geometry(), texture));
            }
        }
        return models;
    }

    public List<Selection> evaluate(Scope scope, Map<String, BedrockRenderController> controllers, boolean shading,
                                    BiConsumer<String, Exception> invalidCondition) throws IOException {
        var result = new ArrayList<Selection>();
        for (var reference : actor.controllers()) {
            var controller = controllers.get(reference.identifier());
            if (controller == null) continue;
            try {
                if (!reference.condition().isBlank() && !expressions.eval(scope, reference.condition()).getAsBoolean()) continue;
            } catch (IOException | RuntimeException error) {
                invalidCondition.accept(reference.identifier(), error);
                continue;
            }
            var geometryScope = arrays(expressions, scope, controller.geometries());
            var textureScope = arrays(expressions, scope, controller.textures());
            Map<String, String> materials = shading ? materials(expressions, scope, controller) : Map.of();
            float light = shading ? (float) expressions.eval(scope, controller.lightColorMultiplierExpression()).getAsNumber() : 1F;
            String geometry = expressions.eval(geometryScope, controller.geometryExpression()).getAsString();
            var images = new ArrayList<String>();
            for (String source : controller.textureExpressions()) {
                images.add(expressions.eval(textureScope, source).getAsString());
            }
            result.add(new Selection(controller, geometry, List.copyOf(images), materials, light));
        }
        return result;
    }

    public static Map<String, String> materials(MoLangEngine.CompiledExpressions expressions, Scope scope,
                                                BedrockRenderController controller) throws IOException {
        var materialScope = arrays(expressions, scope, controller.materials());
        var materials = new LinkedHashMap<String, String>();
        for (var assignment : controller.materialAssignments()) {
            String material = expressions.eval(materialScope, assignment.expression()).getAsString();
            // The final declaration sets both priority and value.
            materials.remove(assignment.pattern());
            materials.put(assignment.pattern(), material);
        }
        return Collections.unmodifiableMap(materials);
    }

    private static Scope arrays(MoLangEngine.CompiledExpressions expressions, Scope scope,
                                List<BedrockRenderController.Array> arrays) throws IOException {
        var definitions = new LinkedHashMap<String, List<String>>();
        for (var array : arrays) definitions.put(RenderArrays.key(array.name()), array.values());
        var binding = new MutableObjectBinding();
        RenderArrays.resolve(definitions, source -> expressions.eval(scope, source).getAsString())
                .forEach((name, values) -> binding.set(name, Value.of(values)));
        binding.block();
        Scope copy = scope.copy();
        copy.set("array", binding);
        return copy;
    }
}
