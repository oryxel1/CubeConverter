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

import java.util.List;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

public final class WeightedSelection {
    private WeightedSelection() {}

    /** Draw once in [0,total). No playable values means no draw and a null result. */
    public static <T> T select(List<T> values, ToIntFunction<T> weight, IntUnaryOperator random) {
        long total = 0;
        for (var value : values) {
            int amount = weight.applyAsInt(value);
            if (amount < 0) throw new IllegalArgumentException("Negative weight");
            total += amount;
        }
        if (total == 0) return null;
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Weight overflow");
        int draw = random.applyAsInt((int) total);
        if (draw < 0 || draw >= total) throw new IllegalArgumentException("Invalid weighted draw");
        for (var value : values) {
            draw -= weight.applyAsInt(value);
            if (draw < 0) return value;
        }
        throw new IllegalArgumentException("Inconsistent weights");
    }
}
