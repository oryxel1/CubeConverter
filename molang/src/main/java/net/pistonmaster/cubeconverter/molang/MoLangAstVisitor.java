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

import org.antlr.v4.runtime.RuleContext;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.TokenStream;
import org.antlr.v4.runtime.misc.Interval;
import net.pistonmaster.cubeconverter.molang.BedrockParser.ArgumentsContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.AtomContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.BinaryExpressionContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.ConditionalContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.ExpressionContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.ProgramContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.StatementContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.StatementsContext;
import net.pistonmaster.cubeconverter.molang.BedrockParser.SuffixContext;
import net.pistonmaster.cubeconverter.molang.parser.ast.AccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ArrayAccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.BinaryExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.CallExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ExecutionScopeExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.IdentifierExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.StatementExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.StringExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.TernaryConditionalExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.UnaryExpression;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static net.pistonmaster.cubeconverter.molang.MoLangParser.error;

final class MoLangAstVisitor extends BedrockBaseVisitor<Expression> {

    private final Set<Expression> grouped;
    private final TokenStream tokens;
    private boolean complex;

    MoLangAstVisitor(final Set<Expression> grouped, final TokenStream tokens) {
        this.tokens = tokens;
        this.grouped = grouped;
    }

    // A later syntax error must not mask an invalid assignment target or
    // member in an already completed operand. Visit only completed rules.
    void checkPrefix(final RuleContext context) {
        if (context == null) {
            return;
        }
        checkPrefix(context.getParent());
        if (context instanceof ProgramContext program && program.body != null) {
            statements(program.body);
        } else if (context instanceof ExpressionContext expression && expression.left != null) {
            final Expression left = visitConditional(expression.left);
            if (expression.eq != null) {
                requireMember(left, expression.eq);
            }
        } else if (context instanceof BinaryExpressionContext binary && binary.left != null) {
            visitBinaryExpression(binary.left);
        } else if (context instanceof AtomContext atom && (atom.inner != null || atom.body != null
                || atom.fraction != null || atom.unit != null || !atom.parts.isEmpty())) {
            visitAtom(atom);
        } else if (context instanceof SuffixContext call && call.args != null) {
            call.args.values.forEach(this::visitExpression);
        } else if (context instanceof ArgumentsContext arguments) {
            arguments.values.forEach(this::visitExpression);
        } else if (context instanceof ConditionalContext conditional && conditional.condition != null) {
            visitBinaryExpression(conditional.condition);
            if (conditional.yes != null) {
                visitExpression(conditional.yes);
            }
        } else if (context instanceof StatementsContext statements) {
            for (final StatementContext statement : statements.items) {
                visitExpression(statement.value);
            }
        } else if (context instanceof SuffixContext suffix && suffix.index != null) {
            visitExpression(suffix.index);
        } else if (context instanceof StatementContext statement && statement.value != null) {
            visitExpression(statement.value);
        }
    }

    List<Expression> build(final ProgramContext program) {
        if (program.body == null) {
            return List.of();
        }
        final List<Expression> body = statements(program.body);
        if (complex) {
            if (program.body.stop.getType() != BedrockLexer.SEMI) {
                throw error(program.end,
                        "An expression with assignments or statements must end with a semicolon");
            }
            body.add(FloatExpression.ZERO);
        } else if (body.get(0) instanceof UnaryExpression unary && unary.op() == UnaryExpression.Op.RETURN) {
            return List.of(FloatExpression.ZERO);
        }
        return List.copyOf(body);
    }

    private List<Expression> statements(final StatementsContext ctx) {
        final List<Expression> body = new ArrayList<>(ctx.items.size() + 1);
        complex |= ctx.items.size() > 1 || ctx.stop.getType() == BedrockLexer.SEMI;
        boolean returned = false;
        for (final StatementContext statement : ctx.items) {
            if (returned) {
                throw error(statement.start, "A return must be the final statement in its scope");
            }
            returned = statement.keyword != null;
            body.add(statementValue(visit(statement.value), returned));
        }
        return body;
    }

    @Override
    public Expression visitExpression(final ExpressionContext ctx) {
        final Expression left = visitConditional(ctx.left);
        if (ctx.eq == null) {
            return left;
        }
        complex = true;
        requireMember(left, ctx.eq);
        return new BinaryExpression(BinaryExpression.Op.ASSIGN, left, visitConditional(ctx.right));
    }

    @Override
    public Expression visitConditional(final ConditionalContext ctx) {
        final Expression condition = visitBinaryExpression(ctx.condition);
        if (ctx.yes == null) {
            return condition;
        }
        final Expression selected = visitExpression(ctx.yes);
        return ctx.no == null
                ? new BinaryExpression(BinaryExpression.Op.CONDITIONAL, condition, selected)
                : new TernaryConditionalExpression(condition, selected, visitExpression(ctx.no));
    }

    @Override
    public Expression visitBinaryExpression(final BinaryExpressionContext ctx) {
        // Follow the left spine back up through parent links. A flat chain can
        // contain thousands of operators without consuming the Java stack.
        BinaryExpressionContext node = ctx;
        while (node.left != null) {
            node = node.left;
        }
        Expression value = node.base != null ? visitAtom(node.base) : negate(node.op, visitBinaryExpression(node.operand));
        while (node != ctx) {
            node = (BinaryExpressionContext) node.getParent();
            value = binary(node.op, value, visitBinaryExpression(node.right));
        }
        return value;
    }

    @Override
    public Expression visitAtom(final AtomContext ctx) {
        Expression value = primary(ctx);
        for (int i = 0; i < ctx.parts.size(); i++) {
            final SuffixContext part = ctx.parts.get(i);
            if (part.member != null || part.dot != null) {
                if (part.member != null && part.member.getType() == BedrockLexer.RESERVED_MEMBER) {
                    throw MoLangParser.unexpectedMember(part.member);
                }
                if (part.dot != null && (part.name == null || part.name.getType() != BedrockLexer.ID
                        && part.name.getType() != BedrockLexer.FLOAT_SUFFIX)) {
                    final Token token = tokens.get(part.dot.getTokenIndex() + 1);
                    throw MoLangParser.unexpected(token, tokens);
                }
                Token last = part.stop;
                final int start = part.member == null ? part.name.getStartIndex() : part.member.getStartIndex() + 1;
                if (isResource(value)) {
                    // Bedrock binds contiguous dots and numeric segments as one alias.
                    while (i + 1 < ctx.parts.size() && continuesAlias(last, ctx.parts.get(i + 1))) {
                        last = ctx.parts.get(++i).stop;
                    }
                }
                final Interval alias = Interval.of(start, last.getStopIndex());
                value = new AccessExpression(value, part.start.getInputStream().getText(alias));
            } else if (part.index != null) {
                value = new ArrayAccessExpression(value, visitExpression(part.index));
            } else {
                value = visitCall(value, part);
            }
        }
        return value;
    }

    private static boolean isResource(final Expression object) {
        return object instanceof IdentifierExpression identifier
                && (identifier.name().equals("texture") || identifier.name().equals("geometry")
                        || identifier.name().equals("material"));
    }

    private static boolean continuesAlias(final Token previous, final SuffixContext next) {
        if (next.member != null) {
            return next.member.getStartIndex() == previous.getStopIndex() + 1;
        }
        if (next.dot == null || next.dot.getStartIndex() != previous.getStopIndex() + 1) {
            return false;
        }
        if (next.name != null) {
            // The adjacent dot already belongs to this alias. A separated
            // identifier cannot start a second member without its own dot.
            throw error(next.name, "Unexpected token " + next.name.getText());
        }
        if (next.number == null) {
            return true;
        }
        if (next.tail != null && next.tail.getStartIndex() != next.number.getStopIndex() + 1) {
            throw error(next.tail, "Unexpected token " + next.tail.getText());
        }
        return next.number.getStartIndex() == next.dot.getStopIndex() + 1 && resourceNamePart(next.number.getText());
    }

    private Expression primary(final AtomContext ctx) {
        if (ctx.body != null) {
            return new ExecutionScopeExpression(List.copyOf(statements(ctx.body)));
        }
        if (ctx.inner != null) {
            final Expression value = visitExpression(ctx.inner);
            if (ctx.separator == null) {
                return group(value, grouped);
            }
            complex = true;
            return scope(value, ctx.tail == null ? List.of() : statements(ctx.tail));
        }
        final Token token = ctx.start;
        final Expression result = switch (token.getType()) {
            case BedrockLexer.NUMBER -> FloatExpression.of(Float.parseFloat(token.getText()));
            case BedrockLexer.DOT -> fraction(ctx.fraction);
            case BedrockLexer.STRING -> stringLiteral(token);
            case BedrockLexer.TRUE -> FloatExpression.ONE;
            case BedrockLexer.FALSE -> FloatExpression.ZERO;
            case BedrockLexer.ID, BedrockLexer.FLOAT_SUFFIX -> new IdentifierExpression(token.getText());
            case BedrockLexer.BREAK -> new StatementExpression(StatementExpression.Op.BREAK);
            case BedrockLexer.CONTINUE -> new StatementExpression(StatementExpression.Op.CONTINUE);
            default -> throw error(token, "Expected an expression");
        };
        if (ctx.unit != null && !floatSuffix(ctx.fraction == null ? token : ctx.fraction, ctx.unit)) {
            throw error(ctx.unit, "Unexpected token " + ctx.unit.getText());
        }
        return result;
    }

    private static Expression statementValue(final Expression parsed, final boolean returning) {
        final Expression value = parsed instanceof ExecutionScopeExpression
                ? new BinaryExpression(BinaryExpression.Op.CONDITIONAL, FloatExpression.ONE, parsed) : parsed;
        return returning ? new UnaryExpression(UnaryExpression.Op.RETURN, value) : value;
    }

    private static Expression scope(final Expression first, final List<Expression> tail) {
        final List<Expression> body = new ArrayList<>();
        body.add(statementValue(first, false));
        body.addAll(tail);
        return new ExecutionScopeExpression(List.copyOf(body));
    }

    private static Expression group(final Expression value, final Set<Expression> grouped) {
        if (grouped != null && !(value instanceof FloatExpression
                || value instanceof StringExpression || value instanceof IdentifierExpression)) {
            grouped.add(value);
        }
        return value;
    }

    private static void requireMember(final Expression value, final Token token) {
        if (!(value instanceof AccessExpression)) {
            throw error(token, "An assignment requires a variable member on its left side");
        }
    }

    private static Expression stringLiteral(final Token token) {
        final Interval content = Interval.of(token.getStartIndex() + 1, token.getStopIndex() - 1);
        return new StringExpression(token.getInputStream().getText(content));
    }

    // Vanilla controllers allow a trailing f on a literal. The same text
    // remains part of an identifier inside a resource alias.
    static boolean floatSuffix(final Token number, final Token unit) {
        if (unit.getType() != BedrockLexer.FLOAT_SUFFIX || unit.getStartIndex() != number.getStopIndex() + 1) {
            return false;
        }
        final int after = unit.getStopIndex() + 1;
        return after == unit.getInputStream().size()
                || !unit.getInputStream().getText(Interval.of(after, after)).equals(".");
    }

    private static Expression fraction(final Token token) {
        final String text = token.getText();
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isDigit(text.charAt(i))) {
                throw error(token, "Expected decimal digits after the decimal point");
            }
        }
        return FloatExpression.of(Float.parseFloat("." + text));
    }

    private static Expression negate(final Token op, final Expression value) {
        return new UnaryExpression(op.getType() == BedrockLexer.SUB ? UnaryExpression.Op.ARITHMETICAL_NEGATION
                : UnaryExpression.Op.LOGICAL_NEGATION, value);
    }

    private static boolean resourceNamePart(final String text) {
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z'
                    || c >= '0' && c <= '9' || c == '_' || c == '.')) {
                return false;
            }
        }
        return true;
    }

    private Expression visitCall(final Expression function, final SuffixContext part) {
        final Token token = part.args == null ? part.stop : part.args.start;
        final List<Expression> arguments;
        if (part.args == null) {
            arguments = List.of();
        } else {
            arguments = new ArrayList<>(part.args.values.size());
            for (final ExpressionContext argument : part.args.values) {
                arguments.add(visitExpression(argument));
            }
        }
        if (function instanceof IdentifierExpression identifier) {
            if (identifier.name().equalsIgnoreCase("loop")) {
                if (arguments.size() != 2 || !(arguments.get(1) instanceof ExecutionScopeExpression)) {
                    throw error(token, "A loop requires a count and a scope");
                }
            } else if (identifier.name().equalsIgnoreCase("for_each")) {
                if (arguments.size() != 3 || !(arguments.get(0) instanceof AccessExpression)
                        || !(arguments.get(2) instanceof ExecutionScopeExpression)) {
                    throw error(token, "A for_each requires a variable, an array and a scope");
                }
            }
        }
        return new CallExpression(function, List.copyOf(arguments));
    }

    private static Expression binary(final Token token, final Expression left, final Expression right) {
        final BinaryExpression.Op op = switch (token.getType()) {
            case BedrockLexer.ARROW -> BinaryExpression.Op.ARROW;
            case BedrockLexer.AND -> BinaryExpression.Op.AND;
            case BedrockLexer.OR -> BinaryExpression.Op.OR;
            case BedrockLexer.LT -> BinaryExpression.Op.LT;
            case BedrockLexer.LTE -> BinaryExpression.Op.LTE;
            case BedrockLexer.GT -> BinaryExpression.Op.GT;
            case BedrockLexer.GTE -> BinaryExpression.Op.GTE;
            case BedrockLexer.ADD -> BinaryExpression.Op.ADD;
            case BedrockLexer.SUB -> BinaryExpression.Op.SUB;
            case BedrockLexer.MUL -> BinaryExpression.Op.MUL;
            case BedrockLexer.DIV -> BinaryExpression.Op.DIV;
            case BedrockLexer.NULL_COALESCE -> BinaryExpression.Op.NULL_COALESCE;
            case BedrockLexer.EQ -> BinaryExpression.Op.EQ;
            case BedrockLexer.NEQ -> BinaryExpression.Op.NEQ;
            default -> throw error(token, "Unknown operator");
        };
        return new BinaryExpression(op, left, right);
    }

}
