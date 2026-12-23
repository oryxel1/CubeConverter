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
import com.google.gson.JsonObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Layer JSON UI declarations in load order, then resolve only the templates a screen requests. */
public final class UiDefinitions {
    public record Definition(JsonObject value, String parent) {}

    private final Map<String, Definition> definitions = new LinkedHashMap<>();
    private final Map<String, Definition> baseDefinitions = new LinkedHashMap<>();
    private final Map<String, Map<String, JsonObject>> fileDeclarations = new HashMap<>();
    private final Map<String, JsonElement> globals = new HashMap<>();
    private final Map<String, String> fileNamespaces = new HashMap<>();
    private final int maxNodes;
    private final int maxDefinitions;
    private final int maxNamespaceLength;

    public UiDefinitions() { this(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE); }

    public UiDefinitions(int maxNodes, int maxDefinitions, int maxNamespaceLength) {
        this.maxNodes = maxNodes;
        this.maxDefinitions = maxDefinitions;
        this.maxNamespaceLength = maxNamespaceLength;
    }

    /** Return declared paths in file order. The host chooses which paths it accepts. */
    public static List<String> paths(JsonObject manifest, int maxPaths, Predicate<String> accept) {
        var entries = manifest.get("ui_defs");
        if (!(entries instanceof JsonArray array) || array.size() > maxPaths) return List.of();
        var paths = new ArrayList<String>();
        for (var entry : array) {
            if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString() && accept.test(entry.getAsString()))
                paths.add(entry.getAsString());
        }
        return List.copyOf(paths);
    }

    /** Read-only views of the accepted documents. Use a snapshot for isolation during resolution. */
    public Map<String, Definition> definitions() { return Collections.unmodifiableMap(definitions); }
    public Map<String, JsonElement> globals() { return Collections.unmodifiableMap(globals); }
    public Templates templates() { return new Templates(definitions); }
    public Templates baseTemplates() { return new Templates(baseDefinitions); }

    public boolean add(String path, JsonObject document) {
        return add(path, document, false, (identity, edits) -> {});
    }

    public boolean add(String path, JsonObject document, boolean base, BiConsumer<String, JsonElement> edits) {
        if (path.equals("ui/_global_variables.json")) {
            document.entrySet().forEach(entry -> globals.put(entry.getKey(), entry.getValue()));
            return true;
        }
        String declared = string(document, "namespace");
        String namespace = declared.isEmpty() ? fileNamespaces.getOrDefault(path, "") : declared;
        if (namespace.isEmpty() || namespace.length() > maxNamespaceLength) return false;
        fileNamespaces.put(path, namespace);
        for (var entry : document.entrySet()) {
            if (entry.getValue() instanceof JsonObject declaration)
                loadDefinition(path, namespace, entry.getKey(), declaration, base, edits);
        }
        return true;
    }

    public static void withoutOmittedArrayValues(final JsonElement element) {
        if (element.isJsonObject()) {
            element.getAsJsonObject().entrySet().forEach(entry -> withoutOmittedArrayValues(entry.getValue()));
        } else if (element.isJsonArray()) {
            final JsonArray array = element.getAsJsonArray();
            array.asList().removeIf(JsonElement::isJsonNull);
            array.forEach(UiDefinitions::withoutOmittedArrayValues);
        }
    }

    private void loadDefinition(final String file, final String namespace, final String reference, final JsonObject declaration,
                                final boolean base, final BiConsumer<String, JsonElement> edits) {
        final String[] name = reference.split("@", 2);
        final String identity = namespace + "." + name[0];
        final String parent = name.length == 2 ? (name[1].contains(".") ? name[1] : namespace + "." + name[1]) : null;
        final Map<String, JsonObject> local = this.fileDeclarations.computeIfAbsent(file, ignored -> new HashMap<>());
        final JsonObject lower = local.get(identity);
        JsonObject own = new JsonObject();
        if (lower != null) {
            for (final var entry : lower.entrySet()) {
                own.add(entry.getKey(), entry.getValue());
            }
        }
        for (final var entry : declaration.entrySet()) {
            own.add(entry.getKey(), entry.getValue());
        }
        JsonObject overlay = declaration;
        boolean consumed = false;
        // Native file-layer modifications edit a previous declaration's own arrays, before inheritance.
        // New declarations ignore them; declarations from another file are not that previous declaration.
        // Instance/path overrides still operate on their selected control during expansion.
        if (!name[0].contains("/") && declaration.has("modifications")) {
            edits.accept(identity, declaration.get("modifications"));
            final JsonObject modified = own.deepCopy();
            try {
                applyModifications(modified);
                overlay = declaration.deepCopy();
                overlay.remove("modifications");
                if (lower != null) {
                    for (final JsonElement entry : declaration.getAsJsonArray("modifications")) {
                        final String array = string(entry.getAsJsonObject(), "array_name");
                        final String target = array.isEmpty() ? "controls" : array;
                        if (modified.has(target)) {
                            overlay.add(target, modified.get(target).deepCopy());
                        }
                    }
                    own = modified;
                } else {
                    own.remove("modifications");
                }
                consumed = true;
            } catch (final RuntimeException unsupported) {
                // Keep invalid/unsupported operations for resolution to reject, rather than admitting the scene.
            }
        }
        overlayDefinition(this.definitions, identity, parent, overlay, consumed);
        if (base) {
            overlayDefinition(this.baseDefinitions, identity, parent, overlay, consumed);
        }
        // Published declarations are immutable. Retain each file's own fields as views of those values,
        // rather than another complete copy of every built-in control tree. Modifications copy before editing.
        final JsonObject published = this.definitions.get(identity).value;
        boolean sameFields = own.size() == published.size();
        for (final var entry : own.entrySet()) {
            // A layered object holds lower fields that are not this file's own declaration.
            if (overlay.has(entry.getKey()) && !entry.getValue().isJsonObject()) {
                entry.setValue(published.get(entry.getKey()));
            }
            sameFields &= entry.getValue() == published.get(entry.getKey());
        }
        local.put(identity, sameFields ? published : own);
    }

    private void overlayDefinition(final Map<String, Definition> definitions, final String identity,
                                          final String parent, final JsonObject declaration, final boolean consumed) {
        final Definition lower = definitions.get(identity);
        if (lower == null && definitions.size() >= maxDefinitions) {
            throw new IllegalArgumentException("Too many UI definitions");
        }
        final JsonObject value = lower == null ? new JsonObject() : lower.value.deepCopy();
        if (consumed) {
            value.remove("modifications");
        }
        layer(value, declaration);
        definitions.put(identity, new Definition(value, parent != null ? parent : lower == null ? "" : lower.parent));
    }

    public List<String> definitionPaths(final String name) {
        final List<String> paths = new ArrayList<>();
        final Set<String> visited = new HashSet<>();
        String current = name;
        // Native inheritance stops at visited declarations, including self references.
        while (this.definitions.containsKey(current) && visited.add(current)) {
            paths.add(current);
            current = this.definitions.get(current).parent;
        }
        Collections.reverse(paths);
        return paths;
    }

    static void layer(final JsonObject target, final JsonObject source) {
        for (final Map.Entry<String, JsonElement> entry : source.entrySet()) {
            final JsonElement lower = target.get(entry.getKey());
            if (lower != null && lower.isJsonObject() && entry.getValue().isJsonObject()) {
                final JsonObject merged = lower.getAsJsonObject().deepCopy();
                layer(merged, entry.getValue().getAsJsonObject());
                target.add(entry.getKey(), merged);
            } else {
                target.add(entry.getKey(), entry.getValue().deepCopy());
            }
        }
    }

    public static void merge(final JsonObject target, final JsonObject source) {
        for (final Map.Entry<String, JsonElement> entry : source.entrySet()) {
            // Native controls arrays replace their inherited array. They are not concatenated.
            target.add(entry.getKey(), entry.getValue().deepCopy());
        }
    }

    public void applyModifications(final JsonObject control) {
        final JsonArray modifications = control.getAsJsonArray("modifications");
        if (modifications == null) {
            return;
        }
        for (final JsonElement entry : modifications) {
            final JsonObject modification = entry.getAsJsonObject();
            // A modification that names only its target control edits the controls array.
            final String declaredName = string(modification, "array_name");
            final String name = declaredName.isEmpty() ? "controls" : declaredName;
            final String operation = string(modification, "operation");
            if (operation.equals("remove")) {
                removeModificationTarget(control, name, modification);
                continue;
            }
            final boolean relative = Set.of("insert_after", "insert_before", "replace").contains(operation);
            if (!relative && !operation.equals("insert_back") && !operation.equals("insert_front")) {
                throw new IllegalArgumentException("Unsupported UI array modification: " + operation);
            }
            final JsonArray inherited = control.has(name) ? control.getAsJsonArray(name) : new JsonArray();
            final JsonElement value = modification.get("value");
            final List<JsonElement> inserted = value.isJsonArray() ? value.getAsJsonArray().asList() : List.of(value);
            if (inserted.size() > maxNodes - inherited.size()) {
                throw new IllegalArgumentException("UI array modification exceeds limits");
            }
            // Relative operations place the value at the first entry their control_name or where object selects.
            final int target = relative ? modificationTarget(inherited, modification) : -1;
            if (relative && target < 0) {
                continue;
            }
            final JsonArray result = new JsonArray();
            if (operation.equals("insert_front")) {
                inserted.forEach(item -> result.add(item.deepCopy()));
            }
            for (int index = 0; index < inherited.size(); index++) {
                if (index == target && operation.equals("insert_before")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                }
                if (index == target && operation.equals("replace")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                    continue;
                }
                result.add(inherited.get(index).deepCopy());
                if (index == target && operation.equals("insert_after")) {
                    inserted.forEach(item -> result.add(item.deepCopy()));
                }
            }
            if (operation.equals("insert_back")) {
                inserted.forEach(item -> result.add(item.deepCopy()));
            }
            control.add(name, result);
        }
        control.remove("modifications");
    }

    /**
     * Removes the first entry that a control name or where object selects. Remaining entries keep their
     * identities and order. A target absent from the inherited array leaves it unchanged.
     */
    private static void removeModificationTarget(final JsonObject control, final String name, final JsonObject modification) {
        final JsonElement array = control.get(name);
        if (array == null || !array.isJsonArray()) {
            modificationTarget(new JsonArray(), modification);
            return;
        }
        final int index = modificationTarget(array.getAsJsonArray(), modification);
        if (index >= 0) {
            array.getAsJsonArray().remove(index);
        }
    }

    /** The first entry a modification's control_name or where object selects, or -1. */
    private static int modificationTarget(final JsonArray entries, final JsonObject modification) {
        final String controlName = string(modification, "control_name");
        final JsonElement declaredWhere = modification.get("where");
        final JsonObject where = declaredWhere != null && declaredWhere.isJsonObject() && !declaredWhere.getAsJsonObject().isEmpty()
                ? declaredWhere.getAsJsonObject() : null;
        if (controlName.isEmpty() == (where == null)) {
            throw new IllegalArgumentException("UI array modification needs exactly one control_name or where target");
        }
        for (int index = 0; index < entries.size(); index++) {
            final JsonElement candidate = entries.get(index);
            if (!candidate.isJsonObject()) {
                continue;
            }
            final JsonObject object = candidate.getAsJsonObject();
            final boolean matches = controlName.isEmpty()
                    ? where.entrySet().stream()
                    .allMatch(field -> field.getValue().equals(object.get(field.getKey())))
                    : object.size() == 1 && controlName.equals(object.keySet().iterator().next().split("@", 2)[0]);
            if (matches) {
                return index;
            }
        }
        return -1;
    }

    static String string(final JsonObject object, final String key) {
        final JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    public final class Templates {
        private final Map<String, Definition> definitions;
        private final Map<String, Integer> order = new HashMap<>();
        private final Map<String, JsonObject> resolved = new ConcurrentHashMap<>();

        private Templates(final Map<String, Definition> definitions) {
            this.definitions = new LinkedHashMap<>(definitions);
            for (final String name : this.definitions.keySet()) {
                this.order.put(name, this.order.size());
            }
        }

        public JsonObject resolve(String name) {
            var template = get(name);
            if (template == null) return null;
            var copy = template.deepCopy();
            applyModifications(copy);
            return copy;
        }

        private JsonObject get(String name) {
            if (!order.containsKey(name)) return null;
            // Each completed dependency precedes its child. Resolve that chain without using the JVM stack.
            var pending = new ArrayDeque<String>();
            String current = name;
            while (current != null && !resolved.containsKey(current)) {
                pending.push(current);
                current = earlierParent(current);
            }
            while (!pending.isEmpty()) {
                String next = pending.pop();
                resolved.putIfAbsent(next, inherit(next));
            }
            return resolved.get(name);
        }

        private String earlierParent(String name) {
            int index = order.get(name);
            var visited = new HashSet<String>();
            String parent = definitions.get(name).parent;
            while (order.containsKey(parent) && visited.add(parent)) {
                if (order.get(parent) < index) return parent;
                parent = definitions.get(parent).parent;
            }
            return null;
        }

        private JsonObject inherit(String name) {
            int index = order.get(name);
            final Definition definition = this.definitions.get(name);
            final JsonObject value = definition.value.deepCopy();
            final Set<String> visited = new HashSet<>();
            visited.add(name);
            String parent = definition.parent;
            while (this.definitions.containsKey(parent) && visited.add(parent)) {
                final Definition ancestor = this.definitions.get(parent);
                // Native finalization reuses earlier completed declarations, including their nulls.
                final boolean completed = this.order.get(parent) < index;
                final JsonObject inherited = completed ? resolved.get(parent) : ancestor.value;
                for (final var member : inherited.entrySet()) {
                    if (!member.getValue().isJsonNull() && !value.has(member.getKey())) {
                        value.add(member.getKey(), member.getValue().deepCopy());
                    }
                }
                if (completed) {
                    break;
                }
                parent = ancestor.parent;
            }
            return value;
        }
    }

}
