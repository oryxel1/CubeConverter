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

package net.pistonmaster.cubeconverter.render;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Resolve late-bound material parents after all active packs have been loaded. */
public final class MaterialLibrary<T> {
    private record Definition<T>(String parent, UnaryOperator<T> apply) {}

    private final Map<String, Definition<T>> definitions = new HashMap<>();
    private final T defaults;

    public MaterialLibrary(T defaults) {
        this.defaults = defaults;
    }

    public void put(String name, String parent, UnaryOperator<T> apply) {
        definitions.put(name, new Definition<>(parent, apply));
    }

    public boolean contains(String name) {
        return definitions.containsKey(name);
    }

    public T resolve(String name) {
        return resolve(name, new HashSet<>());
    }

    private T resolve(String name, Set<String> ancestors) {
        var definition = definitions.get(name);
        if (definition == null || ancestors.size() >= 128 || !ancestors.add(name)) return null;
        var parent = definition.parent == null ? defaults : resolve(definition.parent, ancestors);
        return parent == null ? null : definition.apply.apply(parent);
    }
}
