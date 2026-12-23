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
import net.pistonmaster.cubeconverter.codec.MergeSchema;
import net.pistonmaster.cubeconverter.codec.MergeSchema.Field;
import net.pistonmaster.cubeconverter.render.MaterialLibrary;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Later documents replace definitions by name. Missing or cyclic parents resolve to null. */
public final class ActorMaterials {
    private final MaterialLibrary<Effective> definitions = new MaterialLibrary<>(
            new Effective(null, null, "Less", Set.of(), Set.of(), null, null, true));

    private final MaterialLibrary<Map<Integer, Sampler>> samplers = new MaterialLibrary<>(Map.of());
    private final Map<String, JsonObject> declarations = new HashMap<>();

    public record Sampler(int index, String filter, String wrap) {}

    public Map<Integer, Sampler> samplers(String name) { return samplers.resolve(name); }

    /** Some clients provide an implicit base material. Local blend fields still identify an additive pass. */
    public boolean isAdditive(String name) {
        var effective = resolve(name);
        if (effective == null && declarations.containsKey(name))
            effective = apply(declarations.get(name), new Effective(null, null, "Less", Set.of(), Set.of(), null, null, true));
        return effective != null && effective.additive();
    }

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
            declarations.put(name, fields);
            definitions.put(name, parent, inherited -> apply(fields, inherited));
            samplers.put(name, parent, inherited -> samplerStates(fields, inherited));
        }
    }

    private static Map<Integer, Sampler> samplerStates(JsonObject fields, Map<Integer, Sampler> inherited) {
        var result = new LinkedHashMap<>(inherited);
        if (fields.has("samplerStates")) result.clear();
        for (String field : List.of("samplerStates", "+samplerStates", "-samplerStates")) {
            if (!fields.has(field)) continue;
            for (var element : fields.getAsJsonArray(field)) {
                if (field.equals("-samplerStates") && element.isJsonPrimitive()) {
                    result.remove(element.getAsInt());
                    continue;
                }
                var entry = element.getAsJsonObject();
                int index = entry.get("samplerIndex").getAsInt();
                if (field.equals("-samplerStates")) result.remove(index);
                else result.put(index, new Sampler(index, text(entry, "textureFilter"), text(entry, "textureWrap")));
            }
        }
        return Map.copyOf(result);
    }

    private static String text(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsString() : null;
    }

    private static final Field<String> VERTEX = MergeSchema.replace("vertexShader", JsonCodecs.STRING);
    private static final Field<String> FRAGMENT = MergeSchema.replace("fragmentShader", JsonCodecs.STRING);
    private static final Field<String> DEPTH = MergeSchema.replace("depthFunc", JsonCodecs.STRING);
    private static final Field<Set<String>> DEFINES = MergeSchema.flags("defines", JsonCodecs.TEXT);
    private static final Field<Set<String>> STATES = MergeSchema.flags("states", JsonCodecs.TEXT);
    private static final Field<String> SOURCE = MergeSchema.replace("blendSrc", JsonCodecs.STRING);
    private static final Field<String> DESTINATION = MergeSchema.replace("blendDst", JsonCodecs.STRING);
    private static final Set<String> KNOWN = Stream.<Field<?>>of(VERTEX, FRAGMENT, DEPTH, DEFINES, STATES, SOURCE, DESTINATION)
            .flatMap(field -> field.names().stream()).collect(Collectors.toSet());

    private static Effective apply(JsonObject source, Effective parent) {
        try {
            boolean verified = parent.verifiedFields && source.keySet().stream()
                    .allMatch(key -> key.equals("msaaSupport") || KNOWN.contains(key));
            return new Effective(VERTEX.read(source, parent.vertexShader), FRAGMENT.read(source, parent.fragmentShader),
                    DEPTH.read(source, parent.depthFunction), DEFINES.read(source, parent.defines),
                    STATES.read(source, parent.states), SOURCE.read(source, parent.blendSource),
                    DESTINATION.read(source, parent.blendDestination), verified);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    public record Effective(String vertexShader, String fragmentShader, String depthFunction, Set<String> defines,
                             Set<String> states, String blendSource, String blendDestination, boolean verifiedFields) {
        public boolean additive() {
            return states.contains("Blending") && "One".equals(blendSource) && "One".equals(blendDestination);
        }
    }
}
