/*
 * This file is part of mocha, licensed under the MIT license
 *
 * Copyright (c) 2021-2025 Unnamed Team
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package net.pistonmaster.cubeconverter.molang.parser.ast;

import io.netty.buffer.ByteBuf;
import org.jetbrains.annotations.NotNull;
import net.pistonmaster.cubeconverter.molang.parser.util.ExprBytesUtils;

import java.util.Objects;

import static java.util.Objects.requireNonNull;

/**
 * Ternary conditional expression implementation, similar to
 * "if {...} else {...}" expressions in other languages.
 *
 * <p>If the {@code conditional} expression evaluates to a
 * truthy value, then {@code trueExpression} is evaluated
 * as the result, otherwise, {@code falseExpression} is.</p>
 *
 * <p>Example ternary conditional expressions: {@code true ? 1 : 0},
 * {@code (age > 18) ? 'adult' : 'minor'}, {@code open ? 'open' : 'closed'}</p>
 *
 * @since 3.0.0
 */
public final class TernaryConditionalExpression implements Expression {
    private Expression conditional;
    private Expression trueExpression;
    private Expression falseExpression;

    public TernaryConditionalExpression(ByteBuf buf) {
        this(
                ExprBytesUtils.readExpression(buf),
                ExprBytesUtils.readExpression(buf),
                ExprBytesUtils.readExpression(buf)
        );
    }

    public TernaryConditionalExpression(final @NotNull Expression conditional, final @NotNull Expression trueExpression, final @NotNull Expression falseExpression) {
        this.conditional = requireNonNull(conditional, "conditional");
        this.trueExpression = requireNonNull(trueExpression, "trueExpression");
        this.falseExpression = requireNonNull(falseExpression, "falseExpression");
    }

    /**
     * Gets the expression condition.
     *
     * @since 3.0.0
     */
    public @NotNull Expression condition() {
        return conditional;
    }

    /**
     * Sets the expression condition.
     *
     * @param condition The condition
     * @since 3.0.0
     */
    public void condition(final @NotNull Expression condition) {
        this.conditional = requireNonNull(condition, "condition");
    }

    /**
     * Gets the expression that should be used when
     * condition is evaluated as a truthy value.
     *
     * @since 3.0.0
     */
    public @NotNull Expression trueExpression() {
        return trueExpression;
    }

    /**
     * Sets the expression that should be used when
     * condition is evaluated as a truthy value.
     *
     * @param trueExpression The true expression
     * @since 3.0.0
     */
    public void trueExpression(final @NotNull Expression trueExpression) {
        this.trueExpression = requireNonNull(trueExpression, "trueExpression");
    }

    /**
     * Gets the expression that should be used when
     * condition is evaluated as a falsy value.
     *
     * @since 3.0.0
     */
    public @NotNull Expression falseExpression() {
        return falseExpression;
    }

    /**
     * Sets the expression that should be used when
     * condition is evaluated as a falsy value.
     *
     * @param falseExpression The false expression
     * @since 3.0.0
     */
    public void falseExpression(final @NotNull Expression falseExpression) {
        this.falseExpression = requireNonNull(falseExpression, "falseExpression");
    }

    @Override
    public <R> R visit(final @NotNull ExpressionVisitor<R> visitor) {
        return visitor.visitTernaryConditional(this);
    }

    @Override
    public void write(ByteBuf buf) {
        ExprBytesUtils.writeExpression(conditional, buf);
        ExprBytesUtils.writeExpression(trueExpression, buf);
        ExprBytesUtils.writeExpression(falseExpression, buf);
    }

    @Override
    public String toString() {
        // the condition must bind tighter than "?", and the true branch can't end
        // with a "?" without ":" of its own, it would take this conditional's ":"
        final boolean conditionParentheses = BinaryExpression.printPrecedence(conditional)
                <= BinaryExpression.Op.CONDITIONAL.precedence();
        return BinaryExpression.parenthesize(conditional, conditionParentheses) + "?"
                + BinaryExpression.parenthesize(trueExpression, endsWithOpenConditional(trueExpression)) + ":"
                + falseExpression;
    }

    private static boolean endsWithOpenConditional(final @NotNull Expression expression) {
        if (expression instanceof BinaryExpression binary) {
            return binary.op() == BinaryExpression.Op.CONDITIONAL
                    || (!binary.rightNeedsParentheses() && endsWithOpenConditional(binary.right()));
        } else if (expression instanceof TernaryConditionalExpression ternary) {
            return endsWithOpenConditional(ternary.falseExpression());
        }
        return false;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TernaryConditionalExpression that = (TernaryConditionalExpression) o;
        return conditional.equals(that.conditional)
                && trueExpression.equals(that.trueExpression)
                && falseExpression.equals(that.falseExpression);
    }

    @Override
    public int hashCode() {
        return Objects.hash(conditional, trueExpression, falseExpression);
    }

}
