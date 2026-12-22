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

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ParticleTest {
    @Test void compiledDefinitionsConsumeTheEntireDocument() throws IOException {
        var bytes = definition();
        var effect = ParticleDefinition.read(bytes).getAsJsonObject("particle_effect");
        assertEquals("minecraft:fixture", effect.getAsJsonObject("description").get("identifier").getAsString());
        assertTrue(effect.getAsJsonObject("components").has("minecraft:emitter_lifetime_once"));
        assertThrows(IOException.class, () -> ParticleDefinition.read(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IOException.class, () -> ParticleDefinition.read(Arrays.copyOf(bytes, bytes.length + 1)));
    }

    @Test void laterCurvesReadEarlierVariablesAndEmptyChainsKeepTheirValue() throws IOException {
        var curves = ParticleCurves.<Map<String, Float>>read(JsonParser.parseString("""
                {"v.b":{"type":"bezier","nodes":[0,0,1,1],"input":"a"},
                 "v.a":{"type":"linear","nodes":[0,2],"input":0.25},
                 "variable.c":{"type":"bezier_chain","nodes":{}}}
                """), (source, fallback) -> variables -> variables.getOrDefault(source, fallback),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<>(Map.of("c", 2F));
        curves.apply(variables);
        assertEquals(Map.of("a", .5F, "b", .5F, "c", 2F), variables);
    }

    private static byte[] definition() {
        final var bytes = new ByteArrayOutputStream();
        bytes.writeBytes(
                ByteBuffer.allocate(12)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(0x42434D7F)
                        .putShort((short) 1)
                        .putShort((short) 26)
                        .putShort((short) 10)
                        .put((byte) 0)
                        .put((byte) 0)
                        .array());
        for (final String value :
                new String[] {
                    "particle_effect",
                    "minecraft:fixture",
                    "particles_alpha",
                    "textures/particle/particles"
                }) {
            final byte[] text = value.getBytes(StandardCharsets.UTF_8);
            bytes.write(text.length);
            bytes.writeBytes(text);
        }
        bytes.writeBytes(
                ByteBuffer.allocate(13)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(1)
                        .putInt(ParticleDefinition.hash("minecraft:emitter_lifetime_once"))
                        .put((byte) 1)
                        .putFloat(1.25F)
                        .array());
        bytes.write(0);
        bytes.write(0);
        return bytes.toByteArray();
    }
}
