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

import net.pistonmaster.cubeconverter.molang.lexer.Cursor;
import net.pistonmaster.cubeconverter.molang.lexer.MolangLexer;
import net.pistonmaster.cubeconverter.molang.lexer.TokenKind;
import net.pistonmaster.cubeconverter.molang.parser.ParseException;
import net.pistonmaster.cubeconverter.molang.parser.ast.AccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ArrayAccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.BinaryExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.CallExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ExecutionScopeExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.parser.ast.IdentifierExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.StatementExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.StringExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.TernaryConditionalExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.UnaryExpression;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Builds Mocha expressions with assignment precedence and pack-specific operator rules. */
public final class MoLangParser {

    // A JVM recursion guard, not a limit on the number of terms in a script.
    // Animated UV tables use several nested expressions per frame.
    static final int MAX_NESTING = 256;
    private static final int ASSIGNMENT = 1;
    private static final int CONDITIONAL = 2;
    private static final int COALESCE = 3;
    private static final int UNARY = 1100;
    private static final Pattern FLOAT_SUFFIX =
            Pattern.compile("(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?[fF](?![\\w.])");
    /** Operator changes are keyed by the authoring pack, independently of the client target. */
    public enum Rules {
        LEGACY, V1_18_10, MODERN;

        public static Rules forPack(String minimumEngineVersion) {
            if (minimumEngineVersion == null || minimumEngineVersion.isEmpty()) return MODERN;
            String[] parts = minimumEngineVersion.split("[.+-]", 4);
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            if (major != 1) return major > 1 ? MODERN : LEGACY;
            if (minor != 18) return minor > 18 ? MODERN : LEGACY;
            return patch >= 20 ? MODERN : patch >= 10 ? V1_18_10 : LEGACY;
        }

        int precedence(BinaryExpression.Op op) {
            if (this == MODERN) return op.precedence();
            return switch (op) {
                case AND -> BinaryExpression.Op.OR.precedence();
                case OR -> BinaryExpression.Op.AND.precedence();
                case LT, LTE, GT, GTE -> BinaryExpression.Op.EQ.precedence();
                case EQ, NEQ -> BinaryExpression.Op.LT.precedence();
                default -> op.precedence();
            };
        }
    }

    private final Rules rules;
    private final MolangLexer lexer;
    private final String source;
    private final Set<Expression> parenthesized = Collections.newSetFromMap(new IdentityHashMap<>());
    private int depth;
    private boolean complex;
    private TokenKind previous;

    private MoLangParser(final MolangLexer lexer, final String source, Rules rules) {
        this.rules = rules;
        this.lexer = lexer;
        this.source = source;
    }

    public static List<Expression> parse(final String source) throws IOException {
        return parseSyntax(source).expressions();
    }

    public static List<Expression> parse(final Reader reader) throws IOException {
        final StringBuilder source = new StringBuilder();
        final char[] buffer = new char[1024];
        int length;
        while ((length = reader.read(buffer)) != -1) {
            source.append(buffer, 0, length);
        }
        return parse(source.toString());
    }

    /** Retain compound-node grouping for consumers whose admission rules depend on it. */
    public static Syntax parseSyntax(final String source) throws IOException {
        return parseSyntax(source, Rules.MODERN);
    }

    public static Syntax parseSyntax(String source, Rules rules) throws IOException {
        final String expression = numericSuffixes(source);
        try (MolangLexer lexer = MolangLexer.lexer(expression)) {
            lexer.next();
            final MoLangParser parser = new MoLangParser(lexer, expression, rules);
            if (parser.kind() == TokenKind.SEMICOLON) {
                throw parser.error("An expression cannot begin with a semicolon");
            }
            final List<Expression> expressions = parser.statements(TokenKind.EOF);
            if (parser.complex && parser.previous != TokenKind.SEMICOLON) {
                throw parser.error("An expression with assignments or statements must end with a semicolon");
            }
            if (!parser.complex && !expressions.isEmpty()
                    && expressions.get(0) instanceof UnaryExpression unary && unary.op() == UnaryExpression.Op.RETURN) {
                return new Syntax(List.of(FloatExpression.ZERO), parser.parenthesized);
            }
            if (parser.complex) {
                final List<Expression> body = new ArrayList<>(expressions);
                body.add(FloatExpression.ZERO);
                return new Syntax(body, parser.parenthesized);
            }
            return new Syntax(expressions, parser.parenthesized);
        }
    }

    private void next() throws IOException {
        this.previous = this.kind();
        this.complex |= this.previous == TokenKind.EQ || this.previous == TokenKind.SEMICOLON;
        this.lexer.next();
    }

    private TokenKind kind() {
        return this.lexer.current().kind();
    }

    private void expect(final TokenKind kind) throws IOException {
        if (this.kind() != kind) {
            throw this.error("Expected " + kind);
        }
        this.next();
    }

    private Cursor cursor(final int offset) {
        // Token offsets are UTF-16 indices. Diagnostics use one-based Unicode positions.
        final int lineStart = this.source.lastIndexOf('\n', offset - 1) + 1;
        int line = 1;
        for (int i = 0; i < lineStart; i++) {
            if (this.source.charAt(i) == '\n') {
                line++;
            }
        }
        return new Cursor(this.source.codePointCount(0, offset) + 1, line, this.source.codePointCount(lineStart, offset) + 1);
    }

    private ParseException error(final String message) {
        return new ParseException(message + ", found " + this.kind(), this.cursor(this.lexer.current().start()));
    }

    private List<Expression> statements(final TokenKind end) throws IOException {
        final List<Expression> expressions = new ArrayList<>();
        while (this.kind() != end) {
            if (this.kind() == TokenKind.SEMICOLON) {
                this.next();
                continue;
            }
            final boolean returning = this.kind() == TokenKind.RETURN;
            if (returning) {
                this.next();
            }
            final Expression parsed = this.expression(0);
            final Expression expression = parsed instanceof ExecutionScopeExpression
                    ? new BinaryExpression(BinaryExpression.Op.CONDITIONAL, FloatExpression.ONE, parsed) : parsed;
            expressions.add(returning ? new UnaryExpression(UnaryExpression.Op.RETURN, expression) : expression);
            if (this.kind() != end) {
                this.expect(TokenKind.SEMICOLON);
            }
            if (returning) {
                while (this.kind() == TokenKind.SEMICOLON) {
                    this.next();
                }
                if (this.kind() != end) {
                    throw this.error("A return must be the final statement in its scope");
                }
            }
        }
        return List.copyOf(expressions);
    }

    private Expression expression(final int minimum) throws IOException {
        if (++this.depth > MAX_NESTING) {
            throw new IOException("The Molang expression is too deeply nested");
        }
        try {
            Expression left = this.prefix();
            while (true) {
                if (this.kind() == TokenKind.DOT) {
                    left = this.member(left);
                } else if (this.kind() == TokenKind.LPAREN) {
                    this.next();
                    final List<Expression> arguments = new ArrayList<>();
                    if (this.kind() != TokenKind.RPAREN) {
                        do {
                            arguments.add(this.expression(0));
                            if (this.kind() != TokenKind.COMMA) {
                                break;
                            }
                            this.next();
                        } while (true);
                    }
                    this.expect(TokenKind.RPAREN);
                    left = this.call(left, List.copyOf(arguments));
                } else if (this.kind() == TokenKind.LBRACKET) {
                    this.next();
                    final Expression index = this.expression(0);
                    this.expect(TokenKind.RBRACKET);
                    left = new ArrayAccessExpression(left, index);
                } else if (this.kind() == TokenKind.QUES) {
                    if (minimum >= CONDITIONAL) {
                        return left;
                    }
                    this.next();
                    final Expression selected = this.expression(0);
                    if (this.kind() == TokenKind.COLON) {
                        this.next();
                        left =
                                new TernaryConditionalExpression(
                                        left, selected, this.expression(rules == Rules.LEGACY ? CONDITIONAL : 0));
                    } else {
                        left =
                                new BinaryExpression(
                                        BinaryExpression.Op.CONDITIONAL, left, selected);
                    }
                } else {
                    final BinaryExpression.Op operation = operation(this.kind());
                    if (operation == null) {
                        return left;
                    }
                    final int precedence =
                        switch (operation) {
                            case ASSIGN -> ASSIGNMENT;
                            case CONDITIONAL -> CONDITIONAL;
                            case NULL_COALESCE -> COALESCE;
                            default -> rules.precedence(operation);
                        };
                    if (minimum >= precedence) {
                        return left;
                    }
                    if (operation == BinaryExpression.Op.ASSIGN && !(left instanceof AccessExpression)) {
                        throw this.error("An assignment requires a variable member on its left side");
                    }
                    this.next();
                    left = new BinaryExpression(operation, left, this.expression(precedence));
                }
            }
        } finally {
            this.depth--;
        }
    }

    private Expression member(final Expression object) throws IOException {
        this.next();
        final boolean resource = object instanceof IdentifierExpression identifier
                && (identifier.name().equalsIgnoreCase("texture") || identifier.name().equalsIgnoreCase("geometry")
                        || identifier.name().equalsIgnoreCase("material"));
        if (this.kind() != TokenKind.IDENTIFIER && !(resource && this.kind() == TokenKind.FLOAT)) {
            throw this.error("Expected " + TokenKind.IDENTIFIER);
        }
        if (resource) {
            // Resource namespaces bind flat aliases. Later dots and numeric
            // segments belong to that name, including their original spelling.
            final int start = this.lexer.current().start();
            int end = this.lexer.current().end();
            while (end < this.source.length() && resourceNamePart(this.source.charAt(end))) {
                end++;
            }
            final String property = this.source.substring(start, end);
            do {
                this.next();
            } while (this.kind() != TokenKind.EOF && this.lexer.current().start() < end);
            return new AccessExpression(object, property);
        }
        final String property = this.lexer.current().value();
        this.next();
        return new AccessExpression(object, property);
    }

    private static boolean resourceNamePart(final char value) {
        return value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z'
                || value >= '0' && value <= '9' || value == '_' || value == '.';
    }

    private Expression prefix() throws IOException {
        final var token = this.lexer.current();
        this.next();
        return switch (token.kind()) {
            case FLOAT -> FloatExpression.of(Float.parseFloat(token.value()));
            case DOT -> {
                if (this.kind() != TokenKind.FLOAT
                        || !this.lexer.current().value().chars().allMatch(value -> value >= '0' && value <= '9')) {
                    throw this.error("Expected decimal digits after the decimal point");
                }
                final Expression value = FloatExpression.of(Float.parseFloat("." + this.lexer.current().value()));
                this.next();
                yield value;
            }
            case STRING -> new StringExpression(token.value());
            case TRUE -> FloatExpression.ONE;
            case FALSE -> FloatExpression.ZERO;
            case IDENTIFIER -> new IdentifierExpression(token.value());
            case LPAREN -> {
                final Expression value = this.expression(0);
                if (this.kind() == TokenKind.SEMICOLON) {
                    // Bedrock runs a parenthesized statement list like a brace scope, for example
                    // "v.first ? (v.a = 1; v.b = 2;) : (v.a = 3;);" in The Hive's studio lights.
                    this.next();
                    final List<Expression> body = new ArrayList<>();
                    body.add(value instanceof ExecutionScopeExpression
                            ? new BinaryExpression(BinaryExpression.Op.CONDITIONAL, FloatExpression.ONE, value) : value);
                    body.addAll(this.statements(TokenKind.RPAREN));
                    this.expect(TokenKind.RPAREN);
                    yield new ExecutionScopeExpression(List.copyOf(body));
                }
                this.expect(TokenKind.RPAREN);
                if (!(value instanceof FloatExpression || value instanceof StringExpression || value instanceof IdentifierExpression)) {
                    this.parenthesized.add(value);
                }
                yield value;
            }
            case LBRACE -> {
                if (this.kind() == TokenKind.SEMICOLON || this.kind() == TokenKind.RBRACE) {
                    throw this.error("A scope must begin with an expression");
                }
                final List<Expression> body = this.statements(TokenKind.RBRACE);
                this.expect(TokenKind.RBRACE);
                yield new ExecutionScopeExpression(body);
            }
            case SUB ->
                new UnaryExpression(
                        UnaryExpression.Op.ARITHMETICAL_NEGATION, this.expression(UNARY));
            case BANG ->
                new UnaryExpression(
                        UnaryExpression.Op.LOGICAL_NEGATION, this.expression(UNARY));
            case BREAK -> new StatementExpression(StatementExpression.Op.BREAK);
            case CONTINUE -> new StatementExpression(StatementExpression.Op.CONTINUE);
            default ->
                throw new ParseException(
                        "Expected an expression, found " + token.kind(), this.cursor(token.start()));
        };
    }

    private Expression call(final Expression function, final List<Expression> arguments) throws IOException {
        if (function instanceof IdentifierExpression identifier) {
            if (identifier.name().equalsIgnoreCase("loop")) {
                if (arguments.size() != 2 || !(arguments.get(1) instanceof ExecutionScopeExpression)) {
                    throw this.error("A loop requires a count and a scope");
                }
            } else if (identifier.name().equalsIgnoreCase("for_each")) {
                if (arguments.size() != 3 || !(arguments.get(0) instanceof AccessExpression)
                        || !(arguments.get(2) instanceof ExecutionScopeExpression)) {
                    throw this.error("A for_each requires a variable, an array and a scope");
                }
            }
        }
        return new CallExpression(function, arguments);
    }

    private static BinaryExpression.Op operation(final TokenKind kind) {
        return switch (kind) {
            case AMPAMP -> BinaryExpression.Op.AND;
            case BARBAR -> BinaryExpression.Op.OR;
            case LT -> BinaryExpression.Op.LT;
            case LTE -> BinaryExpression.Op.LTE;
            case GT -> BinaryExpression.Op.GT;
            case GTE -> BinaryExpression.Op.GTE;
            case PLUS -> BinaryExpression.Op.ADD;
            case SUB -> BinaryExpression.Op.SUB;
            case STAR -> BinaryExpression.Op.MUL;
            case SLASH -> BinaryExpression.Op.DIV;
            case QUESQUES -> BinaryExpression.Op.NULL_COALESCE;
            case EQ -> BinaryExpression.Op.ASSIGN;
            case EQEQ -> BinaryExpression.Op.EQ;
            case BANGEQ -> BinaryExpression.Op.NEQ;
            case ARROW -> BinaryExpression.Op.ARROW;
            default -> null;
        };
    }

    // Vanilla player controllers retain C-style float suffixes. Preserve quoted values.
    private static String numericSuffixes(final String expression) {
        final StringBuilder result = new StringBuilder();
        char quote = 0;
        int index = 0;
        while (index < expression.length()) {
            final char current = expression.charAt(index++);
            if (quote != 0) {
                result.append(current);
                if (current == '\\' && index < expression.length()) {
                    result.append(expression.charAt(index++));
                } else if (current == quote) {
                    quote = 0;
                }
                continue;
            }
            if (current == '\'' || current == '"') {
                quote = current;
            }
            if ((Character.isDigit(current) || current == '.')
                    && (index == 1
                            || !Character.isJavaIdentifierPart(expression.charAt(index - 2))
                                    && expression.charAt(index - 2) != '.')) {
                final var match =
                        FLOAT_SUFFIX.matcher(expression).region(index - 1, expression.length());
                if (match.lookingAt()) {
                    // Leave token offsets unchanged for diagnostics after a float suffix.
                    result.append(expression, index - 1, match.end() - 1).append(' ');
                    index = match.end();
                    continue;
                }
            }
            result.append(current);
        }
        return result.toString();
    }

    public static final class Syntax {

        private final List<Expression> expressions;
        private final Set<Expression> parenthesized;

        private Syntax(final List<Expression> expressions, final Set<Expression> parenthesized) {
            this.expressions = List.copyOf(expressions);
            final Set<Expression> copy = Collections.newSetFromMap(new IdentityHashMap<>());
            copy.addAll(parenthesized);
            this.parenthesized = Collections.unmodifiableSet(copy);
        }

        public List<Expression> expressions() {
            return this.expressions;
        }

        /** Literal and identifier nodes do not retain grouping metadata. */
        public boolean isParenthesized(final Expression expression) {
            return this.parenthesized.contains(expression);
        }

    }

}
