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

package net.pistonmaster.cubeconverter.molang.runtime.value;

import java.util.Locale;
import java.util.Map;

/** A Molang struct with u and v members, like the native surface particle texture coordinate and size. */
public record MolangUv(float u, float v) implements ObjectValue {
    public static final MolangUv ZERO = new MolangUv(0, 0);

    @Override
    public ObjectProperty getProperty(final String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "u" -> ObjectProperty.property(Value.of(this.u), true);
            case "v" -> ObjectProperty.property(Value.of(this.v), true);
            default -> null;
        };
    }

    @Override
    public Map<String, ObjectProperty> entries() {
        return Map.of("u", this.getProperty("u"), "v", this.getProperty("v"));
    }
}
