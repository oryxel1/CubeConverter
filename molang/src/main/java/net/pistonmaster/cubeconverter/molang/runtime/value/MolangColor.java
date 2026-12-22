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

/** Read-only RGBA query structure with native float32 channels. */
public record MolangColor(float r, float g, float b, float a) implements ObjectValue {
    public static final MolangColor ZERO = new MolangColor(0, 0, 0, 0);

    public static MolangColor fromArgb(final int color) {
        return new MolangColor((color >>> 16 & 255) / 255F, (color >>> 8 & 255) / 255F,
                (color & 255) / 255F, (color >>> 24) / 255F);
    }

    @Override
    public ObjectProperty getProperty(final String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "r" -> ObjectProperty.property(Value.of(this.r), true);
            case "g" -> ObjectProperty.property(Value.of(this.g), true);
            case "b" -> ObjectProperty.property(Value.of(this.b), true);
            case "a" -> ObjectProperty.property(Value.of(this.a), true);
            default -> null;
        };
    }

    @Override
    public Map<String, ObjectProperty> entries() {
        return Map.of("r", this.getProperty("r"), "g", this.getProperty("g"),
                "b", this.getProperty("b"), "a", this.getProperty("a"));
    }
}
