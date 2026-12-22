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
package net.pistonmaster.cubeconverter.molang;

/** The native float lookup shared by actor expressions and view bobbing. */
public final class BedrockTrigonometry {

    private static final float[] SINE = BedrockSineTable.create();

    private BedrockTrigonometry() {
    }

    public static float sine(final float radians) {
        return SINE[index(radians * 10430.378F)];
    }

    public static float cosine(final float radians) {
        return SINE[index(radians * 10430.378F + 16384F)];
    }

    private static int index(final float value) {
        // Native cvttss2si yields INT_MIN for invalid conversions, whose low 16 bits are zero.
        return value >= -0x1p31F && value < 0x1p31F ? (int) value & 65535 : 0;
    }

}
