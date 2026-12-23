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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

public final class UiBindings {

    private final BiFunction<String, Function<String, JsonElement>, JsonElement> evaluate;

    public UiBindings() { this(UiExpressions::evaluate); }

    public UiBindings(BiFunction<String, Function<String, JsonElement>, JsonElement> evaluate) {
        this.evaluate = evaluate;
    }

    public void declarations(final JsonObject control, final Map<String, JsonElement> values) {
        for (final Map.Entry<String, JsonElement> entry : control.entrySet()) {
            if (entry.getKey().startsWith("$")) {
                final String key = entry.getKey();
                if (entry.getValue().isJsonPrimitive() && key.equals(entry.getValue().getAsString())) {
                    continue; // A self-forwarding declaration retains its enclosing exact value or default.
                }
                // Keep defaults separate: an exact value in any enclosing scope takes precedence.
                values.put(key, entry.getValue());
            }
        }
        if (control.has("variables")) {
            final JsonElement variableSets = control.get("variables");
            final List<JsonElement> sets = variableSets.isJsonArray() ? variableSets.getAsJsonArray().asList() : List.of(variableSets);
            for (final JsonElement set : sets) {
                final JsonObject variables = set.getAsJsonObject();
                if (!variables.has("requires") || UiExpressions.truth(resolveValue(variables.get("requires"), values, 0))) {
                    variables.entrySet().stream().filter(entry -> entry.getKey().startsWith("$"))
                            .forEach(entry -> values.put(entry.getKey(), entry.getValue()));
                }
            }
        }
    }

    public JsonElement resolveValue(final JsonElement value, final Map<String, JsonElement> values, final int depth) {
        return resolveValue(value, values, depth, false);
    }

    /** Property data expands variables and expressions but retains binding names and aggregate values. */
    public JsonElement resolveValue(final JsonElement value, final Map<String, JsonElement> values, final int depth, final boolean propertyData) {
        return resolveValue(value, values, depth, propertyData, true);
    }

    /**
     * Resolves a controls array without copying its child declarations. Every caller only reads them as overrides,
     * which merge copies into the child's control. Copying each subtree at every level made HUD resolution
     * quadratic in its depth.
     */
    public JsonElement resolveControls(final JsonElement value, final Map<String, JsonElement> values) {
        return resolveValue(value, values, 0, false, false);
    }

    public JsonElement resolveValue(final JsonElement value, final Map<String, JsonElement> values, final int depth,
                                            final boolean propertyData, final boolean copy) {
        if (depth > 32) {
            throw new IllegalArgumentException("Recursive UI variable");
        }
        if (value == null || value.isJsonNull()) {
            return JsonNull.INSTANCE;
        }
        if (value.isJsonArray() && !propertyData) {
            final JsonArray result = new JsonArray();
            for (final JsonElement entry : value.getAsJsonArray()) {
                result.add(resolveValue(entry, values, depth + 1, false, copy));
            }
            return result;
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return copy ? value.deepCopy() : value;
        }
        final String text = value.getAsString();
        if (text.startsWith("$") || !propertyData && text.startsWith("#")) {
            final JsonElement source = values.containsKey(text) ? values.get(text) : values.get(text + "|default");
            if (source == null) {
                return JsonNull.INSTANCE;
            }
            if (text.startsWith("#")) {
                return source; // Binding data is literal, even when a player label starts with an operator.
            }
            if (source == value) {
                throw new IllegalArgumentException("Recursive UI variable " + text);
            }
            return resolveValue(source, values, depth + 1, propertyData, copy);
        }
        if (text.startsWith("(")) {
            return evaluate.apply(text, key -> resolveValue(new JsonPrimitive(key), values, depth + 1));
        }
        return value;
    }

    /**
     * A collection name expands variables but is otherwise literal: native screens name controller collections with a
     * leading #, such as the enchanting table's #enchant_buttons, which is not a binding.
     */
    public JsonElement collectionName(final JsonElement value, final Map<String, JsonElement> values) {
        return resolveValue(value, values, 0, true);
    }

    public String bindingName(final JsonObject binding, final String key, final Map<String, JsonElement> values) {
        String name = UiDefinitions.string(binding, key);
        for (int depth = 0; name.startsWith("$") || name.startsWith("("); depth++) {
            if (depth >= 32) {
                throw new IllegalArgumentException("Recursive UI binding name");
            }
            if (name.startsWith("(")) {
                // Vanilla dropdowns name their source control as ($dropdown_name); variables are fixed at creation.
                final boolean[] runtime = {false};
                final JsonElement value = evaluate.apply(name, reference -> {
                    if (reference.startsWith("$") && (values.containsKey(reference) || values.containsKey(reference + "|default"))) {
                        return values.containsKey(reference) ? values.get(reference) : values.get(reference + "|default");
                    }
                    runtime[0] = true;
                    return JsonNull.INSTANCE;
                });
                return runtime[0] || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() ? name : value.getAsString();
            }
            final JsonElement value = values.containsKey(name) ? values.get(name) : values.get(name + "|default");
            name = UiExpressions.text(value);
        }
        return name;
    }

    /**
     * Reads a binding's source the way native reads {@code binding_name} and {@code source_property_name}. A source is a
     * {@code #} property or an expression that reads one. Native evaluates a constant expression once and reads a string
     * result again as the source. Any other constant result or plain name selects no source, so the binding never updates
     * its target and the authored default remains.
     */
    public String bindingSource(final JsonObject binding, final Map<String, JsonElement> values) {
        String source = UiDefinitions.string(binding, binding.has("source_property_name") ? "source_property_name" : "binding_name");
        for (int depth = 0; ; depth++) {
            if (depth >= 32) {
                throw new IllegalArgumentException("Recursive UI binding source");
            }
            if (source.startsWith("$")) {
                source = UiExpressions.text(values.containsKey(source) ? values.get(source) : values.get(source + "|default"));
                continue;
            }
            if (!source.startsWith("(")) {
                return source.startsWith("#") ? source : "";
            }
            final boolean[] referenced = {false};
            final boolean[] variables = {false};
            final JsonElement value;
            try {
                value = evaluate.apply(source, key -> {
                    // Variables are fixed when the control is created, as in vanilla's ('#' + $dropdown_name).
                    final JsonElement variable = key.startsWith("$")
                            ? values.containsKey(key) ? values.get(key) : values.get(key + "|default") : null;
                    // A variable naming a property, such as $button_text = "#form_button_text", reads
                    // that property when the binding updates.
                    if (variable != null && !(variable.isJsonPrimitive() && variable.getAsJsonPrimitive().isString()
                            && (variable.getAsString().startsWith("#") || variable.getAsString().startsWith("$")))) {
                        variables[0] = true;
                        return variable;
                    }
                    referenced[0] = true;
                    return JsonNull.INSTANCE;
                });
            } catch (final IllegalArgumentException probeFailure) {
                // The probe reads every reference as null; (#value / $divisor) then divides zero by zero. The real
                // evaluation supplies those values, so a referencing source is never a constant.
                if (referenced[0]) {
                    return source;
                }
                throw probeFailure;
            }
            if (referenced[0]) {
                return source;
            }
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                // A variable-only value such as ($count * 1) still binds through the expression itself.
                return variables[0] ? source : "";
            }
            source = value.getAsString();
        }
    }

    public String substitute(final String reference, final Map<String, JsonElement> values) {
        String result = reference;
        int search = 0;
        for (int count = 0; count < 32; count++) {
            final int start = result.indexOf('$', search);
            if (start < 0) {
                break;
            }
            int end = start + 1;
            while (end < result.length() && (Character.isLetterOrDigit(result.charAt(end)) || result.charAt(end) == '_')) {
                end++;
            }
            final String replacement = UiExpressions.text(resolveValue(new JsonPrimitive(result.substring(start, end)), values, 0));
            if (replacement.isEmpty()) {
                // Instance names are opaque identities. An unresolved instance name does not change its explicit template.
                if (result.indexOf('@') >= end) {
                    search = end;
                    continue;
                }
                throw new IllegalArgumentException("Missing UI control variable " + result.substring(start, end));
            }
            result = result.substring(0, start) + replacement + result.substring(end);
            search = start;
        }
        return result.startsWith("@") ? result.substring(1) : result;
    }

}
