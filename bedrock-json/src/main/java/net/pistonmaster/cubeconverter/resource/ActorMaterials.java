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

package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.render.MaterialLibrary;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/** Later documents replace definitions by name. Missing or cyclic parents resolve to null. */
public final class ActorMaterials {
    private final MaterialLibrary<Effective> definitions = new MaterialLibrary<>(
            new Effective(null, null, "Less", Set.of(), Set.of(), null, null, true));

    public boolean contains(String name) {
        return definitions.contains(name);
    }

    public Effective resolve(String name) {
        return definitions.resolve(name);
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
            final JsonObject fields = entry.getValue().getAsJsonObject().deepCopy();
            this.definitions.put(name, parent, inherited -> apply(fields, inherited));
        }
    }

    private static Effective apply(JsonObject source, Effective parent) {
        var fields = JsonInput.root(source);
        try {
            boolean verified = parent.verifiedFields;
            for (String key : source.keySet()) {
                if (!Set.of("vertexShader", "fragmentShader", "defines", "+defines", "-defines",
                    "states", "+states", "-states", "msaaSupport", "depthFunc", "blendSrc", "blendDst").contains(key)) verified = false;
            }
            return new Effective(fields.get("vertexShader", JsonCodecs.STRING, parent.vertexShader),
                fields.get("fragmentShader", JsonCodecs.STRING, parent.fragmentShader),
                fields.get("depthFunc", JsonCodecs.STRING, parent.depthFunction),
                flags(fields, "defines", parent.defines), flags(fields, "states", parent.states),
                fields.get("blendSrc", JsonCodecs.STRING, parent.blendSource), fields.get("blendDst", JsonCodecs.STRING, parent.blendDestination), verified);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static Set<String> flags(JsonInput fields, String key, Set<String> inherited) {
        var result = new LinkedHashSet<>(fields.get(key, JsonCodecs.TEXT.orderedSet(), inherited));
        result.removeAll(fields.list("-" + key, JsonCodecs.TEXT));
        result.addAll(fields.list("+" + key, JsonCodecs.TEXT));
        return Collections.unmodifiableSet(result);
    }

    public record Effective(String vertexShader, String fragmentShader, String depthFunction, Set<String> defines,
                             Set<String> states, String blendSource, String blendDestination, boolean verifiedFields) {}
}
