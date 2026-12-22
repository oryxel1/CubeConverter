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

import org.junit.jupiter.api.Test;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MoLangSlotsTest {

    @Test
    void copiedMembersReadBackAndKeepTheTargetsOwnMembers() {
        final MoLangSlots source = new MoLangSlots();
        source.set(1, 2.5F);
        source.set(2, StringValue.of("y"));
        source.set(20, StringValue.of("x"));
        final MoLangSlots target = new MoLangSlots();
        target.set(3, 1F);

        target.putAll(source, value -> value);
        assertEquals(2.5F, target.number(1));
        assertEquals(1F, target.number(3));
        assertEquals("y", target.value(2).getAsString());
        assertEquals("x", target.value(20).getAsString());

        target.set(1, 4F);
        assertEquals(4F, target.number(1));
        assertEquals(2.5F, source.number(1));
    }

}
