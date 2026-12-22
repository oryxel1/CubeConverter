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

package org.cube.converter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Later documents replace definitions by name. Missing or cyclic parents resolve to null. */
public final class ActorMaterials {
    private final Map<String, Definition> definitions = new HashMap<>();

    public boolean contains(String name) {
        return definitions.containsKey(name);
    }

    public Effective resolve(String name) {
        return resolve(name, new HashSet<>());
    }

    public void add(final JsonObject document) {
        final JsonElement materialElement = document.get("materials");
        if (materialElement == null || !materialElement.isJsonObject()) return;
        final JsonObject materials = materialElement.getAsJsonObject();
        for (var entry : materials.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            final int separator = entry.getKey().indexOf(':');
            final String name = separator < 0 ? entry.getKey() : entry.getKey().substring(0, separator);
            final String parent = separator < 0 ? null : entry.getKey().substring(separator + 1);
            this.definitions.put(name, new Definition(parent, entry.getValue().getAsJsonObject().deepCopy()));
        }
    }

    private Effective resolve(final String name, final Set<String> ancestors) {
        final Definition definition = this.definitions.get(name);
        if (definition == null || ancestors.size() >= 128 || !ancestors.add(name)) return null;
        final Effective parent = definition.parent == null ? new Effective(null, null, "Less", Set.of(), Set.of(), null, null, true)
            : this.resolve(definition.parent, ancestors);
        ancestors.remove(name);
        if (parent == null) return null;
        final JsonObject fields = definition.fields;
        try {
            boolean verified = parent.verifiedFields;
            for (String key : fields.keySet()) {
                if (!Set.of("vertexShader", "fragmentShader", "defines", "+defines", "-defines",
                    "states", "+states", "-states", "msaaSupport", "depthFunc", "blendSrc", "blendDst").contains(key)) verified = false;
            }
            return new Effective(string(fields, "vertexShader", parent.vertexShader),
                string(fields, "fragmentShader", parent.fragmentShader),
                string(fields, "depthFunc", parent.depthFunction),
                flags(fields, "defines", parent.defines), flags(fields, "states", parent.states),
                string(fields, "blendSrc", parent.blendSource), string(fields, "blendDst", parent.blendDestination), verified);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static String string(final JsonObject fields, final String key, final String inherited) {
        if (!fields.has(key)) return inherited;
        final JsonElement value = fields.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Invalid actor material string field");
        }
        return value.getAsString();
    }

    private static Set<String> flags(final JsonObject fields, final String key, final Set<String> inherited) {
        final Set<String> result = new HashSet<>(fields.has(key) ? strings(fields.get(key)) : inherited);
        if (fields.has("-" + key)) result.removeAll(strings(fields.get("-" + key)));
        if (fields.has("+" + key)) result.addAll(strings(fields.get("+" + key)));
        return Set.copyOf(result);
    }

    private static Set<String> strings(final JsonElement array) {
        final Set<String> result = new HashSet<>();
        for (JsonElement value : array.getAsJsonArray()) result.add(value.getAsString());
        return result;
    }

    private record Definition(String parent, JsonObject fields) {}
    public record Effective(String vertexShader, String fragmentShader, String depthFunction, Set<String> defines,
                             Set<String> states, String blendSource, String blendDestination, boolean verifiedFields) {}
}
