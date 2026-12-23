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
import net.pistonmaster.cubeconverter.molang.runtime.ExecutionContext;
import net.pistonmaster.cubeconverter.molang.runtime.ExpressionInterpreter;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.ArrayValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.io.IOException;
import java.lang.invoke.MethodHandles;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.RandomAccess;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.BiConsumer;

/** Compiles native Molang result slots and control flow into bounded host evaluation. */
final class MoLangControlFlow {

    static final String READ = "\0viabedrock_read";
    static final String COALESCE = "\0viabedrock_coalesce";
    static final String EQUAL = "\0viabedrock_equal";
    static final String LOOP = "\0viabedrock_loop";
    static final String FOR_EACH = "\0viabedrock_for_each";
    static final String CONTINUE = "\0viabedrock_continue";
    static final String RETURN = "\0viabedrock_return";
    static final String BREAK = "\0viabedrock_break";
    static final String LOAD = "\0viabedrock_load";
    static final String STORE = "\0viabedrock_store";
    static final String EXECUTE_SCOPE = "\0viabedrock_scope";
    private static final Set<String> RANDOM_MATH = Set.of("random", "random_integer", "die_roll", "die_roll_integer");
    private static final ObjectValue CONSTANT_MATH = MoLangMath.extend((ObjectValue) Scope.standard().get("math"));
    private static final int LOOP_LIMIT = 16384;
    private static final Function.Argument EMPTY_ARGUMENT = new Function.Argument() {
        @Override
        public Expression expression() {
            return null;
        }

        @Override
        public Value eval() {
            return NumberValue.zero();
        }
    };
    // The generated classes join this class's nest, so they reach the frame and result slot directly.
    static final MethodHandles.Lookup LOOKUP = compilerLookup();
    private static final Arguments NO_ARGUMENTS = new Arguments(null, new Node[0], new Expression[0]);
    private int remaining = LOOP_LIMIT;
    // Each evaluation reused one frame, unless a host function evaluates again inside it.
    private Frame frame;
    private int depth;

    MoLangControlFlow() {
    }

    static Lowered lower(final List<Expression> expressions) throws IOException {
        if (expressions.size() == 1 && constantNumber(expressions.get(0), 0)) {
            return new Lowered(List.of(quiet(expressions.get(0))));
        }
        return new Lowered(lower(expressions, 0));
    }

    private static List<Expression> lower(final List<Expression> expressions, final int depth) throws IOException {
        final List<Expression> result = new ArrayList<>(expressions.size());
        for (final Expression expression : expressions) {
            result.add(lower(expression, depth));
        }
        return List.copyOf(result);
    }

    private static Expression lower(final Expression expression, final int depth) throws IOException {
        if (depth > MoLangParser.MAX_NESTING) {
            throw new IOException("The Molang expression is too deeply nested");
        }
        if (constantNumber(expression, depth)) {
            return load(quiet(expression));
        }
        if (expression instanceof UnaryExpression unary) {
            final Expression value = lower(unary.expression(), depth + 1);
            return unary.op() == UnaryExpression.Op.RETURN ? call(RETURN, List.of(value)) : load(new UnaryExpression(unary.op(), value));
        } else if (expression instanceof StatementExpression statement) {
            return call(statement.op() == StatementExpression.Op.BREAK ? BREAK : CONTINUE, List.of());
        } else if (expression instanceof CallExpression function) {
            final List<Expression> arguments = new ArrayList<>();
            final String control = function.function() instanceof IdentifierExpression identifier ? identifier.name().toLowerCase(Locale.ROOT) : "";
            final boolean math = math(function.function());
            for (int index = 0; index < function.arguments().size(); index++) {
                final Expression argument = function.arguments().get(index);
                if (control.equals("for_each") && index == 0) {
                    arguments.add(target(argument, depth + 1));
                } else if ((control.equals("loop") && index == 1 || control.equals("for_each") && index == 2)
                        && argument instanceof ExecutionScopeExpression body) {
                    arguments.add(block(body, depth + 1));
                } else if (!math && !control.equals("loop") && !control.equals("for_each") && (constantNumber(argument, depth + 1) || argument instanceof StringExpression)) {
                    arguments.add(quiet(argument));
                } else {
                    arguments.add(lower(argument, depth + 1));
                }
            }
            if (control.equals("loop")) {
                // A counted loop leaves the result pointer selected by its count or body.
                return call(LOOP, arguments);
            } else if (control.equals("for_each")) {
                return load(call(FOR_EACH, arguments));
            }
            return load(new CallExpression(callee(function.function(), depth + 1), List.copyOf(arguments)));
        } else if (expression instanceof BinaryExpression binary) {
            if (binary.op() == BinaryExpression.Op.ASSIGN) {
                final Expression value = temporary(binary.left()) && constantNumber(binary.right(), depth + 1)
                    ? quiet(binary.right()) : lower(binary.right(), depth + 1);
                return call(STORE, List.of(target(binary.left(), depth + 1), value));
            }
            if (binary.op() == BinaryExpression.Op.NULL_COALESCE) {
                return call(COALESCE, List.of(lower(binary.left(), depth + 1), lower(binary.right(), depth + 1)));
            }
            if (binary.op() == BinaryExpression.Op.CONDITIONAL) {
                return new BinaryExpression(binary.op(), lower(binary.left(), depth + 1), lower(binary.right(), depth + 1));
            }
            if (binary.op() == BinaryExpression.Op.AND || binary.op() == BinaryExpression.Op.OR) {
                // A left-associative chain can have thousands of terms. Balance it without
                // changing evaluation order, short-circuiting or the numeric boolean result.
                final List<Expression> terms = new ArrayList<>();
                Expression cursor = binary;
                while (cursor instanceof BinaryExpression pair && pair.op() == binary.op()) {
                    terms.add(pair.right());
                    cursor = pair.left();
                }
                terms.add(cursor);
                return logical(binary.op(), terms, 0, terms.size(), depth + 1);
            }
            final Expression left = constantNumber(binary.left(), depth + 1) ? quiet(binary.left()) : lower(binary.left(), depth + 1);
            final Expression right = constantNumber(binary.right(), depth + 1) ? quiet(binary.right()) : lower(binary.right(), depth + 1);
            if (binary.op() == BinaryExpression.Op.EQ || binary.op() == BinaryExpression.Op.NEQ) {
                final Expression equality = call(EQUAL, List.of(left, right));
                return load(binary.op() == BinaryExpression.Op.EQ ? equality : new UnaryExpression(UnaryExpression.Op.LOGICAL_NEGATION, equality));
            }
            return load(new BinaryExpression(binary.op(), left, right));
        } else if (expression instanceof TernaryConditionalExpression ternary) {
            return new TernaryConditionalExpression(lower(ternary.condition(), depth + 1), lower(ternary.trueExpression(), depth + 1), lower(ternary.falseExpression(), depth + 1));
        } else if (expression instanceof ExecutionScopeExpression body) {
            return call(EXECUTE_SCOPE, List.of(block(body, depth + 1)));
        } else if (expression instanceof AccessExpression access) {
            final Expression object = lower(access.object(), depth + 1);
            return variable(access.object()) ? call(READ, List.of(object, new StringExpression(access.property())))
                : load(new AccessExpression(object, access.property()));
        } else if (expression instanceof ArrayAccessExpression array) {
            return load(new ArrayAccessExpression(lower(array.array(), depth + 1), lower(array.index(), depth + 1)));
        } else if (expression instanceof StringExpression || expression instanceof IdentifierExpression identifier && identifier.name().equalsIgnoreCase("this")) {
            return load(expression);
        }
        return expression;
    }

    private static Expression logical(final BinaryExpression.Op op, final List<Expression> reversed,
                                      final int start, final int end, final int depth) throws IOException {
        if (end - start == 1) return lower(reversed.get(start), depth);
        final int middle = (start + end) >>> 1;
        return load(new BinaryExpression(op, logical(op, reversed, middle, end, depth),
                logical(op, reversed, start, middle, depth)));
    }

    private static ExecutionScopeExpression block(final ExecutionScopeExpression body, final int depth) throws IOException {
        final List<Expression> expressions = new ArrayList<>(lower(body.expressions(), depth));
        expressions.add(load(FloatExpression.ZERO));
        return new ExecutionScopeExpression(List.copyOf(expressions));
    }

    private static Expression callee(final Expression expression, final int depth) throws IOException {
        return expression instanceof AccessExpression access
            ? new AccessExpression(lower(access.object(), depth), access.property()) : expression;
    }

    private static boolean temporary(final Expression expression) {
        if (expression instanceof AccessExpression access) {
            if (access.object() instanceof IdentifierExpression identifier) {
                return identifier.name().equalsIgnoreCase("temp") || identifier.name().equalsIgnoreCase("t");
            }
            return temporary(access.object());
        }
        return false;
    }

    private static boolean math(final Expression expression) {
        return expression instanceof AccessExpression access && access.object() instanceof IdentifierExpression identifier
            && identifier.name().equalsIgnoreCase("math");
    }

    /** Numeric compiler constants can be embedded in temporary-store and operator payloads. */
    private static boolean constantNumber(final Expression expression, final int depth) {
        if (depth > MoLangParser.MAX_NESTING) {
            return false;
        }
        if (expression instanceof FloatExpression) {
            return true;
        }
        if (expression instanceof AccessExpression access) {
            return math(access) && access.property().equalsIgnoreCase("pi");
        }
        if (expression instanceof UnaryExpression unary) {
            return unary.op() != UnaryExpression.Op.RETURN && constantNumber(unary.expression(), depth + 1);
        }
        if (expression instanceof BinaryExpression binary) {
            return binary.op() != BinaryExpression.Op.ASSIGN && binary.op() != BinaryExpression.Op.ARROW
                && binary.op() != BinaryExpression.Op.NULL_COALESCE
                && constantNumber(binary.left(), depth + 1) && constantNumber(binary.right(), depth + 1);
        }
        if (expression instanceof TernaryConditionalExpression conditional) {
            return constantNumber(conditional.condition(), depth + 1)
                && constantNumber(conditional.trueExpression(), depth + 1) && constantNumber(conditional.falseExpression(), depth + 1);
        }
        if (expression instanceof CallExpression function) {
            return math(function.function())
                && function.function() instanceof AccessExpression access
                && !RANDOM_MATH.contains(access.property().toLowerCase(Locale.ROOT))
                && CONSTANT_MATH.get(access.property()) instanceof Function
                && function.arguments().stream().allMatch(argument -> constantNumber(argument, depth + 1));
        }
        return false;
    }

    /**
     * Fold literal subtrees only after deciding which operations update Bedrock's result slot.
     * Math bindings can differ between scopes that share the same compiled expression.
     */
    private static Expression quiet(final Expression expression) {
        if (expression instanceof BinaryExpression binary) {
            final Expression left = quiet(binary.left());
            final Expression right = quiet(binary.right());
            if (left instanceof FloatExpression a && right instanceof FloatExpression b) {
                final float value = fold(binary.op(), a.value(), b.value());
                if (literal(value)) {
                    return FloatExpression.of(value);
                }
            }
            if (binary.op() == BinaryExpression.Op.EQ || binary.op() == BinaryExpression.Op.NEQ) {
                final Expression equality = call(EQUAL, List.of(left, right));
                return binary.op() == BinaryExpression.Op.EQ ? equality : new UnaryExpression(UnaryExpression.Op.LOGICAL_NEGATION, equality);
            }
            return new BinaryExpression(binary.op(), left, right);
        }
        if (expression instanceof UnaryExpression unary) {
            final Expression operand = quiet(unary.expression());
            if (operand instanceof FloatExpression number) {
                final float value = unary.op() == UnaryExpression.Op.LOGICAL_NEGATION
                        ? (number.value() == 0F ? 1F : 0F) : -number.value();
                if (literal(value)) {
                    return FloatExpression.of(value);
                }
            }
            return new UnaryExpression(unary.op(), operand);
        }
        if (expression instanceof TernaryConditionalExpression conditional) {
            final Expression condition = quiet(conditional.condition());
            if (condition instanceof FloatExpression number) {
                return quiet(number.value() != 0F ? conditional.trueExpression() : conditional.falseExpression());
            }
            return new TernaryConditionalExpression(condition, quiet(conditional.trueExpression()), quiet(conditional.falseExpression()));
        }
        if (expression instanceof CallExpression function) {
            return new CallExpression(function.function(), function.arguments().stream().map(MoLangControlFlow::quiet).toList());
        }
        return expression;
    }

    private static boolean literal(final float value) {
        // FloatExpression caches both signs of zero as +0. Keep -0 and overflow in the runtime arithmetic.
        return Float.isFinite(value) && Float.floatToRawIntBits(value) != Float.floatToRawIntBits(-0F);
    }

    private static float fold(final BinaryExpression.Op op, final float left, final float right) {
        return switch (op) {
            case ADD -> left + right;
            case SUB -> left - right;
            case MUL -> left * right;
            case DIV -> right == 0F ? 0F : left / right;
            case LT -> left < right ? 1F : 0F;
            case LTE -> left <= right ? 1F : 0F;
            case GT -> left > right ? 1F : 0F;
            case GTE -> left >= right ? 1F : 0F;
            case EQ -> left == right ? 1F : 0F;
            case NEQ -> left != right ? 1F : 0F;
            case AND -> left != 0F && right != 0F ? 1F : 0F;
            case OR -> left != 0F || right != 0F ? 1F : 0F;
            case CONDITIONAL -> left != 0F ? right : 0F;
            case ASSIGN, ARROW, NULL_COALESCE -> throw new IllegalArgumentException("Not a constant operator: " + op);
        };
    }

    private static Expression load(final Expression expression) {
        return call(LOAD, List.of(expression));
    }

    private static Expression target(final Expression expression, final int depth) throws IOException {
        return expression instanceof AccessExpression access
            ? new AccessExpression(lower(access.object(), depth + 1), access.property()) : lower(expression, depth);
    }

    private static boolean variable(final Expression expression) {
        if (expression instanceof IdentifierExpression identifier) {
            return switch (identifier.name().toLowerCase(Locale.ROOT)) {
                case "variable", "v", "temp", "t", "context", "c" -> true;
                default -> false;
            };
        } else if (expression instanceof AccessExpression access) {
            return variable(access.object());
        } else if (expression instanceof ArrayAccessExpression array) {
            return variable(array.array());
        }
        return false;
    }

    private static CallExpression call(final String name, final List<Expression> arguments) {
        return new CallExpression(new IdentifierExpression(name), arguments);
    }

    /** Binds the lowered control-flow calls once for an evaluation group that owns this runtime and result slot. */
    Map<String, ObjectProperty> functions(final Result result) {
        final MoLangControlFlow runtime = this;
        final Map<String, ObjectProperty> functions = new HashMap<>();
        final BiConsumer<String, Function<Object>> bind = (name, function) -> functions.put(name, ObjectProperty.property(function, false));
        bind.accept(LOAD, (Function<Object>) (ignoredContext, arguments) -> {
            final Value value = arguments.next().eval();
            result.set(value);
            return value;
        });
        bind.accept(READ, (Function<Object>) (ignoredContext, arguments) -> {
            final Value object = arguments.next().eval();
            final String name = arguments.next().eval().getAsString();
            if (!(object instanceof ObjectValue binding)) {
                result.set(NumberValue.zero());
                throw FlowSignal.UNDEFINED;
            }
            final var property = binding.getProperty(name);
            if (property == null) {
                result.set(NumberValue.zero());
                throw FlowSignal.UNDEFINED;
            }
            final Value value = property.value();
            result.reference(binding, name, -1);
            return value;
        });
        bind.accept(STORE, (Function<Object>) (context, arguments) -> {
            final AccessExpression target = (AccessExpression) arguments.next().expression();
            final Value value = arguments.next().eval();
            if (context.eval(target.object()) instanceof ObjectValue binding) {
                binding.set(target.property(), value instanceof NumberValue && !Float.isFinite(value.getAsNumber()) ? NumberValue.zero() : value);
            }
            return result.value();
        });
        bind.accept(EXECUTE_SCOPE, (Function<Object>) (context, arguments) -> {
            @SuppressWarnings("unchecked")
            final Function<Object> body = (Function<Object>) arguments.next().eval();
            return body.evaluate(context);
        });
        bind.accept(COALESCE, (Function<Object>) (ignoredContext, arguments) -> {
            final Function.Argument left = arguments.next();
            final Function.Argument right = arguments.next();
            try {
                return left.eval();
            } catch (final FlowSignal signal) {
                if (signal.kind != FlowKind.UNDEFINED) {
                    throw signal;
                }
                result.set(NumberValue.zero());
                return right.eval();
            }
        });
        bind.accept(RETURN, (Function<Object>) (ignoredContext, arguments) -> {
            throw new FlowSignal(FlowKind.RETURN, arguments.next().eval());
        });
        bind.accept(BREAK, (Function<Object>) (ignoredContext, ignoredArguments) -> {
            throw FlowSignal.BREAK;
        });
        bind.accept(CONTINUE, (Function<Object>) (ignoredContext, ignoredArguments) -> {
            throw FlowSignal.CONTINUE;
        });
        bind.accept(LOOP, (Function<Object>) (context, arguments) -> {
            float remaining = arguments.next().eval().getAsNumber();
            final Value body = arguments.next().eval();
            while (remaining > 0F) {
                if (!runtime.iteration(context, body)) {
                    break;
                }
                // The native VM compares the float remainder with zero and subtracts one.
                remaining -= 1F;
            }
            return result.value();
        });
        bind.accept(FOR_EACH, (Function<Object>) (context, arguments) -> {
            final AccessExpression target = (AccessExpression) arguments.next().expression();
            final Value source = arguments.next().eval();
            final Value body = arguments.next().eval();
            if (source instanceof ArrayValue array) {
                for (final Value value : array.values()) {
                    if (context.eval(target.object()) instanceof MutableObjectBinding binding) {
                        binding.set(target.property(), value);
                    }
                    if (!runtime.iteration(context, body)) {
                        break;
                    }
                }
            }
            return NumberValue.zero();
        });
        return functions;
    }

    /** A missing value ends its entry. Explicit returns and the loop budget apply to the entire script. */
    void runScript(final Scope scope, final List<Lowered> parts, final Result result) {
        this.remaining = LOOP_LIMIT;
        final Frame frame = this.enter(scope, result);
        try {
            for (final Lowered part : parts) {
                try {
                    for (final Node node : part.compiled()) node.run(frame);
                } catch (final FlowSignal signal) {
                    if (signal.kind != FlowKind.UNDEFINED) return;
                    result.set(NumberValue.zero());
                }
            }
        } finally {
            this.depth--;
        }
    }

    /** Runs one expression list with a fresh loop budget. The scope must already expose {@link #functions}. */
    Value evaluate(final Scope scope, final List<Expression> expressions, final Result result) {
        this.remaining = LOOP_LIMIT;
        Value value = NumberValue.zero();
        try {
            if (expressions instanceof Lowered lowered) {
                final Node[] nodes = lowered.compiled();
                final Frame frame = this.enter(scope, result);
                try {
                    // Only the last statement's value is the result, so earlier statements skip boxing it.
                    final int last = nodes.length - 1;
                    for (int index = 0; index < last; index++) {
                        nodes[index].run(frame);
                    }
                    return last < 0 ? value : nodes[last].eval(frame);
                } finally {
                    this.depth--;
                }
            }
            final ExpressionInterpreter<Void> evaluator = new ExpressionInterpreter<>(null, scope);
            for (final Expression expression : expressions) {
                value = expression.visit(evaluator);
            }
            return value;
        } catch (final FlowSignal signal) {
            if (signal.kind == FlowKind.UNDEFINED || signal.kind == FlowKind.LIMIT) {
                result.set(NumberValue.zero());
            }
            return signal.value;
        }
    }

    /** Runs one expression list like {@link #evaluate} and converts its value, without boxing a numeric result. */
    float evaluateNumber(final Scope scope, final List<Expression> expressions, final Result result) {
        if (!(expressions instanceof Lowered lowered)) {
            return this.evaluate(scope, expressions, result).getAsNumber();
        }
        this.remaining = LOOP_LIMIT;
        try {
            final Node[] nodes = lowered.compiled();
            final Frame frame = this.enter(scope, result);
            try {
                final int last = nodes.length - 1;
                for (int index = 0; index < last; index++) {
                    nodes[index].run(frame);
                }
                return last < 0 ? 0F : nodes[last].number(frame);
            } finally {
                this.depth--;
            }
        } catch (final FlowSignal signal) {
            if (signal.kind == FlowKind.UNDEFINED || signal.kind == FlowKind.LIMIT) {
                result.set(NumberValue.zero());
            }
            return signal.value.getAsNumber();
        }
    }

    private Frame enter(final Scope scope, final Result result) {
        if (this.depth++ == 0) {
            final Frame frame = this.frame;
            if (frame != null && frame.scope == scope && frame.result == result) {
                frame.flag = null;
                return frame;
            }
            return this.frame = new Frame(scope, this, result);
        }
        return new Frame(scope, this, result);
    }

    private static Value requireProperty(final ObjectValue object, final String name) {
        final var property = object.getProperty(name);
        if (property == null) {
            throw FlowSignal.UNDEFINED;
        }
        return property.value();
    }

    @SuppressWarnings("unchecked")
    private boolean iteration(final ExecutionContext<Object> context, final Value body) {
        this.iterate();
        try {
            ((Function<Object>) body).evaluate(context);
            return true;
        } catch (final FlowSignal signal) {
            return continues(signal);
        }
    }

    private void iterate() {
        // Preserve the host budget across all nested loops and entity contexts.
        if (this.remaining-- <= 0) {
            throw FlowSignal.LIMIT;
        }
    }

    /** Whether a loop continues after a body ended by a signal. Signals other than break and continue propagate. */
    private static boolean continues(final FlowSignal signal) {
        return switch (signal.kind) {
            case BREAK -> false;
            case CONTINUE -> true;
            default -> throw signal;
        };
    }

    // Operations shared by the closures and the generated classes. They are small, so the JIT inlines them into
    // every compiled expression, and their member resolution is cached in the call site's MemberSlot.

    private static Value root(final Frame frame, final int kind, final int slot, final String name) {
        if (frame.layer == null) {
            return frame.scope.get(name);
        }
        return kind == MoLangEngine.Layer.BASE ? frame.layer.lookupBase(slot, name) : frame.layer.lookup(kind, name);
    }

    private static Value index(final Value source, final float position) {
        if (!(source instanceof ArrayValue list)) {
            return Value.nil();
        }
        final Value[] items = list.values();
        return items[Math.max(0, (int) position) % items.length];
    }

    private static boolean equal(final Value first, final Value second) {
        return first != null && second != null && (first.isString() || second.isString()
            ? first.isString() && second.isString() && first.getAsString().equals(second.getAsString())
            : first.getAsNumber() == second.getAsNumber());
    }

    // Entry points of the generated classes for the result slot, flow signals and loops.

    private static float loadNumber(final Frame frame, final float value) {
        frame.result.number(value);
        return value;
    }

    private static Value loadValue(final Frame frame, final Value value) {
        frame.result.set(value);
        return value;
    }

    private static Value resultValue(final Frame frame) {
        return frame.result.value();
    }

    private static void resultTouch(final Frame frame) {
        frame.result.touch();
    }

    @SuppressWarnings("unchecked")
    private static Value conditional(final Frame frame, final Value value) {
        return value instanceof Function<?> function ? Value.of(((Function<Object>) function).evaluate(frame)) : value;
    }

    private static boolean flagged(final Frame frame) {
        return frame.flag != null;
    }

    private static void iterate(final Frame frame) {
        frame.runtime.iterate();
    }

    private static void coalesced(final Frame frame, final FlowSignal signal) {
        if (signal.kind != FlowKind.UNDEFINED) {
            throw signal;
        }
        frame.result.set(NumberValue.zero());
    }

    private static FlowSignal returned(final Value value) {
        return new FlowSignal(FlowKind.RETURN, value);
    }

    private static Value[] elements(final Value source) {
        return source instanceof ArrayValue array ? array.values() : null;
    }

    private static void bindEach(final Value object, final String property, final Value value) {
        if (object instanceof MutableObjectBinding binding) {
            binding.set(property, value);
        }
    }

    /** A member site for generated classes, which cannot name the private type. */
    static Object memberSlot(final String name) {
        return new MemberSlot(name);
    }

    /** A call site for generated classes, which cannot name the private type. */
    static Object callSite(final String name) {
        return new CallSite(name);
    }

    private static FlowSignal undefined(final Frame frame) {
        frame.result.set(NumberValue.zero());
        return FlowSignal.UNDEFINED;
    }

    /** A member read through a variable root, which keeps the member live in the result slot. */
    private static Value read(final Frame frame, final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                final Value value = slotted.value(slot);
                if (value == null) {
                    throw undefined(frame);
                }
                frame.result.reference(slotted, member.name, slot);
                return value;
            }
        }
        if (!(object instanceof ObjectValue binding)) {
            throw undefined(frame);
        }
        final ObjectProperty found = binding instanceof MoLangEngine.KeyedMembers keyed
            ? keyed.property(member.key(keyed)) : binding.getProperty(member.name);
        if (found == null) {
            throw undefined(frame);
        }
        final Value value = found.value();
        frame.result.reference(binding, member.name, -1);
        return value;
    }

    private static float readNumber(final Frame frame, final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                if (!slotted.has(slot)) {
                    throw undefined(frame);
                }
                frame.result.reference(slotted, member.name, slot);
                return slotted.number(slot);
            }
        }
        return read(frame, object, member).getAsNumber();
    }

    /**
     * A variable read whose result-slot reference a later load overwrites before anything reads it. It checks that
     * the member exists like {@link #readNumber}, and skips the reference.
     */
    private static float peekNumber(final Frame frame, final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                if (!slotted.has(slot)) {
                    throw undefined(frame);
                }
                return slotted.number(slot);
            }
        }
        return read(frame, object, member).getAsNumber();
    }

    private static boolean peekTest(final Frame frame, final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                if (!slotted.has(slot)) {
                    throw undefined(frame);
                }
                return slotted.test(slot);
            }
        }
        return read(frame, object, member).getAsBoolean();
    }

    private static boolean readTest(final Frame frame, final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                if (!slotted.has(slot)) {
                    throw undefined(frame);
                }
                frame.result.reference(slotted, member.name, slot);
                return slotted.test(slot);
            }
        }
        return read(frame, object, member).getAsBoolean();
    }

    /** A member read outside the variable roots, which reads a missing member as nil. */
    private static Value access(final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                final Value value = slotted.value(slot);
                return value == null ? Value.nil() : value;
            }
        }
        if (object instanceof MoLangEngine.KeyedMembers keyed) {
            final ObjectProperty found = keyed.property(member.key(keyed));
            return found == null ? Value.nil() : found.value();
        }
        return object instanceof ObjectValue binding ? binding.get(member.name) : NumberValue.zero();
    }

    private static float accessNumber(final Value object, final MemberSlot member) {
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                return slotted.number(slot);
            }
        }
        return access(object, member).getAsNumber();
    }

    /** Stores a member, converting a non-finite number to zero as native stores do. */
    private static void store(final Value object, final MemberSlot member, final Value value) {
        final Value stored = value instanceof NumberValue && !Float.isFinite(value.getAsNumber()) ? NumberValue.zero() : value;
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                slotted.set(slot, stored);
                return;
            }
        }
        if (object instanceof MoLangEngine.KeyedMembers keyed) {
            keyed.set(member.key(keyed), stored);
        } else if (object instanceof ObjectValue members) {
            members.set(member.name, stored);
        }
    }

    private static void storeNumber(final Value object, final MemberSlot member, final float value) {
        final float stored = Float.isFinite(value) ? value : 0F;
        if (object instanceof MoLangEngine.SlottedMembers slotted) {
            final int slot = member.slot(slotted);
            if (slot >= 0) {
                slotted.set(slot, stored);
                return;
            }
        }
        store(object, member, NumberValue.of(stored));
    }

    @SuppressWarnings("unchecked")
    private static Value invoke(final Frame frame, final Value callee, final Node[] values, final Expression[] sources) {
        if (!(callee instanceof Function<?> target)) {
            return Value.nil();
        }
        final Arguments arguments = values.length == 0 ? NO_ARGUMENTS : new Arguments(frame, values, sources);
        final Value value = ((Function<Object>) target).evaluate(frame, arguments);
        return value == null ? Value.nil() : value;
    }

    private static Node[] compileAll(final List<Expression> expressions) {
        final Node[] nodes = new Node[expressions.size()];
        for (int index = 0; index < nodes.length; index++) {
            nodes[index] = compile(expressions.get(index));
        }
        return nodes;
    }

    private static Node interpreted(final Expression expression) {
        return frame -> frame.eval(expression);
    }

    @SuppressWarnings("unchecked")
    static Node compile(final Expression expression) {
        if (expression instanceof FloatExpression number) {
            return new Constant(number.value());
        }
        if (expression instanceof StringExpression string) {
            final Value value = StringValue.of(string.value());
            return ignored -> value;
        }
        if (expression instanceof IdentifierExpression identifier) {
            final String name = identifier.name();
            final int kind = MoLangEngine.Layer.kind(name);
            final int slot = kind == MoLangEngine.Layer.BASE ? MoLangEngine.Layer.rootSlot(name) : -1;
            return frame -> root(frame, kind, slot, name);
        }
        if (expression instanceof AccessExpression access) {
            final Node object = compile(access.object());
            final MemberSlot slot = new MemberSlot(access.property());
            return new Node() {
                @Override
                public Value eval(final Frame frame) {
                    return access(object.eval(frame), slot);
                }

                @Override
                public float number(final Frame frame) {
                    return accessNumber(object.eval(frame), slot);
                }
            };
        }
        if (expression instanceof ArrayAccessExpression array) {
            final Node values = compile(array.array());
            final Node index = compile(array.index());
            return frame -> {
                final Value source = values.eval(frame);
                return index(source, index.number(frame));
            };
        }
        if (expression instanceof UnaryExpression unary) {
            final Node value = compile(unary.expression());
            return switch (unary.op()) {
                case LOGICAL_NEGATION -> new NumberNode() {
                    @Override
                    public float number(final Frame frame) {
                        return value.test(frame) ? 0F : 1F;
                    }
                };
                case ARITHMETICAL_NEGATION -> new NumberNode() {
                    @Override
                    public float number(final Frame frame) {
                        return -value.number(frame);
                    }
                };
                default -> interpreted(expression);
            };
        }
        if (expression instanceof TernaryConditionalExpression ternary) {
            final Node condition = compile(ternary.condition());
            final Node whenTrue = compile(ternary.trueExpression());
            final Node whenFalse = compile(ternary.falseExpression());
            final boolean trueBlock = ternary.trueExpression() instanceof ExecutionScopeExpression;
            final boolean falseBlock = ternary.falseExpression() instanceof ExecutionScopeExpression;
            if (!trueBlock && !falseBlock && whenTrue.numeric() && whenFalse.numeric()) {
                return new NumberNode() {
                    @Override
                    public float number(final Frame frame) {
                        return condition.test(frame) ? whenTrue.number(frame) : whenFalse.number(frame);
                    }
                };
            }
            return frame -> {
                final boolean test = condition.test(frame);
                final Value value = (test ? whenTrue : whenFalse).eval(frame);
                return (test ? trueBlock : falseBlock) && value instanceof Function<?> block
                    ? Value.of(((Function<Object>) block).evaluate(frame)) : value;
            };
        }
        if (expression instanceof ExecutionScopeExpression scope) {
            final List<Expression> sources = scope.expressions();
            final Node[] statements = compileAll(sources);
            final Function<Object> block = (context, ignored) -> {
                for (int index = 0; index < statements.length; index++) {
                    if (context instanceof Frame frame) {
                        statements[index].run(frame);
                    } else {
                        context.eval(sources.get(index));
                    }
                    if (context.flag() != null) {
                        break;
                    }
                }
                return NumberValue.zero();
            };
            return ignored -> block;
        }
        if (expression instanceof BinaryExpression binary) {
            return binary(binary);
        }
        if (expression instanceof CallExpression call) {
            return call(call);
        }
        return interpreted(expression);
    }

    @SuppressWarnings("unchecked")
    private static Node binary(final BinaryExpression binary) {
        final Node left = compile(binary.left());
        final Node right = compile(binary.right());
        return switch (binary.op()) {
            case AND -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.test(frame) && right.test(frame) ? 1F : 0F;
                }
            };
            case OR -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.test(frame) || right.test(frame) ? 1F : 0F;
                }
            };
            case LT -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) < right.number(frame) ? 1F : 0F;
                }
            };
            case LTE -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) <= right.number(frame) ? 1F : 0F;
                }
            };
            case GT -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) > right.number(frame) ? 1F : 0F;
                }
            };
            case GTE -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) >= right.number(frame) ? 1F : 0F;
                }
            };
            case ADD -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) + right.number(frame);
                }
            };
            case SUB -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) - right.number(frame);
                }
            };
            case MUL -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    return left.number(frame) * right.number(frame);
                }
            };
            case DIV -> new NumberNode() {
                @Override
                public float number(final Frame frame) {
                    final float dividend = left.number(frame);
                    final float divisor = right.number(frame);
                    return divisor == 0F ? 0F : dividend / divisor;
                }
            };
            case CONDITIONAL -> frame -> left.test(frame) ? conditional(frame, right.eval(frame)) : NumberValue.zero();
            case ASSIGN -> {
                if (!(binary.left() instanceof AccessExpression access)) {
                    yield right;
                }
                final Node object = compile(access.object());
                final String property = access.property();
                yield frame -> {
                    final Value value = right.eval(frame);
                    if (object.eval(frame) instanceof MutableObjectBinding target) {
                        target.set(property, value);
                    }
                    return value;
                };
            }
            case EQ, NEQ -> {
                final boolean equal = binary.op() == BinaryExpression.Op.EQ;
                final boolean numbers = left.numeric() && right.numeric();
                yield new NumberNode() {
                    @Override
                    public float number(final Frame frame) {
                        final boolean same;
                        if (numbers) {
                            same = left.number(frame) == right.number(frame);
                        } else {
                            final Value first = left.eval(frame);
                            final Value second = right.eval(frame);
                            same = first instanceof StringValue firstString && second instanceof StringValue secondString
                                ? firstString.value().equals(secondString.value()) : first.getAsNumber() == second.getAsNumber();
                        }
                        return same == equal ? 1F : 0F;
                    }
                };
            }
            default -> interpreted(binary);
        };
    }

    @SuppressWarnings("unchecked")
    private static Node call(final CallExpression call) {
        final List<Expression> arguments = call.arguments();
        if (call.function() instanceof IdentifierExpression identifier) {
            final String name = identifier.name();
            if (name.equals("loop") || name.equals("for_each")) {
                return interpreted(call);
            }
            final Node control = control(name, arguments);
            if (control != null) {
                return control;
            }
        }
        final Node[] values = compileAll(arguments);
        final Expression[] sources = arguments.toArray(Expression[]::new);
        final Node generic;
        if (call.function() instanceof AccessExpression member) {
            final Node object = compile(member.object());
            final CallSite site = new CallSite(member.property());
            generic = frame -> invoke(frame, site.callee(object.eval(frame)), values, sources);
        } else {
            final Node function = compile(call.function());
            generic = frame -> invoke(frame, function.eval(frame), values, sources);
        }
        if (math(call.function()) && call.function() instanceof AccessExpression access && MoLangMath.numeric(access.property())) {
            return new MathCall(compile(access.object()), access.property(), values, generic);
        }
        return generic;
    }

    /** The lowered control-flow calls with their bound semantics from {@link #functions} and the evaluation's equality. */
    @SuppressWarnings("unchecked")
    private static Node control(final String name, final List<Expression> arguments) {
        final int count = arguments.size();
        switch (name) {
            case LOAD -> {
                if (count != 1) {
                    return null;
                }
                final Node value = compile(arguments.get(0));
                if (value.numeric()) {
                    return new NumberNode() {
                        @Override
                        public float number(final Frame frame) {
                            final float result = value.number(frame);
                            frame.result.number(result);
                            return result;
                        }
                    };
                }
                return frame -> {
                    final Value result = value.eval(frame);
                    frame.result.set(result);
                    return result;
                };
            }
            case READ -> {
                if (count != 2) {
                    return null;
                }
                final Node object = compile(arguments.get(0));
                final Node property = compile(arguments.get(1));
                if (arguments.get(1) instanceof StringExpression constant) {
                    final MemberSlot member = new MemberSlot(constant.value());
                    return new Node() {
                        @Override
                        public Value eval(final Frame frame) {
                            return read(frame, object.eval(frame), member);
                        }

                        @Override
                        public float number(final Frame frame) {
                            return readNumber(frame, object.eval(frame), member);
                        }

                        @Override
                        public boolean test(final Frame frame) {
                            return readTest(frame, object.eval(frame), member);
                        }
                    };
                }
                return frame -> {
                    final Value source = object.eval(frame);
                    final String key = property.eval(frame).getAsString();
                    if (!(source instanceof ObjectValue binding)) {
                        throw undefined(frame);
                    }
                    final var found = binding.getProperty(key);
                    if (found == null) {
                        throw undefined(frame);
                    }
                    final Value value = found.value();
                    frame.result.reference(binding, key, -1);
                    return value;
                };
            }
            case STORE -> {
                if (count != 2 || !(arguments.get(0) instanceof AccessExpression target)) {
                    return null;
                }
                final Node object = compile(target.object());
                final MemberSlot slot = new MemberSlot(target.property());
                final Node value = compile(arguments.get(1));
                final boolean number = value.numeric();
                return new Node() {
                    @Override
                    public Value eval(final Frame frame) {
                        this.run(frame);
                        return frame.result.value();
                    }

                    @Override
                    public void run(final Frame frame) {
                        if (number) {
                            final float evaluated = value.number(frame);
                            storeNumber(object.eval(frame), slot, evaluated);
                        } else {
                            final Value evaluated = value.eval(frame);
                            store(object.eval(frame), slot, evaluated);
                        }
                        frame.result.touch();
                    }
                };
            }
            case EXECUTE_SCOPE -> {
                if (count != 1) {
                    return null;
                }
                final Node body = compile(arguments.get(0));
                return frame -> ((Function<Object>) body.eval(frame)).evaluate(frame);
            }
            case COALESCE -> {
                if (count != 2) {
                    return null;
                }
                final Node left = compile(arguments.get(0));
                final Node right = compile(arguments.get(1));
                return frame -> {
                    try {
                        return left.eval(frame);
                    } catch (final FlowSignal signal) {
                        coalesced(frame, signal);
                        return right.eval(frame);
                    }
                };
            }
            case RETURN -> {
                if (count != 1) {
                    return null;
                }
                final Node value = compile(arguments.get(0));
                return frame -> {
                    throw new FlowSignal(FlowKind.RETURN, value.eval(frame));
                };
            }
            case BREAK -> {
                return count != 0 ? null : ignored -> {
                    throw FlowSignal.BREAK;
                };
            }
            case CONTINUE -> {
                return count != 0 ? null : ignored -> {
                    throw FlowSignal.CONTINUE;
                };
            }
            case LOOP -> {
                if (count != 2) {
                    return null;
                }
                final Node times = compile(arguments.get(0));
                final Node body = compile(arguments.get(1));
                return new Node() {
                    @Override
                    public Value eval(final Frame frame) {
                        this.run(frame);
                        return frame.result.value();
                    }

                    @Override
                    public void run(final Frame frame) {
                        float remaining = times.number(frame);
                        final Value block = body.eval(frame);
                        while (remaining > 0F) {
                            if (!frame.runtime.iteration(frame, block)) {
                                break;
                            }
                            remaining -= 1F;
                        }
                        frame.result.touch();
                    }
                };
            }
            case FOR_EACH -> {
                if (count != 3 || !(arguments.get(0) instanceof AccessExpression target)) {
                    return null;
                }
                final Node object = compile(target.object());
                final String property = target.property();
                final Node source = compile(arguments.get(1));
                final Node body = compile(arguments.get(2));
                return frame -> {
                    final Value[] values = elements(source.eval(frame));
                    final Value block = body.eval(frame);
                    if (values != null) {
                        for (final Value value : values) {
                            bindEach(object.eval(frame), property, value);
                            if (!frame.runtime.iteration(frame, block)) {
                                break;
                            }
                        }
                    }
                    return NumberValue.zero();
                };
            }
            case EQUAL -> {
                if (count != 2) {
                    return null;
                }
                final Node left = compile(arguments.get(0));
                final Node right = compile(arguments.get(1));
                final boolean numbers = left.numeric() && right.numeric();
                return new NumberNode() {
                    @Override
                    public float number(final Frame frame) {
                        if (numbers) {
                            return left.number(frame) == right.number(frame) ? 1F : 0F;
                        }
                        final Value first = left.eval(frame);
                        return equal(first, right.eval(frame)) ? 1F : 0F;
                    }
                };
            }
            default -> {
                return null;
            }
        }
    }

    interface Compiler {
        void submit(Lowered expressions);
    }

    private static MethodHandles.Lookup compilerLookup() {
        return MethodHandles.lookup();
    }

    private static Compiler compiler() {
        if (Runtime.version().feature() < 25 || Boolean.getBoolean("viabedrock.molang.interpretOnly")) {
            return null;
        }
        return ServiceLoader.load(Compiler.class, Compiler.class.getClassLoader()).findFirst().orElse(null);
    }

    /**
     * Lowered statements with a closure form built on their first evaluation. Lowering wraps nearly every operand in
     * a result-slot call, and the stock interpreter resolves each call by name and allocates its arguments. Actors
     * evaluate the same scripts on every frame, so the closures bind the control-flow calls once and evaluate the
     * other nodes exactly as {@link ExpressionInterpreter} does. Uncommon forms still run through the interpreter.
     */
    static final class Lowered extends AbstractList<Expression> implements RandomAccess {

        private static final Compiler COMPILER = compiler();
        private static final int THRESHOLD = Integer.getInteger("viabedrock.molang.compileThreshold", 64);

        private final List<Expression> expressions;
        private volatile Node[] compiled;
        // Counted without synchronization: a lost count only delays generation, and a repeat is harmless.
        private int evaluations;
        private boolean submitted;

        private Lowered(final List<Expression> expressions) {
            this.expressions = List.copyOf(expressions);
        }

        List<Expression> expressions() {
            return this.expressions;
        }

        /** Replaces the closures with a generated class once the list has run often enough. */
        void install(final Node generated) {
            this.compiled = new Node[]{generated};
        }

        @Override
        public Expression get(final int index) {
            return this.expressions.get(index);
        }

        @Override
        public int size() {
            return this.expressions.size();
        }

        private Node[] compiled() {
            Node[] nodes = this.compiled;
            if (nodes == null) {
                nodes = compileAll(this.expressions);
                this.compiled = nodes;
            }
            if (COMPILER != null && !this.submitted && ++this.evaluations >= THRESHOLD) {
                this.submitted = true;
                COMPILER.submit(this);
            }
            return nodes;
        }

    }

    /**
     * A compiled expression. Numeric nodes produce their float without boxing it, so arithmetic over them allocates
     * nothing. {@link #number} and {@link #test} always equal converting {@link #eval}, with the same side effects.
     */
    @FunctionalInterface
    interface Node {
        Value eval(Frame frame);

        default float number(final Frame frame) {
            return this.eval(frame).getAsNumber();
        }

        default boolean test(final Frame frame) {
            return this.eval(frame).getAsBoolean();
        }

        /** Evaluates for side effects only, as a statement whose value nobody reads. */
        default void run(final Frame frame) {
            this.eval(frame);
        }

        /** Whether {@link #eval} always answers a number, so a float can stand for its value. */
        default boolean numeric() {
            return false;
        }
    }

    private abstract static class NumberNode implements Node {
        @Override
        public Value eval(final Frame frame) {
            return NumberValue.of(this.number(frame));
        }

        @Override
        public abstract float number(Frame frame);

        @Override
        public boolean test(final Frame frame) {
            return this.number(frame) != 0F;
        }

        @Override
        public void run(final Frame frame) {
            this.number(frame);
        }

        @Override
        public boolean numeric() {
            return true;
        }
    }

    private static final class Constant extends NumberNode {

        private final float number;
        private final Value value;

        private Constant(final float number) {
            this.number = number;
            this.value = NumberValue.of(number);
        }

        @Override
        public Value eval(final Frame frame) {
            return this.value;
        }

        @Override
        public float number(final Frame frame) {
            return this.number;
        }

    }

    /**
     * A math call whose function can run over floats. The binding is resolved again only when the scope's math
     * changes, and a binding that is not the library's math runs the boxed call.
     */
    private static final class MathCall extends NumberNode {

        private final Node math;
        private final String name;
        private final Node[] arguments;
        private final Node generic;
        private MathBinding binding;

        private MathCall(final Node math, final String name, final Node[] arguments, final Node generic) {
            this.math = math;
            this.name = name;
            this.arguments = arguments;
            this.generic = generic;
        }

        @Override
        public float number(final Frame frame) {
            final Value math = this.math.eval(frame);
            MathBinding binding = this.binding;
            if (binding == null || binding.math != math) {
                binding = new MathBinding(math, math instanceof ObjectValue object ? MoLangMath.numeric(object, this.name) : null);
                this.binding = binding;
            }
            final MoLangMath.Numeric function = binding.function;
            if (function == null) {
                return this.generic.eval(frame).getAsNumber();
            }
            final int arity = function.arity();
            final float first = arity > 0 ? this.argument(frame, 0) : 0F;
            final float second = arity > 1 ? this.argument(frame, 1) : 0F;
            final float third = arity > 2 ? this.argument(frame, 2) : 0F;
            return function.body().apply(first, second, third);
        }

        private float argument(final Frame frame, final int index) {
            return index < this.arguments.length ? this.arguments[index].number(frame) : 0F;
        }

    }

    private record MathBinding(Value math, MoLangMath.Numeric function) {
    }

    /** The evaluation context of compiled closures. Host functions receive it like the interpreter. */
    private static final class Frame implements ExecutionContext<Object> {

        private final Scope scope;
        // Evaluation scopes resolve compiled identifiers without comparing every name with the local bindings.
        private final MoLangEngine.Layer layer;
        private final MoLangControlFlow runtime;
        private final Result result;
        private Object flag;
        private ExpressionInterpreter<Object> interpreter;

        private Frame(final Scope scope, final MoLangControlFlow runtime, final Result result) {
            this.scope = scope;
            this.layer = scope instanceof MoLangEngine.Layer evaluationLayer ? evaluationLayer : null;
            this.runtime = runtime;
            this.result = result;
        }

        @Override
        public Object entity() {
            return null;
        }

        @Override
        public Value eval(final Expression expression) {
            if (this.interpreter == null) {
                this.interpreter = new ExpressionInterpreter<>(null, this.scope);
            }
            final Value value = this.interpreter.eval(expression);
            if (this.interpreter.flag() != null) {
                this.flag = this.interpreter.flag();
                this.interpreter.flag(null);
            }
            return value;
        }

        @Override
        public Object flag() {
            return this.flag;
        }

        @Override
        public void flag(final Object flag) {
            this.flag = flag;
        }

    }

    private record Argument(Frame frame, Node node, Expression expression) implements Function.Argument {
        @Override
        public Value eval() {
            return this.node.eval(this.frame);
        }
    }

    private static final class Arguments implements Function.Arguments {

        private final Frame frame;
        private final Node[] nodes;
        private final Expression[] expressions;
        private int next;

        private Arguments(final Frame frame, final Node[] nodes, final Expression[] expressions) {
            this.frame = frame;
            this.nodes = nodes;
            this.expressions = expressions;
        }

        @Override
        public Function.Argument next() {
            if (this.next >= this.nodes.length) {
                return EMPTY_ARGUMENT;
            }
            final int index = this.next++;
            return new Argument(this.frame, this.nodes[index], this.expressions[index]);
        }

        @Override
        public int length() {
            return this.nodes.length;
        }

    }

    /** Keep the selected variable slot live while expression operands receive value snapshots. */
    static final class Result {

        // A number is boxed only when the slot is read as a value.
        private Value value = NumberValue.zero();
        private float number;
        // A property read keeps its reference, so a later store sees the property's current value.
        private ObjectValue referenceObject;
        private String referenceName;
        private int referenceSlot;

        private void set(final Value value) {
            this.value = value;
            this.referenceObject = null;
        }

        private void number(final float number) {
            this.value = null;
            this.number = number;
            this.referenceObject = null;
        }

        /** Keeps a member live. A slot of -1 reads it by name again. */
        private void reference(final ObjectValue object, final String name, final int slot) {
            // Scripts read the same member repeatedly, so an unchanged reference skips the stores and their GC barriers.
            if (this.referenceObject != object || this.referenceName != name) {
                this.referenceObject = object;
                this.referenceName = name;
            }
            this.referenceSlot = slot;
        }

        /** Checks that a referenced member still exists, as reading {@link #value} would, without boxing a number. */
        private void touch() {
            if (this.referenceObject != null) {
                if (this.referenceSlot >= 0 && this.referenceObject instanceof MoLangEngine.SlottedMembers slotted) {
                    if (!slotted.has(this.referenceSlot)) {
                        throw FlowSignal.UNDEFINED;
                    }
                } else {
                    requireProperty(this.referenceObject, this.referenceName);
                }
            }
        }

        private Value value() {
            if (this.referenceObject != null) {
                if (this.referenceSlot >= 0 && this.referenceObject instanceof MoLangEngine.SlottedMembers slotted) {
                    final Value value = slotted.value(this.referenceSlot);
                    if (value == null) {
                        throw FlowSignal.UNDEFINED;
                    }
                    return value;
                }
                return requireProperty(this.referenceObject, this.referenceName);
            }
            if (this.value == null) {
                this.value = NumberValue.of(this.number);
            }
            return this.value;
        }

        void reset() {
            this.set(NumberValue.zero());
        }

    }

    private enum FlowKind {
        RETURN, BREAK, CONTINUE, LIMIT, UNDEFINED
    }

    private static final class FlowSignal extends RuntimeException {

        private static final FlowSignal BREAK = new FlowSignal(FlowKind.BREAK, NumberValue.zero());
        private static final FlowSignal CONTINUE = new FlowSignal(FlowKind.CONTINUE, NumberValue.zero());
        private static final FlowSignal UNDEFINED = new FlowSignal(FlowKind.UNDEFINED, NumberValue.zero());
        private static final FlowSignal LIMIT = new FlowSignal(FlowKind.LIMIT, NumberValue.zero());
        private final FlowKind kind;
        private final Value value;

        private FlowSignal(final FlowKind kind, final Value value) {
            super(null, null, false, false);
            this.kind = kind;
            this.value = value;
        }

    }

    /**
     * A member name with its key and slot, derived once for each implementing class of
     * {@link MoLangEngine.KeyedMembers} and {@link MoLangEngine.SlottedMembers}.
     */
    private static final class MemberSlot {

        private final String name;
        private MemberKey cached;
        private MemberIndex indexed;

        private MemberSlot(final String name) {
            this.name = name;
        }

        private long key(final MoLangEngine.KeyedMembers members) {
            final MemberKey known = this.cached;
            if (known != null && known.type == members.getClass()) {
                return known.key;
            }
            final long key = members.memberKey(this.name);
            this.cached = new MemberKey(members.getClass(), key);
            return key;
        }

        private int slot(final MoLangEngine.SlottedMembers members) {
            final MemberIndex known = this.indexed;
            if (known != null && known.type == members.getClass()) {
                return known.slot;
            }
            final int slot = members.memberSlot(this.name);
            this.indexed = new MemberIndex(members.getClass(), slot);
            return slot;
        }

    }

    private record MemberKey(Class<?> type, long key) {
    }

    private record MemberIndex(Class<?> type, int slot) {
    }

    /**
     * The callee of a member call. A {@link MoLangEngine.StableMembers} object always answers the same member,
     * so the callee is kept while the same object is bound.
     */
    private static final class CallSite {

        private final MemberSlot member;
        private BoundCallee bound;

        private CallSite(final String name) {
            this.member = new MemberSlot(name);
        }

        private Value callee(final Value object) {
            if (!(object instanceof MoLangEngine.StableMembers)) {
                return access(object, this.member);
            }
            final BoundCallee known = this.bound;
            if (known != null && known.object == object) {
                return known.callee;
            }
            final Value callee = access(object, this.member);
            this.bound = new BoundCallee(object, callee);
            return callee;
        }

    }

    private record BoundCallee(Value object, Value callee) {
    }

}
