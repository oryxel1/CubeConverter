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

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Byte-oriented Bedrock language-file parsing, before text display conversion. */
public final class LanguageFile {

    private LanguageFile() { }

    /** Layer accepted translations without re-parsing a host's cached language tables. */
    public static <T> Map<String, String> merge(Iterable<T> bottomToTop, Function<T, Map<String, String>> table) {
        var translations = new HashMap<String, String>();
        for (T layer : bottomToTop) translations.putAll(table.apply(layer));
        return Map.copyOf(translations);
    }

    public static Result parse(final byte[] input) {
        return parse(input, Set.of(), Set.of(), new byte[0]);
    }

    public static Result parse(final byte[] input, final Set<String> excluded, final Set<String> included, final byte[] prefix) {
        final var translations = new HashMap<String, String>();
        final var missingSeparators = new ArrayList<MissingSeparator>();
        final var key = new ByteArrayOutputStream();
        final var value = new ByteArrayOutputStream();
        State state = State.KEY_START;
        int line = 1;
        boolean special = false;
        final int start = input.length >= 3 && input[0] == (byte) 0xEF && input[1] == (byte) 0xBB && input[2] == (byte) 0xBF ? 3 : 0;
        int index = start;
        while (index <= input.length) {
            final int character = index == input.length ? 0 : Byte.toUnsignedInt(input[index]);
            index++;
            if (character == '\r') {
                continue;
            }
            if (character == '\n' || character == 0) {
                if (state == State.KEY) {
                    missingSeparators.add(new MissingSeparator(line, character == '\n'));
                }
                if (key.size() != 0 && value.size() != 0) {
                    final byte[] keyBytes = key.toByteArray();
                    final String keyName = decode(keyBytes);
                    if (!excluded.contains(keyName) && (included.isEmpty() || included.contains(keyName))) {
                        final byte[] prefixed = new byte[Math.addExact(prefix.length, keyBytes.length)];
                        System.arraycopy(prefix, 0, prefixed, 0, prefix.length);
                        System.arraycopy(keyBytes, 0, prefixed, prefix.length, keyBytes.length);
                        translations.put(decode(prefixed), decode(value.toByteArray()));
                    }
                }
                key.reset();
                value.reset();
                state = State.KEY_START;
                if (character == '\n') {
                    line++;
                }
                continue;
            }
            switch (state) {
                case KEY_START -> {
                    if (character == '\t' || character == ' ') {
                        continue;
                    }
                    if (character == '#' && index < input.length && input[index] == '#') {
                        state = State.COMMENT;
                        index++;
                    } else {
                        key.write(BedrockNames.lowercase(character));
                        state = State.KEY;
                    }
                }
                case KEY -> {
                    if (character == '=') {
                        state = State.VALUE;
                    } else {
                        key.write(BedrockNames.lowercase(character));
                    }
                }
                case VALUE -> {
                    if (character == '\t' || character == '#' && index < input.length && input[index] == '#') {
                        state = State.COMMENT;
                    } else if (character == '\\' && index < input.length) {
                        final int next = Byte.toUnsignedInt(input[index]);
                        if (next == 'n' || next == '\\') {
                            value.write(next == 'n' ? '\n' : '\\');
                            index++;
                        } else {
                            value.write(character);
                        }
                    } else {
                        special |= character == '~';
                        value.write(character);
                    }
                }
                case COMMENT -> { }
            }
        }
        return new Result(Map.copyOf(translations), special, List.copyOf(missingSeparators));
    }

    // The parser escapes each malformed byte as a low surrogate. Only unpaired
    // escapes denote bytes, since supplementary characters can use the same range.
    static byte[] encode(String text) {
        ByteArrayOutputStream bytes = null;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0xDC80 || ch > 0xDCFF || i > 0 && Character.isHighSurrogate(text.charAt(i - 1))) continue;
            if (bytes == null) bytes = new ByteArrayOutputStream(text.length());
            byte[] prefix = text.substring(start, i).getBytes(StandardCharsets.UTF_8);
            bytes.write(prefix, 0, prefix.length);
            bytes.write(ch);
            start = i + 1;
        }
        if (bytes == null) return text.getBytes(StandardCharsets.UTF_8);
        byte[] suffix = text.substring(start).getBytes(StandardCharsets.UTF_8);
        bytes.write(suffix, 0, suffix.length);
        return bytes.toByteArray();
    }

    static String decode(final byte[] bytes) {
        final var input = ByteBuffer.wrap(bytes);
        final var output = CharBuffer.allocate(bytes.length);
        final var decoder = StandardCharsets.UTF_8.newDecoder();
        while (true) {
            final var result = decoder.decode(input, output, true);
            if (result.isUnderflow()) {
                decoder.flush(output);
                output.flip();
                return output.toString();
            }
            if (!result.isMalformed()) {
                throw new IllegalStateException("Unexpected UTF-8 decoder result: " + result);
            }
            for (int index = 0; index < result.length(); index++) {
                output.put((char) (0xDC00 | (input.get() & 0xFF)));
            }
        }
    }

    public static String key(String name) { return BedrockNames.lowercase(name); }

    private enum State {
        KEY_START, KEY, VALUE, COMMENT
    }

    public record MissingSeparator(int line, boolean newline) { }

    public record Result(Map<String, String> translations, boolean special, List<MissingSeparator> missingSeparators) { }

}
