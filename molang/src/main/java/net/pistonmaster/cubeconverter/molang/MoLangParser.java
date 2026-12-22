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

import org.antlr.v4.runtime.BailErrorStrategy;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CodePointBuffer;
import org.antlr.v4.runtime.CodePointCharStream;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.atn.ParserATNSimulator;
import org.antlr.v4.runtime.atn.PredictionMode;
import org.antlr.v4.runtime.misc.ParseCancellationException;
import net.pistonmaster.cubeconverter.molang.lexer.Cursor;
import net.pistonmaster.cubeconverter.molang.parser.ParseException;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/** Builds Mocha expressions with assignment precedence and modern nested Molang conditionals. */
public final class MoLangParser {

    private static final int MAX_RETAINED_TOKENS = 1024;

    // Concurrent callers acquire the idle parser exclusively or use their own.
    private static final AtomicReference<BoundedParser> IDLE = new AtomicReference<>();

    private MoLangParser() {
    }

    public static List<Expression> parse(final String source) throws IOException {
        return parse(source, null);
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
        final Set<Expression> grouped = Collections.newSetFromMap(new IdentityHashMap<>(4));
        return new Syntax(parse(source, grouped), grouped);
    }

    private static List<Expression> parse(final String source, final Set<Expression> grouped) throws IOException {
        final BoundedParser idle = IDLE.getAndSet(null);
        final BoundedParser parser = idle == null ? new BoundedParser() : idle;
        parser.lexer.setInputStream(input(source));
        final MoLangAstVisitor visitor = new MoLangAstVisitor(grouped, parser.tokens);
        try {
            final List<Expression> body = visitor.build(parser.readProgram(visitor));
            // Exceptions can expose the token source. Only recycle after success,
            // detach the source text and discard unusually large backing arrays.
            if (parser.tokens.size() <= MAX_RETAINED_TOKENS) {
                parser.release();
                IDLE.compareAndSet(null, parser);
            }
            return body;
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }
    }

    static UncheckedIOException unexpected(final Token token, final TokenStream tokens) {
        if (token.getType() == BedrockLexer.NUMBER) {
            final Token unit = token.getTokenIndex() == tokens.index()
                    ? tokens.LT(2) : tokens.get(token.getTokenIndex() + 1);
            if (MoLangAstVisitor.floatSuffix(token, unit)) {
                return error(token, "Unexpected token " + token.getText() + unit.getText());
            }
        }
        if (token.getType() == BedrockLexer.MEMBER || token.getType() == BedrockLexer.RESERVED_MEMBER) {
            return error(token, "Unexpected token .");
        }
        return error(token, "Unexpected token " + token.getText());
    }

    static UncheckedIOException unexpectedMember(final Token token) {
        final Cursor position = new Cursor(token.getStartIndex() + 2, token.getLine(), token.getCharPositionInLine() + 2);
        return new UncheckedIOException(new ParseException("Unexpected token " + token.getText().substring(1), position));
    }

    // Most expressions fit in Latin-1. Avoid an intermediate UTF-16 buffer
    // while keeping ANTLR's code point indexing for other inputs.
    private static CharStream input(final String source) {
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) > 0xFF) {
                return CharStreams.fromString(source);
            }
        }
        final byte[] bytes = source.getBytes(StandardCharsets.ISO_8859_1);
        return CodePointCharStream.fromBuffer(CodePointBuffer.withBytes(ByteBuffer.wrap(bytes)));
    }

    private static Cursor cursor(final Token token) {
        return new Cursor(token.getStartIndex() + 1, token.getLine(), token.getCharPositionInLine() + 1);
    }

    static UncheckedIOException error(final Token token, final String message) {
        return new UncheckedIOException(new ParseException(message, cursor(token)));
    }

    private static final class BoundedParser extends BedrockParser {
        private final BedrockLexer lexer = new BedrockLexer(null);
        private final CommonTokenStream tokens = new CommonTokenStream(lexer);

        BoundedParser() {
            super(null);
            lexer.removeErrorListeners();
            removeErrorListeners();
            setErrorHandler(new BailErrorStrategy());
            setTokenStream(tokens);
            // The visitor uses labeled rule fields instead of child lists and terminal nodes.
            setBuildParseTree(false);
            getInterpreter().setPredictionMode(PredictionMode.SLL);
        }

        ProgramContext readProgram(final MoLangAstVisitor visitor) {
            try {
                return program();
            } catch (ParseCancellationException failure) {
                if (failure.getCause() instanceof RecognitionException recognition) {
                    visitor.checkPrefix(recognition.getCtx());
                }
                final Token current = tokens.LT(1);
                if ((current.getType() == BedrockLexer.MEMBER || current.getType() == BedrockLexer.RESERVED_MEMBER)
                        && (tokens.index() == 0 || tokens.LA(-1) != BedrockLexer.DOT)) {
                    throw unexpectedMember(current);
                }
                throw unexpected(current, tokens);
            }
        }

        void release() {
            lexer.setInputStream(null);
            tokens.setTokenSource(lexer);
            // The simulator can retain the last prediction context across reset.
            // Replace it before publishing the idle parser, keeping ANTLR's shared DFA.
            setInterpreter(new ParserATNSimulator(this, _ATN, _decisionToDFA, _sharedContextCache));
            getInterpreter().setPredictionMode(PredictionMode.SLL);
            setTokenStream(tokens);
        }

        // A completed condition or assignment target adds one level while
        // parsing its branches or right operand. Flat chains replace their
        // current context and do not increase nesting.
        @Override
        public void enterRecursionRule(final ParserRuleContext context, final int state, final int rule, final int precedence) {
            int depth = 1;
            for (ParserRuleContext parent = getContext(); parent != null; parent = parent.getParent()) {
                if (parent instanceof BinaryExpressionContext
                        || parent instanceof ConditionalContext conditional && conditional.condition != null
                        || parent instanceof ExpressionContext expression && expression.eq != null) {
                    depth++;
                }
            }
            if (depth > 64) {
                // A resource limit must bypass callers that recover from malformed syntax.
                throw new UncheckedIOException(new IOException("The Molang expression is too deeply nested"));
            }
            super.enterRecursionRule(context, state, rule, precedence);
        }
    }

    public static final class Syntax {

        private final List<Expression> expressions;
        private final Set<Expression> parenthesized;

        private Syntax(final List<Expression> expressions, final Set<Expression> parenthesized) {
            this.expressions = expressions;
            this.parenthesized = parenthesized;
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
