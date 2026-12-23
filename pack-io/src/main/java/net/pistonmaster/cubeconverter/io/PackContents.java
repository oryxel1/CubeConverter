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
package net.pistonmaster.cubeconverter.io;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.List;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

/** Decrypted contents.json. File keys are sensitive and are never included in diagnostic strings. */
public record PackContents(List<Entry> entries) {
    public PackContents { entries = List.copyOf(entries); }

    public record Entry(String path, String key) {
        @Override public String toString() { return "Entry[" + path + "]"; }
    }

    private static final JsonDecoder<Entry> ENTRY = input ->
            new Entry(input.get("path", STRING), input.get("key", STRING.nullOrMissing(null), null));

    public static final JsonDecoder<PackContents> DECODER = input ->
            new PackContents(input.get("content", ENTRY.list()));

    public static PackContents read(JsonObject document) { return DECODER.decode(document); }
}
