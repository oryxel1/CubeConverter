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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.pistonmaster.cubeconverter.molang.runtime.MolangInterpreter;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MoLangAssignmentResultTest {

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_MOLANG_ASSIGNMENTS", matches = ".+")
    void matchesNativeResultsAndTemporarySlotsWithAnExplicitIncomingResult() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_MOLANG_ASSIGNMENTS")))).getAsJsonObject();
        assertTrue(fixture.getAsJsonArray("remainingAllocations").isEmpty());
        assertTrue(fixture.getAsJsonObject("heldLocks").isEmpty());
        assertFalse(fixture.getAsJsonArray("temporaryNames").isEmpty());
        int compared = 0;
        for (final var entry : fixture.getAsJsonArray("rows")) {
            final var row = entry.getAsJsonObject();
            if (!row.get("admitted").getAsBoolean()) {
                continue; // Compiler rejection is a separate admission contract.
            }
            final var scope = MolangInterpreter.standard().scope();
            final ObjectValue absent = name -> null;
            scope.set("v", absent);
            scope.set("variable", absent);
            final var group = MoLangEngine.createEvaluation(scope);
            group.eval("v.__seed=0;return " + row.get("initial").getAsFloat() + ";");
            assertValue(row.getAsJsonObject("result"), group.eval(row.get("expression").getAsString()), row);
            final Map<String, JsonObject> expected = new HashMap<>();
            for (final var value : row.getAsJsonArray("temporaries")) {
                final var slot = value.getAsJsonObject();
                expected.put(slot.get("name").getAsString(), slot.getAsJsonObject("value"));
            }
            for (final var value : fixture.getAsJsonArray("temporaryNames")) {
                final String name = value.getAsString();
                final Value actual = group.eval(name + "??1234567");
                if (expected.containsKey(name)) {
                    assertValue(expected.get(name), actual, row);
                } else {
                    assertEquals(1234567, actual.getAsNumber(), () -> name + " in " + row);
                }
            }
            compared++;
        }
        assertTrue(compared > 0);
    }

    private static void assertValue(final JsonObject expected, final Value actual, final JsonObject context) {
        assertTrue(actual.isString() || actual instanceof NumberValue, context::toString);
        assertEquals(expected.get("kind").getAsInt(), actual.isString() ? 1 : 0, context::toString);
        final long data = actual.isString() ? stringHash(actual.getAsString()) : Integer.toUnsignedLong(Float.floatToRawIntBits(actual.getAsNumber()));
        assertEquals(Long.parseUnsignedLong(expected.get("data").getAsString().substring(2), 16), data, context::toString);
    }

    private static long stringHash(final String value) {
        final int terminator = value.indexOf('\0');
        final String text = terminator < 0 ? value : value.substring(0, terminator);
        if (text.isEmpty()) {
            return 0;
        }
        long hash = 0xCBF29CE484222325L;
        for (final byte element : text.getBytes(StandardCharsets.UTF_8)) {
            hash = hash * 0x100000001B3L ^ Byte.toUnsignedLong(element);
        }
        return hash;
    }

}
