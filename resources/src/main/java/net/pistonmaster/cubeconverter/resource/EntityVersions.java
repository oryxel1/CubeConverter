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
package net.pistonmaster.cubeconverter.resource;

import java.util.Arrays;
import java.util.function.Function;

/** Resolve conflicting entity definitions within one resource pack. */
public final class EntityVersions {
    private final int[] target;

    public EntityVersions(int[] target) {
        if (target.length != 3 || Arrays.stream(target).anyMatch(n -> n < 0))
            throw new IllegalArgumentException("Expected a nonnegative engine version triple");
        this.target = target.clone();
    }

    // Arrays.compare(int[], int[]) is unavailable in TeaVM.
    private static int compare(int[] left, int[] right) {
        for (int i = 0; i < Math.min(left.length, right.length); i++) {
            int order = Integer.compare(left[i], right[i]);
            if (order != 0) return order;
        }
        return Integer.compare(left.length, right.length);
    }

    public <T> T select(Iterable<T> candidates, Function<T, int[]> minimumVersion) {
        T best = null;
        int[] selected = null;
        boolean conflict = false;
        for (var candidate : candidates) {
            var version = minimumVersion.apply(candidate);
            if (compare(version, target) > 0) continue;
            int order = selected == null ? 1 : compare(version, selected);
            if (order > 0) {
                best = candidate;
                selected = version.clone();
                conflict = false;
            } else if (order == 0 && !best.equals(candidate)) {
                conflict = true;
            }
        }
        if (conflict) throw new IllegalArgumentException("Ambiguous client entity version");
        return best;
    }
}
