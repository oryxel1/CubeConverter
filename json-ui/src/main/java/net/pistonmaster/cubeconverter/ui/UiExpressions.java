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
package net.pistonmaster.cubeconverter.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Bounded JSON UI binding expressions. No host code or external resources are evaluated. */
public final class UiExpressions {

    private static final int MAX_STRING_BYTES = 1 << 20;
    private static final Pattern INTEGER_PREFIX = Pattern.compile("^[\\t\\n\\r ]*[+-]?[0-9]+");
    private static final Pattern FLOAT_VALUE = Pattern.compile("[+-]?(?:[0-9]+\\.[0-9]*|[0-9]*\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    /** A printf string conversion: optional zero flag, minimum width and byte precision. */
    private static final Pattern STRING_FORMAT = Pattern.compile("%(0?)([0-9]{1,5})?(?:\\.([0-9]{1,5}))?s");

    /** Optional host syntax for expression forms outside the portable grammar. */
    public interface Syntax {
        default boolean acceptUnmatchedClosers() { return false; }
        default JsonElement divideStrings(String left, String right) {
            throw new IllegalArgumentException("Unsupported UI string division");
        }
    }

    private static final Syntax STANDARD = new Syntax() {};
    private final Syntax syntax;
    private final String input;
    private final Function<String, JsonElement> values;
    private int offset;
    private int depth;

    private UiExpressions(final Syntax syntax, final String input, final Function<String, JsonElement> values) {
        if (input.length() > 8192) {
            throw new IllegalArgumentException("UI expression is too long");
        }
        this.input = input;
        this.syntax = syntax;
        this.values = values;
    }

    public static JsonElement evaluate(final String input, final Map<String, JsonElement> values) {
        return evaluate(input, key -> values.getOrDefault(key, JsonNull.INSTANCE));
    }

    public static JsonElement evaluate(final String input, final Function<String, JsonElement> values) {
        return evaluate(input, values, STANDARD);
    }

    public static JsonElement evaluate(String input, Function<String, JsonElement> values, Syntax syntax) {
        final UiExpressions parser = new UiExpressions(syntax, input, values);
        JsonElement result = parser.expression(0);
        parser.space();
        // Extra root closers can precede more authored operations; continue from the completed value.
        while (syntax.acceptUnmatchedClosers() && parser.take(')')) {
            result = parser.operations(result, 0);
            parser.space();
        }
        if (parser.offset != parser.input.length()) {
            throw new IllegalArgumentException("Unexpected UI expression token");
        }
        return result;
    }

    public static boolean truth(final JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return false;
        }
        if (!value.isJsonPrimitive()) {
            return value.isJsonArray() && !value.getAsJsonArray().isEmpty();
        }
        final JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        if (primitive.isNumber()) {
            return primitive.getAsDouble() != 0;
        }
        return !primitive.getAsString().isEmpty();
    }

    public static String text(final JsonElement value) {
        return value == null || value.isJsonNull() ? "" : value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    private JsonElement expression(final int minimum) {
        if (++this.depth > 64) {
            throw new IllegalArgumentException("UI expression is too deep");
        }
        try {
            return this.operations(this.atom(), minimum);
        } finally {
            this.depth--;
        }
    }

    private JsonElement operations(JsonElement left, final int minimum) {
        while (true) {
            this.space();
            final int start = this.offset;
            final String operator = this.operator();
            final int precedence = precedence(operator);
            if (precedence < minimum) {
                this.offset = start;
                return left;
            }
            left = apply(operator, left, this.expression(precedence + 1));
        }
    }

    private JsonElement atom() {
        this.space();
        if (this.word("not")) {
            return new JsonPrimitive(!truth(this.expression(6)));
        }
        if (this.take('(')) {
            final JsonElement value = this.expression(0);
            this.space();
            if (!this.take(')')) {
                throw new IllegalArgumentException("Unclosed UI expression");
            }
            return value;
        }
        if (this.take('-')) {
            return number(-numeric(this.expression(6)));
        }
        if (this.offset < this.input.length() && (this.input.charAt(this.offset) == '\'' || this.input.charAt(this.offset) == '"')) {
            final char quote = this.input.charAt(this.offset++);
            final StringBuilder value = new StringBuilder();
            while (this.offset < this.input.length()) {
                final char character = this.input.charAt(this.offset++);
                if (character == quote) {
                    return new JsonPrimitive(value.toString());
                }
                if (character == '\\' && this.offset < this.input.length()) {
                    value.append(this.input.charAt(this.offset++));
                } else {
                    value.append(character);
                }
            }
            throw new IllegalArgumentException("Unclosed UI string");
        }
        final int start = this.offset;
        while (this.offset < this.input.length()) {
            final char character = this.input.charAt(this.offset);
            if (Character.isWhitespace(character) || "()=<>+-*/'".indexOf(character) >= 0) {
                break;
            }
            this.offset++;
        }
        if (start == this.offset) {
            throw new IllegalArgumentException("Missing UI expression value");
        }
        final String token = this.input.substring(start, this.offset);
        if ("true".equals(token) || "false".equals(token)) {
            return new JsonPrimitive(Boolean.parseBoolean(token));
        }
        if (token.charAt(0) == '#' || token.charAt(0) == '$') {
            final JsonElement value = this.values.apply(token);
            return value == null ? JsonNull.INSTANCE : value;
        }
        return unquoted(token, false);
    }

    private String operator() {
        if (this.word("or")) {
            return "or";
        }
        if (this.word("and")) {
            return "and";
        }
        if (this.offset < this.input.length() && "=<>+-*/".indexOf(this.input.charAt(this.offset)) >= 0) {
            final char operator = this.input.charAt(this.offset++);
            if ((operator == '<' || operator == '>') && this.take('=')) {
                return operator + "=";
            }
            return Character.toString(operator);
        }
        return "";
    }

    private static int precedence(final String operator) {
        return switch (operator) {
            case "or", "and" -> 1;
            case "=", "<", ">", "<=", ">=" -> 2;
            case "+", "-" -> 3;
            case "*", "/" -> 4;
            default -> -1;
        };
    }

    private JsonElement apply(final String operator, final JsonElement left, final JsonElement right) {
        final boolean strings = isString(left) || isString(right);
        return switch (operator) {
            case "or" -> new JsonPrimitive(truth(left) || truth(right));
            case "and" -> new JsonPrimitive(truth(left) && truth(right));
            case "=" -> new JsonPrimitive(left == null || left.isJsonNull() || right == null || right.isJsonNull()
                    ? strings ? text(left).equals(text(right)) : numeric(left) == numeric(right)
                    : strings ? isString(left) && isString(right) ? text(left).equals(text(right))
                    : (isString(left) ? text(left).isEmpty() && numeric(right) == 0 : text(right).isEmpty() && numeric(left) == 0)
                    : numericEquals(left, right));
            case "+" -> strings ? generated(text(left) + text(right)) : arithmetic(numeric(left) + numeric(right), left, right);
            case "-" -> strings ? generated(isString(left) && isString(right) ? text(left).replace(text(right), "") : text(left)) : arithmetic(numeric(left) - numeric(right), left, right);
            case "*" -> isString(left) && STRING_FORMAT.matcher(text(left)).matches()
                    ? format(text(left), text(right))
                    : isString(left) ? new JsonPrimitive("") : isString(right) ? left : arithmetic(numeric(left) * numeric(right), left, right);
            case "/" -> {
                if (isString(left) && isString(right) && !text(right).isEmpty()) {
                    yield syntax.divideStrings(text(left), text(right));
                }
                if (isString(left) || isString(right)) {
                    throw new IllegalArgumentException("Unsupported UI string division");
                }
                yield arithmetic(numeric(left) / numeric(right), left, right);
            }
            case "<" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) < 0 : numeric(left) < numeric(right));
            case ">" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) > 0 : numeric(left) > numeric(right));
            case "<=" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) <= 0 : numeric(left) <= numeric(right));
            case ">=" -> new JsonPrimitive(isString(left) && isString(right) ? stringOrder(left, right) >= 0 : numeric(left) >= numeric(right));
            default -> throw new IllegalArgumentException("Unsupported UI operator");
        };
    }

    private static int stringOrder(final JsonElement left, final JsonElement right) {
        final byte[] a = text(left).getBytes(StandardCharsets.UTF_8);
        final byte[] b = text(right).getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            if (a[i] != b[i]) return Byte.compareUnsigned(a[i], b[i]);
        }
        return Integer.compare(a.length, b.length);
    }

    /**
     * Formats one string like printf: the precision keeps at most that many UTF-8 bytes, then the width pads on the
     * left to that many bytes. A value at least as wide stays unchanged, which packs test with
     * {@code ('%0700s' * #text) = #text}.
     */
    private static JsonElement format(final String format, final String value) {
        final var matcher = STRING_FORMAT.matcher(format);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unsupported UI string format");
        }
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (matcher.group(3) != null) {
            bytes = Arrays.copyOf(bytes, Math.min(Integer.parseInt(matcher.group(3)), bytes.length));
        }
        final String text = new String(bytes, StandardCharsets.UTF_8);
        final int width = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
        final int padding = width - bytes.length;
        return generated(padding > 0 ? (matcher.group(1).isEmpty() ? " " : "0").repeat(padding) + text : text);
    }

    private static JsonElement generated(final String value) {
        return unquoted(value, true);
    }

    private static JsonElement unquoted(final String value, final boolean generated) {
        if (value.length() > MAX_STRING_BYTES || value.getBytes(StandardCharsets.UTF_8).length > MAX_STRING_BYTES) {
            throw new IllegalArgumentException("UI expression string exceeds limits");
        }
        final var integer = INTEGER_PREFIX.matcher(value);
        // Preserve fractional measurements after a string operation, but keep the native literal parser.
        if (integer.find() && !(generated && FLOAT_VALUE.matcher(value).matches())) {
            try {
                return new JsonPrimitive(Integer.parseInt(integer.group().trim()));
            } catch (final NumberFormatException invalid) {
                throw new IllegalArgumentException("UI integer exceeds native bounds", invalid);
            }
        }
        if (FLOAT_VALUE.matcher(value).matches()) {
            final float parsed = Float.parseFloat(value);
            if (Float.isFinite(parsed)) {
                return new JsonPrimitive(parsed);
            }
        }
        if (value.equals("true") || value.equals("false")) {
            return new JsonPrimitive(Boolean.parseBoolean(value));
        }
        return new JsonPrimitive(value);
    }

    private static boolean isString(final JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
    }

    private static boolean numericEquals(final JsonElement left, final JsonElement right) {
        if (left.isJsonPrimitive() && right.isJsonPrimitive()) {
            if (left.getAsJsonPrimitive().isBoolean() || right.getAsJsonPrimitive().isBoolean()) {
                return truth(left) == truth(right);
            }
            // Native equality reads both numeric operands as floats, including integer binding values.
            return (float) numeric(left) == (float) numeric(right);
        }
        return numeric(left) == numeric(right);
    }

    private static double numeric(final JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return 0;
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) {
            return value.getAsBoolean() ? 1 : 0;
        }
        try {
            return Double.parseDouble(text(value));
        } catch (final NumberFormatException invalid) {
            return 0;
        }
    }

    private static JsonElement arithmetic(final double value, final JsonElement left, final JsonElement right) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite UI expression result");
        }
        final boolean integral = integralOperand(left) && integralOperand(right);
        if (integral) {
            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("UI integer exceeds native bounds");
            }
            return new JsonPrimitive((int) value);
        }
        return new JsonPrimitive((float) value);
    }

    private static boolean integralOperand(final JsonElement value) {
        return value.isJsonPrimitive() && (value.getAsJsonPrimitive().isBoolean()
                || value.getAsJsonPrimitive().isNumber() && value.toString().matches("-?[0-9]+"));
    }

    private static JsonElement number(final double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite UI expression result");
        }
        return new JsonPrimitive(value);
    }

    private void space() {
        while (this.offset < this.input.length() && Character.isWhitespace(this.input.charAt(this.offset))) {
            this.offset++;
        }
    }

    private boolean take(final char character) {
        if (this.offset < this.input.length() && this.input.charAt(this.offset) == character) {
            this.offset++;
            return true;
        }
        return false;
    }

    private boolean word(final String word) {
        if (this.input.startsWith(word, this.offset) && (this.offset + word.length() == this.input.length()
                || !Character.isLetterOrDigit(this.input.charAt(this.offset + word.length()))
                && this.input.charAt(this.offset + word.length()) != '_')) {
            this.offset += word.length();
            return true;
        }
        return false;
    }
}
