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

/** Fold ASCII only. Unicode case mapping would collapse distinct authored identifiers. */
public final class BedrockNames {
    private BedrockNames() {}

    public static String lowercase(String name) {
        char[] chars = name.toCharArray();
        for (int i = 0; i < chars.length; i++) chars[i] = (char) lowercase(chars[i]);
        return new String(chars);
    }

    static int lowercase(final int character) {
        return character >= 'A' && character <= 'Z' ? character + 'a' - 'A' : character;
    }
}
