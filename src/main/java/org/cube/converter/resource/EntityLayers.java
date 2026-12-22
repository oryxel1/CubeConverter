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
package org.cube.converter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Arrays;

/** Select the highest compatible definition within each pack, then inherit across packs. */
public final class EntityLayers {
    private static final String LEGACY_ROOTS = "animation_controllers";
    private final int[] target;
    private JsonObject resolved;

    public EntityLayers(int[] target) {
        if (target.length != 3 || Arrays.stream(target).anyMatch(n -> n < 0))
            throw new IllegalArgumentException("Expected a nonnegative engine version triple");
        this.target = target.clone();
    }

    public void add(Iterable<JsonObject> candidates) {
        JsonObject best = null;
        int[] selected = null;
        boolean conflict = false;
        for (var candidate : candidates) {
            var version = engineVersion(candidate.getAsJsonObject("description").get("min_engine_version"));
            if (Arrays.compare(version, target) > 0) continue;
            int order = selected == null ? 1 : Arrays.compare(version, selected);
            if (order > 0) {
                best = candidate;
                selected = version;
                conflict = false;
            } else if (order == 0 && !best.equals(candidate)) {
                conflict = true;
            }
        }
        if (conflict) throw new IllegalArgumentException("Ambiguous client entity version");
        if (best == null) return;
        var lower = resolved == null ? null : resolved.getAsJsonObject("description");
        var description = mergeDescriptions(lower, best.getAsJsonObject("description"));
        resolved = best.deepCopy();
        resolved.add("description", description);
    }

    public JsonObject result() {
        return resolved == null ? null : resolved.deepCopy();
    }

    public static int[] engineVersion(final JsonElement element) {
        if (element == null) return new int[3];
        final String[] parts = element.isJsonArray()
                ? element.getAsJsonArray().asList().stream().map(JsonElement::getAsString).toArray(String[]::new)
                : element.getAsString().split("\\.", -1);
        if (parts.length < 1 || parts.length > 3) throw new IllegalArgumentException("Invalid entity engine version");
        final int[] version = new int[3];
        for (int index = 0; index < parts.length; index++) {
            if (!parts[index].matches("[0-9]{1,9}")) throw new IllegalArgumentException("Invalid entity engine version");
            version[index] = Integer.parseInt(parts[index]);
        }
        return version;
    }

    public static JsonObject mergeDescriptions(final JsonObject lower, final JsonObject higher) {
        final JsonObject merged = lower == null ? new JsonObject() : lower.deepCopy();
        // The legacy animation_controllers list and scripts.animate both name the root animations. A layer that lists
        // roots in either form replaces the lower roots in both forms. Otherwise a 1.8.0 vanilla zombie's legacy list
        // survives under the 1.26.10 animate roots, and every humanoid controller runs twice.
        if (higher.has(LEGACY_ROOTS) || higher.get("scripts") instanceof JsonObject scripts && scripts.has("animate")) {
            merged.remove(LEGACY_ROOTS);
            if (merged.get("scripts") instanceof JsonObject inherited) {
                inherited.remove("animate");
            }
        }
        for (final var entry : higher.entrySet()) {
            final var inherited = merged.get(entry.getKey());
            final var replacement = entry.getValue();
            // Aliases and script fields inherit by key. Authored lists and scalar values replace the lower value.
            merged.add(entry.getKey(), inherited != null && inherited.isJsonObject() && replacement.isJsonObject()
                    ? mergeDescriptions(inherited.getAsJsonObject(), replacement.getAsJsonObject()) : replacement.deepCopy());
        }
        return merged;
    }

}
