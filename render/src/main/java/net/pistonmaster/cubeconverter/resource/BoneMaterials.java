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

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class BoneMaterials {
    private BoneMaterials() {
    }

    public static Map<String, Set<String>> partition(final Iterable<String> bones, final Map<String, String> materials) {
        final Map<String, Set<String>> result = new LinkedHashMap<>();
        for (String bone : bones) {
            String material = "";
            for (var selection : materials.entrySet()) {
                if (matches(selection.getKey(), bone)) {
                    material = selection.getValue();
                }
            }
            result.computeIfAbsent(material, ignored -> new LinkedHashSet<>()).add(bone);
        }
        result.replaceAll((ignored, selected) -> Set.copyOf(selected));
        return result;
    }

    public static boolean matches(final String pattern, final String bone) {
        int patternIndex = 0;
        int boneIndex = 0;
        int star = -1;
        int retry = 0;
        while (boneIndex < bone.length()) {
            if (patternIndex < pattern.length() && pattern.charAt(patternIndex) == '*') {
                star = patternIndex++;
                retry = boneIndex;
            } else if (patternIndex < pattern.length() && pattern.charAt(patternIndex) == bone.charAt(boneIndex)) {
                patternIndex++;
                boneIndex++;
            } else if (star != -1) {
                patternIndex = star + 1;
                boneIndex = ++retry;
            } else {
                return false;
            }
        }
        while (patternIndex < pattern.length() && pattern.charAt(patternIndex) == '*') {
            patternIndex++;
        }
        return patternIndex == pattern.length();
    }
}
