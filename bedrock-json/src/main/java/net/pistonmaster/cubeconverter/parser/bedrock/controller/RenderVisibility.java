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

package net.pistonmaster.cubeconverter.parser.bedrock.controller;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.MolangCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.render.RenderArrays;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Compiled actor render references in declaration order. The host owns the MoLang scope. */
public final class RenderVisibility<P, B> {
    @FunctionalInterface
    public interface Compiler<P, E extends Exception> {
        P compile(String expression) throws E;
    }

    public interface Scope<P> {
        void bind(String name, Map<String, ?> values);
        boolean test(P program);
        String value(P program);
    }

    public record Part<B>(B pattern, boolean visible) {}
    public record Layer<B>(String controller, String geometry, boolean body, List<Part<B>> parts) {}
    private record Rule<P, B>(B pattern, P expression) {}
    private record Controller<P, B>(String name, P condition, P geometry, Map<String, List<String>> arrays,
                                    Map<String, P> programs, List<Rule<P, B>> rules) {}

    private final Map<String, String> geometries;
    private final List<Controller<P, B>> controllers;

    private RenderVisibility(Map<String, String> geometries, List<Controller<P, B>> controllers) {
        this.geometries = Map.copyOf(geometries);
        this.controllers = List.copyOf(controllers);
    }

    public record Reference(String name, String condition) {}
    public record Description(Map<String, String> geometries, List<Reference> references) {}

    public static final JsonDecoder<Description> DESCRIPTION = JsonDecoder.recordOf(
            in -> in.raw("geometry") instanceof JsonObject ? in.members("geometry", JsonCodecs.TEXT) : Map.of(),
            MolangCodecs.reference(Reference::new).list().defaulted("render_controllers", List.of()), Description::new);

    public static <P, B, E extends Exception> RenderVisibility<P, B> read(
            JsonObject description, Function<String, JsonObject> lookup, Compiler<P, E> compiler,
            Function<String, B> pattern) throws E {
        return compile(DESCRIPTION.decode(description), name -> {
            var definition = lookup.apply(name);
            return definition == null ? null : BedrockControllerParser.VISIBILITY_FIELDS.decode(definition, name);
        }, compiler, pattern);
    }

    public static <P, B, E extends Exception> RenderVisibility<P, B> compile(
            Description description, Function<String, BedrockControllerParser.Visibility> lookup,
            Compiler<P, E> compiler, Function<String, B> pattern) throws E {
        var controllers = new ArrayList<Controller<P, B>>();
        for (var reference : description.references()) {
            var definition = lookup.apply(reference.name());
            if (definition != null) controllers.add(bind(reference, definition, compiler, pattern));
        }
        return new RenderVisibility<>(description.geometries(), controllers);
    }

    private static <P, B, E extends Exception> Controller<P, B> bind(
            Reference reference, BedrockControllerParser.Visibility definition, Compiler<P, E> compiler,
            Function<String, B> pattern) throws E {
        var arrays = new LinkedHashMap<String, List<String>>();
        var programs = new LinkedHashMap<String, P>();
        for (var array : definition.arrays()) {
            arrays.put(RenderArrays.key(array.name()), array.values());
            for (String source : array.values())
                if (!programs.containsKey(source)) programs.put(source, compiler.compile(source));
        }
        var rules = new ArrayList<Rule<P, B>>();
        for (var rule : definition.rules())
            rules.add(new Rule<>(pattern.apply(rule.pattern()), compiler.compile(rule.expression())));
        return new Controller<>(reference.name(), compiler.compile(reference.condition()),
                definition.geometry() == null ? null : compiler.compile(definition.geometry()), arrays, programs, rules);
    }

    public boolean isEmpty() { return controllers.isEmpty(); }
    private String primary() { return geometries.get("default"); }

    /** Keep secondary layers for renderers without applying their masks to the primary body. */
    public List<Layer<B>> sample(Scope<P> scope, boolean includeLayers) {
        scope.bind("geometry", geometries);
        var selected = new ArrayList<Layer<B>>();
        for (var controller : controllers) {
            scope.bind("array", Map.of());
            if (!scope.test(controller.condition)) continue;
            if (!controller.arrays.isEmpty()) {
                scope.bind("array", RenderArrays.resolve(controller.arrays, source -> scope.value(controller.programs.get(source))));
            }
            String geometry = controller.geometry == null || (!includeLayers && primary() == null)
                    ? null : scope.value(controller.geometry);
            var parts = new ArrayList<Part<B>>();
            boolean body = primary() == null || geometry == null || primary().equals(geometry);
            if (body) {
                for (var rule : controller.rules) parts.add(new Part<>(rule.pattern, scope.test(rule.expression)));
            }
            selected.add(new Layer<>(controller.name, geometry, body, List.copyOf(parts)));
        }
        return List.copyOf(selected);
    }
}
