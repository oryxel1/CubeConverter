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
import net.pistonmaster.cubeconverter.molang.parser.ast.StringExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.TernaryConditionalExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.UnaryExpression;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.classfile.MethodModel;
import java.lang.classfile.TypeKind;
import java.lang.classfile.attribute.CodeAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.function.Supplier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Generates a hidden class for a lowered expression list that runs often. The class joins the nest of
 * {@link MoLangControlFlow} and calls the same small operations as its closures, so the JIT compiles a whole
 * expression into one unit: arithmetic stays in floats, slotted variables are read and written without boxing,
 * and no node dispatches to another. Forms without a generated equivalent call their closure, so the generated
 * class covers the whole language with the closures' semantics.
 *
 * <p>A construct that catches flow signals (loops, {@code for_each} and {@code ??}) gets its own method, because
 * a handler clears the operand stack of the method that catches. Each top-level statement also gets its own method,
 * which keeps every method below HotSpot's limit for compiling a method at all.</p>
 */
final class MoLangBytecode {

    // HotSpot does not compile methods over 8000 bytes of bytecode, which would leave them slower than closures.
    private static final int MAX_CODE_LENGTH = 7900;
    /**
     * The estimated weight of one generated method. Larger expressions spread over several methods. A unit emits at
     * most about four bytes, which keeps each method well below {@link #MAX_CODE_LENGTH}.
     */
    private static final int METHOD_WEIGHT = 1024;
    /** The weight a method keeps for the calls into its outlined parts. */
    private static final int CALL_WEIGHT = 4;
    private static final ExecutorService COMPILER = Executors.newSingleThreadExecutor(task -> {
        final Thread thread = new Thread(task, "CubeConverter MoLang compiler");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private static final AtomicBoolean REPORTED = new AtomicBoolean();
    /**
     * Constructors of generated classes by their bytes. Packs repeat the same expressions with different numbers
     * and strings, and each class costs its own JIT compilation and code cache space. Lists whose code matches share
     * a class, and each instance keeps its own constants.
     */
    private static final int MAX_SHAPES = 4096;
    private static final Map<Shape, MethodHandle> SHAPES = new LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<Shape, MethodHandle> eldest) {
            return this.size() > MAX_SHAPES;
        }
    };

    private static final ClassDesc FLOW = ClassDesc.of(MoLangControlFlow.class.getName());
    private static final ClassDesc NODE = FLOW.nested("Node");
    private static final ClassDesc FRAME = FLOW.nested("Frame");
    private static final ClassDesc MEMBER = FLOW.nested("MemberSlot");
    private static final ClassDesc CALL_SITE = FLOW.nested("CallSite");
    private static final ClassDesc SIGNAL = FLOW.nested("FlowSignal");
    private static final ClassDesc MATH = ClassDesc.of(MoLangMath.class.getName());
    private static final ClassDesc BODY = MATH.nested("Body");
    private static final ClassDesc VALUE = ClassDesc.of("net.pistonmaster.cubeconverter.molang.runtime.value.Value");
    private static final ClassDesc NUMBER_VALUE = ClassDesc.of(NumberValue.class.getName());
    private static final ClassDesc EXPRESSION = ClassDesc.of(Expression.class.getName());
    private static final ClassDesc GENERATED = ClassDesc.of(MoLangControlFlow.class.getPackageName() + ".MoLangCompiledExpression");
    private static final ClassFile CLASS_FILE = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
        ClassHierarchyResolver.defaultResolver().orElse(ClassHierarchyResolver.ofClassLoading(MoLangControlFlow.LOOKUP))));
    private static final int FRAME_LOCAL = 1;
    private static final String LITERALS = "f";
    private static final ClassDesc FLOATS = ConstantDescs.CD_float.arrayType();
    private static final MethodTypeDesc CONSTRUCTOR = MethodTypeDesc.of(ConstantDescs.CD_void, ConstantDescs.CD_Object.arrayType(), FLOATS);

    private final List<Expression> statements;
    // Top-level statements that keep their closure, because their generated methods were too large.
    private final Set<Integer> interpreted;
    private final List<Object> constants = new ArrayList<>();
    private final List<ClassDesc> constantTypes = new ArrayList<>();
    private final Map<Float, Integer> numbers = new HashMap<>();
    // Number literals live in an array field instead of the code, so lists that differ only in their numbers
    // produce the same class bytes and share one class.
    private final Map<Float, Integer> literals = new HashMap<>();
    private final List<Float> literalValues = new ArrayList<>();
    private final Map<List<Object>, Integer> shared = new HashMap<>();
    private final Queue<Outlined> outlined = new ArrayDeque<>();
    private final Map<String, Integer> owners = new HashMap<>();
    private final Map<Expression, Integer> weights = new IdentityHashMap<>();
    private final Map<Expression, Boolean> pure = new IdentityHashMap<>();
    /** The weight the current method can still take. */
    private int budget;
    /** Nonzero while emitting an expression that fits the current method whole. */
    private int fitting;
    /** Whether the current code runs inside a pure numeric load, where only that load's result-slot write survives. */
    private boolean quiet;
    /** The locals that cache roots, such as {@code variable}, inside the current quiet region. */
    private Map<String, Integer> roots = Map.of();
    private int statement;
    private int methods;

    private MoLangBytecode(final List<Expression> statements, final Set<Integer> interpreted) {
        this.statements = statements;
        this.interpreted = interpreted;
    }

    public static final class Provider implements MoLangControlFlow.Compiler {
        @Override
        public void submit(final MoLangControlFlow.Lowered lowered) {
            COMPILER.execute(() -> compile(lowered));
        }
    }

    /** Generates and installs the class for a list, or keeps its closures and answers false. */
    static boolean compile(final MoLangControlFlow.Lowered lowered) {
        try {
            final MoLangControlFlow.Node node = generate(lowered.expressions());
            if (node == null) {
                return false;
            }
            lowered.install(node);
            return true;
        } catch (final VirtualMachineError error) {
            throw error;
        } catch (final Throwable failure) {
            if (REPORTED.compareAndSet(false, true)) {
                System.getLogger(MoLangBytecode.class.getName()).log(System.Logger.Level.WARNING,
                    "Could not generate a Molang class; affected expressions keep their closures", failure);
            }
            return false;
        }
    }

    private static MoLangControlFlow.Node generate(final List<Expression> statements) throws Throwable {
        if (statements.isEmpty()) {
            return null;
        }
        final Set<Integer> interpreted = new HashSet<>();
        while (true) {
            final MoLangBytecode generator = new MoLangBytecode(statements, interpreted);
            final byte[] bytes = generator.build();
            final MethodHandle shared = shape(bytes);
            if (shared != null) {
                return generator.instantiate(shared);
            }
            final Set<Integer> oversized = generator.oversized(bytes);
            if (oversized.isEmpty()) {
                return generator.define(bytes);
            }
            interpreted.addAll(oversized);
            if (interpreted.size() >= statements.size()) {
                return null;
            }
        }
    }

    private byte[] build() {
        return CLASS_FILE.build(GENERATED, type -> {
            type.withFlags(ClassFile.ACC_FINAL | ClassFile.ACC_SUPER | ClassFile.ACC_SYNTHETIC);
            type.withSuperclass(ConstantDescs.CD_Object);
            type.withInterfaceSymbols(NODE);
            // A top-level return ends the list, so it returns from the entry instead of throwing a signal.
            int last = this.statements.size() - 1;
            for (int index = 0; index < last; index++) {
                if (returned(this.statements.get(index)) != null) {
                    last = index;
                    break;
                }
            }
            final String[] effects = new String[last];
            for (int index = 0; index < last; index++) {
                effects[index] = this.statementMethod(type, index, Context.EFFECT);
            }
            final String value = this.statementMethod(type, last, Context.VALUE);
            final String number = this.statementMethod(type, last, Context.NUMBER);
            this.entry(type, "eval", Context.VALUE, effects, value);
            this.entry(type, "number", Context.NUMBER, effects, number);
            while (!this.outlined.isEmpty()) {
                final Outlined method = this.outlined.poll();
                this.statement = method.statement;
                this.owners.put(method.name, method.statement);
                type.withMethodBody(method.name, method.context.descriptor(), ClassFile.ACC_PRIVATE, code -> {
                    this.startMethod(method.quiet);
                    if (method.quiet) {
                        this.cacheRoots(code, method.expression);
                    }
                    method.body.emit(code);
                    method.context.returnFrom(code);
                });
            }
            for (int index = 0; index < this.constants.size(); index++) {
                type.withField("k" + index, this.constantTypes.get(index), ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            }
            type.withField(LITERALS, FLOATS, ClassFile.ACC_PRIVATE | ClassFile.ACC_FINAL);
            type.withMethodBody(ConstantDescs.INIT_NAME, CONSTRUCTOR, ClassFile.ACC_PUBLIC, code -> {
                code.aload(0);
                code.invokespecial(ConstantDescs.CD_Object, ConstantDescs.INIT_NAME, ConstantDescs.MTD_void);
                code.aload(0);
                code.aload(2);
                code.putfield(GENERATED, LITERALS, FLOATS);
                for (int index = 0; index < this.constants.size(); index++) {
                    code.aload(0);
                    code.aload(1);
                    code.loadConstant(index);
                    code.aaload();
                    code.checkcast(this.constantTypes.get(index));
                    code.putfield(GENERATED, "k" + index, this.constantTypes.get(index));
                }
                code.return_();
            });
        });
    }

    private String statementMethod(final ClassBuilder type, final int index, final Context context) {
        final String name = "s" + index + context.name().charAt(0);
        this.statement = index;
        this.owners.put(name, index);
        final Expression expression = this.statements.get(index);
        final Expression returned = context != Context.EFFECT ? returned(expression) : null;
        type.withMethodBody(name, context.descriptor(), ClassFile.ACC_PRIVATE, code -> {
            this.startMethod(false);
            if (this.interpreted.contains(index)) {
                this.fallback(code, expression, context);
            } else {
                this.emitHere(code, returned != null ? returned : expression, context);
            }
            context.returnFrom(code);
        });
        return name;
    }

    /** The value of a top-level return statement, or null. The evaluation answers it like the returned signal. */
    private static Expression returned(final Expression statement) {
        return statement instanceof CallExpression call && call.function() instanceof IdentifierExpression identifier
            && identifier.name().equals(MoLangControlFlow.RETURN) && call.arguments().size() == 1 ? call.arguments().getFirst() : null;
    }

    private void entry(final ClassBuilder type, final String name, final Context context, final String[] effects, final String last) {
        type.withMethodBody(name, MethodTypeDesc.of(context.type, FRAME), ClassFile.ACC_PUBLIC, code -> {
            for (final String effect : effects) {
                this.invokeOwn(code, effect, Context.EFFECT);
            }
            this.invokeOwn(code, last, context);
            context.returnFrom(code);
        });
    }

    private void invokeOwn(final CodeBuilder code, final String method, final Context context) {
        code.aload(0);
        code.aload(FRAME_LOCAL);
        code.invokevirtual(GENERATED, method, context.descriptor());
    }

    /** The top-level statements whose methods, including their outlined parts, are too large to JIT. */
    private Set<Integer> oversized(final byte[] bytes) {
        final Set<Integer> oversized = new HashSet<>();
        final ClassModel model = ClassFile.of().parse(bytes);
        for (final MethodModel method : model.methods()) {
            final Integer owner = this.owners.get(method.methodName().stringValue());
            if (owner != null && method.code().orElse(null) instanceof CodeAttribute code && code.codeLength() > MAX_CODE_LENGTH) {
                oversized.add(owner);
            }
        }
        return oversized;
    }

    private MoLangControlFlow.Node define(final byte[] bytes) throws Throwable {
        final MethodHandles.Lookup lookup = MoLangControlFlow.LOOKUP.defineHiddenClass(bytes, true, MethodHandles.Lookup.ClassOption.NESTMATE);
        final MethodHandle constructor = lookup.findConstructor(lookup.lookupClass(),
            MethodType.methodType(void.class, Object[].class, float[].class));
        synchronized (SHAPES) {
            SHAPES.put(new Shape(bytes), constructor);
        }
        return this.instantiate(constructor);
    }

    private static MethodHandle shape(final byte[] bytes) {
        synchronized (SHAPES) {
            return SHAPES.get(new Shape(bytes));
        }
    }

    private MoLangControlFlow.Node instantiate(final MethodHandle constructor) throws Throwable {
        final float[] literals = new float[this.literalValues.size()];
        for (int index = 0; index < literals.length; index++) {
            literals[index] = this.literalValues.get(index);
        }
        return (MoLangControlFlow.Node) constructor.invoke(this.constants.toArray(), literals);
    }

    /** Loads a number literal from the instance's literal array. */
    private void literal(final CodeBuilder code, final float number) {
        Integer index = this.literals.get(number);
        if (index == null) {
            index = this.literalValues.size();
            this.literals.put(number, index);
            this.literalValues.add(number);
        }
        code.aload(0);
        code.getfield(GENERATED, LITERALS, FLOATS);
        code.loadConstant(index);
        code.faload();
    }

    private void constant(final CodeBuilder code, final Object value, final ClassDesc type) {
        final int index = this.constants.size();
        this.constants.add(value);
        this.constantTypes.add(type);
        code.aload(0);
        code.getfield(GENERATED, "k" + index, type);
    }

    /**
     * Loads a constant that every use with the same key shares. Large expressions repeat the same members and
     * functions, and the constructor that stores one field for each constant must stay within the method size limit.
     */
    private void shared(final CodeBuilder code, final List<Object> key, final Supplier<Object> value, final ClassDesc type) {
        final Integer known = this.shared.get(key);
        if (known != null) {
            code.aload(0);
            code.getfield(GENERATED, "k" + known, type);
            return;
        }
        this.shared.put(key, this.constants.size());
        this.constant(code, value.get(), type);
    }

    /**
     * A member slot shared by the accesses of one member on the same named object, such as every {@code v.a}. Its
     * cache holds one class at a time, so accesses on different objects keep their own slot.
     */
    private void memberSlot(final CodeBuilder code, final Expression object, final String name) {
        if (object instanceof IdentifierExpression owner) {
            this.shared(code, List.of(MEMBER, owner.name(), name), () -> member(name), MEMBER);
        } else {
            this.constant(code, member(name), MEMBER);
        }
    }

    private void numberValue(final CodeBuilder code, final float number) {
        final Integer known = this.numbers.get(number);
        if (known != null) {
            code.aload(0);
            code.getfield(GENERATED, "k" + known, VALUE);
            return;
        }
        this.numbers.put(number, this.constants.size());
        this.constant(code, NumberValue.of(number), VALUE);
    }

    private static void helper(final CodeBuilder code, final String name, final ClassDesc result, final ClassDesc... parameters) {
        code.invokestatic(FLOW, name, MethodTypeDesc.of(result, parameters));
    }

    /** Emits an expression and leaves the value the context asks for. */
    private void emit(final CodeBuilder code, final Expression expression, final Context context) {
        if (this.fitting > 0) {
            this.emitHere(code, expression, context);
            return;
        }
        final int weight = this.weight(expression);
        if (weight <= this.budget) {
            this.budget -= weight;
            this.fitting++;
            try {
                this.emitHere(code, expression, context);
            } finally {
                this.fitting--;
            }
        } else if (weight <= METHOD_WEIGHT || this.budget < 2 * CALL_WEIGHT) {
            // A part that fits a method of its own, or any part once this method is full.
            this.budget -= CALL_WEIGHT;
            this.outline(code, context, body -> this.emitHere(body, expression, context), expression);
        } else {
            // Too large for one method: this node stays here, and its operands are placed one by one.
            this.budget -= 2;
            this.emitHere(code, expression, context);
        }
    }

    private void startMethod(final boolean quiet) {
        this.budget = METHOD_WEIGHT;
        this.fitting = 0;
        this.quiet = quiet;
        this.roots = Map.of();
    }

    /** Emits an expression into the current method, even when it is large enough for its own. */
    private void emitHere(final CodeBuilder code, final Expression expression, final Context context) {
        final Context produced = this.produce(code, expression, context);
        convert(code, produced, context);
    }

    /**
     * Whether an expression only reads and computes. Inside a load of such an expression nothing observes the result
     * slot until the load writes it, and the roots it reads cannot change: it stores nothing, calls only library math
     * and has no flow control. An undefined read still resets the result slot before it leaves the expression.
     */
    private boolean pure(final Expression expression) {
        final Boolean known = this.pure.get(expression);
        if (known != null) {
            return known;
        }
        final boolean pure = switch (expression) {
            case FloatExpression _, StringExpression _, IdentifierExpression _ -> true;
            case AccessExpression access -> this.pure(access.object());
            case ArrayAccessExpression array -> this.pure(array.array()) && this.pure(array.index());
            case UnaryExpression unary -> (unary.op() == UnaryExpression.Op.LOGICAL_NEGATION
                || unary.op() == UnaryExpression.Op.ARITHMETICAL_NEGATION) && this.pure(unary.expression());
            case BinaryExpression binary -> switch (binary.op()) {
                case AND, OR, LT, LTE, GT, GTE, ADD, SUB, MUL, DIV, EQ, NEQ -> this.pure(binary.left()) && this.pure(binary.right());
                default -> false;
            };
            case TernaryConditionalExpression ternary -> this.pure(ternary.condition())
                && this.pure(ternary.trueExpression()) && this.pure(ternary.falseExpression());
            case CallExpression call when call.function() instanceof IdentifierExpression identifier -> switch (identifier.name()) {
                case MoLangControlFlow.LOAD -> call.arguments().size() == 1 && this.pure(call.arguments().getFirst());
                case MoLangControlFlow.READ -> call.arguments().size() == 2 && call.arguments().get(1) instanceof StringExpression
                    && this.pure(call.arguments().getFirst());
                case MoLangControlFlow.EQUAL -> call.arguments().size() == 2
                    && this.pure(call.arguments().get(0)) && this.pure(call.arguments().get(1));
                default -> false;
            };
            case CallExpression call -> call.function() instanceof AccessExpression access && mathFunction(access) != null
                && call.arguments().stream().allMatch(this::pure);
            default -> false;
        };
        this.pure.put(expression, pure);
        return pure;
    }

    /** Gives each root a quiet region reads a local, so the region resolves each root once. */
    private void cacheRoots(final CodeBuilder code, final Expression region) {
        final Map<String, Integer> roots = new HashMap<>();
        this.collectRoots(code, region, roots);
        this.roots = roots;
    }

    private void collectRoots(final CodeBuilder code, final Expression expression, final Map<String, Integer> roots) {
        switch (expression) {
            case IdentifierExpression identifier when !roots.containsKey(identifier.name()) -> {
                final int local = code.allocateLocal(TypeKind.REFERENCE);
                code.aconst_null();
                code.astore(local);
                roots.put(identifier.name(), local);
            }
            case AccessExpression access -> this.collectRoots(code, access.object(), roots);
            case ArrayAccessExpression array -> {
                this.collectRoots(code, array.array(), roots);
                this.collectRoots(code, array.index(), roots);
            }
            case UnaryExpression unary -> this.collectRoots(code, unary.expression(), roots);
            case BinaryExpression binary -> {
                this.collectRoots(code, binary.left(), roots);
                this.collectRoots(code, binary.right(), roots);
            }
            case TernaryConditionalExpression ternary -> {
                this.collectRoots(code, ternary.condition(), roots);
                this.collectRoots(code, ternary.trueExpression(), roots);
                this.collectRoots(code, ternary.falseExpression(), roots);
            }
            case CallExpression call -> {
                if (!(call.function() instanceof IdentifierExpression)) {
                    this.collectRoots(code, call.function(), roots);
                }
                for (final Expression argument : call.arguments()) {
                    this.collectRoots(code, argument, roots);
                }
            }
            default -> {
            }
        }
    }

    /**
     * An estimate of an expression's generated size, where member reads and calls weigh most because the JIT
     * inlines their helpers. Larger parts get their own methods: the JIT stops inlining into a method once its
     * inlined code grows past a budget, and it does not compile methods past 8000 bytes at all.
     */
    private int weight(final Expression expression) {
        final Integer known = this.weights.get(expression);
        if (known != null) {
            return known;
        }
        final int weight = switch (expression) {
            case FloatExpression _, StringExpression _ -> 1;
            case AccessExpression access -> 4 + this.weight(access.object());
            case ArrayAccessExpression array -> 4 + this.weight(array.array()) + this.weight(array.index());
            case UnaryExpression unary -> 1 + this.weight(unary.expression());
            case BinaryExpression binary -> 2 + this.weight(binary.left()) + this.weight(binary.right());
            case TernaryConditionalExpression ternary -> 2 + this.weight(ternary.condition())
                + this.weight(ternary.trueExpression()) + this.weight(ternary.falseExpression());
            case CallExpression call -> {
                int sum = 4 + this.weight(call.function());
                for (final Expression argument : call.arguments()) {
                    sum += this.weight(argument);
                }
                yield sum;
            }
            case ExecutionScopeExpression block -> {
                int sum = 1;
                for (final Expression statement : block.expressions()) {
                    sum += this.weight(statement);
                }
                yield sum;
            }
            default -> 4;
        };
        this.weights.put(expression, weight);
        return weight;
    }

    private static void convert(final CodeBuilder code, final Context produced, final Context wanted) {
        if (produced == wanted) {
            return;
        }
        if (wanted == Context.EFFECT) {
            if (produced != Context.EFFECT) {
                code.pop();
            }
            return;
        }
        switch (produced) {
            case VALUE -> {
                if (wanted == Context.NUMBER) {
                    code.invokeinterface(VALUE, "getAsNumber", MethodTypeDesc.of(ConstantDescs.CD_float));
                } else {
                    code.invokeinterface(VALUE, "getAsBoolean", MethodTypeDesc.of(ConstantDescs.CD_boolean));
                }
            }
            case NUMBER -> {
                if (wanted == Context.VALUE) {
                    code.invokestatic(NUMBER_VALUE, "of", MethodTypeDesc.of(NUMBER_VALUE, ConstantDescs.CD_float));
                } else {
                    code.fconst_0();
                    code.fcmpl();
                    bool(code, Branch.IF_EQ);
                }
            }
            case TEST -> {
                code.i2f();
                if (wanted == Context.VALUE) {
                    code.invokestatic(NUMBER_VALUE, "of", MethodTypeDesc.of(NUMBER_VALUE, ConstantDescs.CD_float));
                }
            }
            default -> throw new IllegalStateException("A statement has no value to convert");
        }
    }

    /** Pushes 1 unless the branch applies to the value on the stack, then 0. */
    private static void bool(final CodeBuilder code, final Branch whenFalse) {
        final Label no = code.newLabel();
        final Label end = code.newLabel();
        whenFalse.jump(code, no);
        code.iconst_1();
        code.goto_(end);
        code.labelBinding(no);
        code.iconst_0();
        code.labelBinding(end);
    }

    /** Emits an expression and answers the form of the value it left, which may differ from the context. */
    private Context produce(final CodeBuilder code, final Expression expression, final Context context) {
        switch (expression) {
            case FloatExpression number -> {
                if (context == Context.VALUE) {
                    this.numberValue(code, number.value());
                    return Context.VALUE;
                }
                this.literal(code, number.value());
                return Context.NUMBER;
            }
            case StringExpression string -> {
                this.shared(code, List.of(VALUE, string.value()), () -> StringValue.of(string.value()), VALUE);
                return Context.VALUE;
            }
            case IdentifierExpression identifier -> {
                final String name = identifier.name();
                final Integer cached = this.roots.get(name);
                final Label resolved = code.newLabel();
                if (cached != null) {
                    code.aload(cached);
                    code.dup();
                    code.ifnonnull(resolved);
                    code.pop();
                }
                final int kind = MoLangEngine.Layer.kind(name);
                code.aload(FRAME_LOCAL);
                code.loadConstant(kind);
                code.loadConstant(kind == MoLangEngine.Layer.BASE ? MoLangEngine.Layer.rootSlot(name) : -1);
                code.loadConstant(name);
                helper(code, "root", VALUE, FRAME, ConstantDescs.CD_int, ConstantDescs.CD_int, ConstantDescs.CD_String);
                if (cached != null) {
                    code.dup();
                    code.astore(cached);
                    code.labelBinding(resolved);
                }
                return Context.VALUE;
            }
            case AccessExpression access -> {
                this.emit(code, access.object(), Context.VALUE);
                this.memberSlot(code, access.object(), access.property());
                if (context == Context.NUMBER) {
                    helper(code, "accessNumber", ConstantDescs.CD_float, VALUE, MEMBER);
                    return Context.NUMBER;
                }
                helper(code, "access", VALUE, VALUE, MEMBER);
                return Context.VALUE;
            }
            case ArrayAccessExpression array -> {
                this.emit(code, array.array(), Context.VALUE);
                this.emit(code, array.index(), Context.NUMBER);
                helper(code, "index", VALUE, VALUE, ConstantDescs.CD_float);
                return Context.VALUE;
            }
            case UnaryExpression unary when unary.op() == UnaryExpression.Op.LOGICAL_NEGATION -> {
                this.emit(code, unary.expression(), Context.TEST);
                code.iconst_1();
                code.ixor();
                return Context.TEST;
            }
            case UnaryExpression unary when unary.op() == UnaryExpression.Op.ARITHMETICAL_NEGATION -> {
                this.emit(code, unary.expression(), Context.NUMBER);
                code.fneg();
                return Context.NUMBER;
            }
            case TernaryConditionalExpression ternary when !(ternary.trueExpression() instanceof ExecutionScopeExpression)
                && !(ternary.falseExpression() instanceof ExecutionScopeExpression) -> {
                final Context branch = context == Context.VALUE && numeric(ternary.trueExpression()) && numeric(ternary.falseExpression())
                    ? Context.NUMBER : context;
                final Label otherwise = code.newLabel();
                final Label end = code.newLabel();
                this.emit(code, ternary.condition(), Context.TEST);
                code.ifeq(otherwise);
                this.emit(code, ternary.trueExpression(), branch);
                code.goto_(end);
                code.labelBinding(otherwise);
                this.emit(code, ternary.falseExpression(), branch);
                code.labelBinding(end);
                return branch;
            }
            case BinaryExpression binary -> {
                final Context produced = this.binary(code, binary);
                return produced != null ? produced : this.fallback(code, expression, context);
            }
            case CallExpression call -> {
                final Context produced = this.call(code, call, context);
                return produced != null ? produced : this.fallback(code, expression, context);
            }
            default -> {
                return this.fallback(code, expression, context);
            }
        }
    }

    private Context binary(final CodeBuilder code, final BinaryExpression binary) {
        switch (binary.op()) {
            case AND, OR -> {
                final boolean and = binary.op() == BinaryExpression.Op.AND;
                final Label decided = code.newLabel();
                final Label end = code.newLabel();
                this.emit(code, binary.left(), Context.TEST);
                if (and) {
                    code.ifeq(decided);
                } else {
                    code.ifne(decided);
                }
                this.emit(code, binary.right(), Context.TEST);
                if (and) {
                    code.ifeq(decided);
                } else {
                    code.ifne(decided);
                }
                code.loadConstant(and ? 1 : 0);
                code.goto_(end);
                code.labelBinding(decided);
                code.loadConstant(and ? 0 : 1);
                code.labelBinding(end);
                return Context.TEST;
            }
            case LT, LTE, GT, GTE -> {
                this.emit(code, binary.left(), Context.NUMBER);
                this.emit(code, binary.right(), Context.NUMBER);
                // The same comparisons and NaN handling as javac's float relational operators.
                switch (binary.op()) {
                    case LT -> {
                        code.fcmpg();
                        bool(code, Branch.IF_GE);
                    }
                    case LTE -> {
                        code.fcmpg();
                        bool(code, Branch.IF_GT);
                    }
                    case GT -> {
                        code.fcmpl();
                        bool(code, Branch.IF_LE);
                    }
                    default -> {
                        code.fcmpl();
                        bool(code, Branch.IF_LT);
                    }
                }
                return Context.TEST;
            }
            case ADD, SUB, MUL -> {
                this.emit(code, binary.left(), Context.NUMBER);
                this.emit(code, binary.right(), Context.NUMBER);
                switch (binary.op()) {
                    case ADD -> code.fadd();
                    case SUB -> code.fsub();
                    default -> code.fmul();
                }
                return Context.NUMBER;
            }
            case DIV -> {
                final int dividend = code.allocateLocal(TypeKind.FLOAT);
                final int divisor = code.allocateLocal(TypeKind.FLOAT);
                this.emit(code, binary.left(), Context.NUMBER);
                code.fstore(dividend);
                this.emit(code, binary.right(), Context.NUMBER);
                code.fstore(divisor);
                final Label divide = code.newLabel();
                final Label end = code.newLabel();
                code.fload(divisor);
                code.fconst_0();
                code.fcmpl();
                code.ifne(divide);
                code.fconst_0();
                code.goto_(end);
                code.labelBinding(divide);
                code.fload(dividend);
                code.fload(divisor);
                code.fdiv();
                code.labelBinding(end);
                return Context.NUMBER;
            }
            case CONDITIONAL -> {
                final Label skip = code.newLabel();
                final Label end = code.newLabel();
                this.emit(code, binary.left(), Context.TEST);
                code.ifeq(skip);
                code.aload(FRAME_LOCAL);
                this.emit(code, binary.right(), Context.VALUE);
                helper(code, "conditional", VALUE, FRAME, VALUE);
                code.goto_(end);
                code.labelBinding(skip);
                code.invokestatic(NUMBER_VALUE, "zero", MethodTypeDesc.of(NUMBER_VALUE));
                code.labelBinding(end);
                return Context.VALUE;
            }
            default -> {
                return null;
            }
        }
    }

    /** Emits a call, or answers null for a call that keeps its closure. */
    private Context call(final CodeBuilder code, final CallExpression call, final Context context) {
        final List<Expression> arguments = call.arguments();
        if (call.function() instanceof IdentifierExpression identifier) {
            return this.control(code, identifier.name(), arguments, context);
        }
        if (call.function() instanceof AccessExpression access) {
            final MoLangMath.Numeric function = mathFunction(access);
            if (function != null) {
                return this.math(code, call, access, function);
            }
            code.aload(FRAME_LOCAL);
            if (access.object() instanceof IdentifierExpression owner) {
                this.shared(code, List.of(CALL_SITE, owner.name(), access.property()), () -> MoLangControlFlow.callSite(access.property()), CALL_SITE);
            } else {
                this.constant(code, MoLangControlFlow.callSite(access.property()), CALL_SITE);
            }
            this.emit(code, access.object(), Context.VALUE);
            code.invokevirtual(CALL_SITE, "callee", MethodTypeDesc.of(VALUE, VALUE));
        } else {
            code.aload(FRAME_LOCAL);
            this.emit(code, call.function(), Context.VALUE);
        }
        this.arguments(code, arguments);
        helper(code, "invoke", VALUE, FRAME, VALUE, NODE.arrayType(), EXPRESSION.arrayType());
        return Context.VALUE;
    }

    private void arguments(final CodeBuilder code, final List<Expression> arguments) {
        final MoLangControlFlow.Node[] nodes = new MoLangControlFlow.Node[arguments.size()];
        for (int index = 0; index < nodes.length; index++) {
            nodes[index] = MoLangControlFlow.compile(arguments.get(index));
        }
        this.constant(code, nodes, NODE.arrayType());
        this.constant(code, arguments.toArray(Expression[]::new), EXPRESSION.arrayType());
    }

    /**
     * A library math call over floats. It evaluates only the arguments the function reads, like the closure, and
     * runs the closure when the scope's math object is not the library's.
     */
    private Context math(final CodeBuilder code, final CallExpression call, final AccessExpression access, final MoLangMath.Numeric function) {
        final Label generic = code.newLabel();
        final Label end = code.newLabel();
        this.emit(code, access.object(), Context.VALUE);
        code.invokestatic(MATH, "extended", MethodTypeDesc.of(ConstantDescs.CD_boolean, VALUE));
        code.ifeq(generic);
        this.shared(code, List.of(BODY, access.property().toLowerCase(Locale.ROOT)), function::body, BODY);
        for (int index = 0; index < 3; index++) {
            if (index < function.arity() && index < call.arguments().size()) {
                this.emit(code, call.arguments().get(index), Context.NUMBER);
            } else {
                code.fconst_0();
            }
        }
        code.invokeinterface(BODY, "apply", MethodTypeDesc.of(ConstantDescs.CD_float, ConstantDescs.CD_float, ConstantDescs.CD_float, ConstantDescs.CD_float));
        code.goto_(end);
        code.labelBinding(generic);
        this.fallback(code, call, Context.NUMBER);
        code.labelBinding(end);
        return Context.NUMBER;
    }

    /** The lowered control-flow calls, with the shapes {@link MoLangControlFlow} binds to its own closures. */
    private Context control(final CodeBuilder code, final String name, final List<Expression> arguments, final Context context) {
        final int count = arguments.size();
        switch (name) {
            case MoLangControlFlow.LOAD -> {
                if (count != 1) {
                    return null;
                }
                final Expression value = arguments.getFirst();
                final boolean number = numeric(value);
                if (this.quiet) {
                    // The enclosing load writes the result slot after this one, so this write is never read.
                    final Context wanted = number ? Context.NUMBER : context;
                    this.emit(code, value, wanted);
                    return wanted;
                }
                code.aload(FRAME_LOCAL);
                final boolean region = this.pure(value);
                final Map<String, Integer> roots = this.roots;
                if (region) {
                    this.quiet = true;
                    this.cacheRoots(code, value);
                }
                this.emit(code, value, number ? Context.NUMBER : Context.VALUE);
                if (region) {
                    this.quiet = false;
                    this.roots = roots;
                }
                if (number) {
                    helper(code, "loadNumber", ConstantDescs.CD_float, FRAME, ConstantDescs.CD_float);
                    return Context.NUMBER;
                }
                helper(code, "loadValue", VALUE, FRAME, VALUE);
                return Context.VALUE;
            }
            case MoLangControlFlow.READ -> {
                if (count != 2 || !(arguments.get(1) instanceof StringExpression property)) {
                    return null;
                }
                code.aload(FRAME_LOCAL);
                this.emit(code, arguments.get(0), Context.VALUE);
                this.memberSlot(code, arguments.get(0), property.value());
                // Inside a quiet region the enclosing load replaces the reference a read keeps in the result slot.
                return switch (context) {
                    case NUMBER -> {
                        helper(code, this.quiet ? "peekNumber" : "readNumber", ConstantDescs.CD_float, FRAME, VALUE, MEMBER);
                        yield Context.NUMBER;
                    }
                    case TEST -> {
                        helper(code, this.quiet ? "peekTest" : "readTest", ConstantDescs.CD_boolean, FRAME, VALUE, MEMBER);
                        yield Context.TEST;
                    }
                    default -> {
                        helper(code, "read", VALUE, FRAME, VALUE, MEMBER);
                        yield Context.VALUE;
                    }
                };
            }
            case MoLangControlFlow.STORE -> {
                if (count != 2 || !(arguments.get(0) instanceof AccessExpression target)) {
                    return null;
                }
                final Expression value = arguments.get(1);
                if (numeric(value)) {
                    final int stored = code.allocateLocal(TypeKind.FLOAT);
                    this.emit(code, value, Context.NUMBER);
                    code.fstore(stored);
                    this.emit(code, target.object(), Context.VALUE);
                    this.memberSlot(code, target.object(), target.property());
                    code.fload(stored);
                    helper(code, "storeNumber", ConstantDescs.CD_void, VALUE, MEMBER, ConstantDescs.CD_float);
                } else {
                    final int stored = code.allocateLocal(TypeKind.REFERENCE);
                    this.emit(code, value, Context.VALUE);
                    code.astore(stored);
                    this.emit(code, target.object(), Context.VALUE);
                    this.memberSlot(code, target.object(), target.property());
                    code.aload(stored);
                    helper(code, "store", ConstantDescs.CD_void, VALUE, MEMBER, VALUE);
                }
                code.aload(FRAME_LOCAL);
                if (context == Context.EFFECT) {
                    helper(code, "resultTouch", ConstantDescs.CD_void, FRAME);
                    return Context.EFFECT;
                }
                helper(code, "resultValue", VALUE, FRAME);
                return Context.VALUE;
            }
            case MoLangControlFlow.EXECUTE_SCOPE -> {
                if (count != 1 || !(arguments.getFirst() instanceof ExecutionScopeExpression block)) {
                    return null;
                }
                final Label end = code.newLabel();
                this.block(code, block, end);
                code.labelBinding(end);
                return zero(code, context);
            }
            case MoLangControlFlow.RETURN -> {
                if (count != 1) {
                    return null;
                }
                this.emit(code, arguments.getFirst(), Context.VALUE);
                helper(code, "returned", SIGNAL, VALUE);
                code.athrow();
                return unreachable(code, context);
            }
            case MoLangControlFlow.BREAK, MoLangControlFlow.CONTINUE -> {
                if (count != 0) {
                    return null;
                }
                code.getstatic(SIGNAL, name.equals(MoLangControlFlow.BREAK) ? "BREAK" : "CONTINUE", SIGNAL);
                code.athrow();
                return unreachable(code, context);
            }
            case MoLangControlFlow.EQUAL -> {
                if (count != 2) {
                    return null;
                }
                if (numeric(arguments.get(0)) && numeric(arguments.get(1))) {
                    this.emit(code, arguments.get(0), Context.NUMBER);
                    this.emit(code, arguments.get(1), Context.NUMBER);
                    code.fcmpl();
                    bool(code, Branch.IF_NE);
                } else {
                    this.emit(code, arguments.get(0), Context.VALUE);
                    this.emit(code, arguments.get(1), Context.VALUE);
                    helper(code, "equal", ConstantDescs.CD_boolean, VALUE, VALUE);
                }
                return Context.TEST;
            }
            case MoLangControlFlow.COALESCE -> {
                if (count != 2) {
                    return null;
                }
                return this.outline(code, context, body -> {
                    final Label start = body.newLabel();
                    final Label end = body.newLabel();
                    final Label handler = body.newLabel();
                    body.labelBinding(start);
                    this.emit(body, arguments.get(0), context);
                    body.labelBinding(end);
                    context.returnFrom(body);
                    body.labelBinding(handler);
                    final int signal = body.allocateLocal(TypeKind.REFERENCE);
                    body.astore(signal);
                    body.aload(FRAME_LOCAL);
                    body.aload(signal);
                    helper(body, "coalesced", ConstantDescs.CD_void, FRAME, SIGNAL);
                    this.emit(body, arguments.get(1), context);
                    body.exceptionCatch(start, end, handler, SIGNAL);
                });
            }
            case MoLangControlFlow.LOOP -> {
                if (count != 2 || !(arguments.get(1) instanceof ExecutionScopeExpression block)) {
                    return null;
                }
                return this.outline(code, context, body -> {
                    final int remaining = body.allocateLocal(TypeKind.FLOAT);
                    this.emit(body, arguments.get(0), Context.NUMBER);
                    body.fstore(remaining);
                    final Label top = body.newLabel();
                    final Label next = body.newLabel();
                    final Label exit = body.newLabel();
                    body.labelBinding(top);
                    body.fload(remaining);
                    body.fconst_0();
                    body.fcmpl();
                    body.ifle(exit);
                    this.iteration(body, block, next, exit);
                    body.labelBinding(next);
                    body.fload(remaining);
                    body.fconst_1();
                    body.fsub();
                    body.fstore(remaining);
                    body.goto_(top);
                    body.labelBinding(exit);
                    body.aload(FRAME_LOCAL);
                    if (context == Context.EFFECT) {
                        helper(body, "resultTouch", ConstantDescs.CD_void, FRAME);
                    } else {
                        helper(body, "resultValue", VALUE, FRAME);
                        convert(body, Context.VALUE, context);
                    }
                });
            }
            case MoLangControlFlow.FOR_EACH -> {
                if (count != 3 || !(arguments.get(0) instanceof AccessExpression target)
                    || !(arguments.get(2) instanceof ExecutionScopeExpression block)) {
                    return null;
                }
                return this.outline(code, context, body -> {
                    final int values = body.allocateLocal(TypeKind.REFERENCE);
                    final int index = body.allocateLocal(TypeKind.INT);
                    this.emit(body, arguments.get(1), Context.VALUE);
                    helper(body, "elements", VALUE.arrayType(), VALUE);
                    body.astore(values);
                    final Label top = body.newLabel();
                    final Label next = body.newLabel();
                    final Label exit = body.newLabel();
                    body.aload(values);
                    body.ifnull(exit);
                    body.iconst_0();
                    body.istore(index);
                    body.labelBinding(top);
                    body.iload(index);
                    body.aload(values);
                    body.arraylength();
                    body.if_icmpge(exit);
                    this.emit(body, target.object(), Context.VALUE);
                    body.loadConstant(target.property());
                    body.aload(values);
                    body.iload(index);
                    body.aaload();
                    helper(body, "bindEach", ConstantDescs.CD_void, VALUE, ConstantDescs.CD_String, VALUE);
                    this.iteration(body, block, next, exit);
                    body.labelBinding(next);
                    body.iinc(index, 1);
                    body.goto_(top);
                    body.labelBinding(exit);
                    zero(body, context);
                });
            }
            default -> {
                return null;
            }
        }
    }

    /** One loop iteration: the shared budget, then the body, where break leaves and continue goes on. */
    private void iteration(final CodeBuilder code, final ExecutionScopeExpression block, final Label next, final Label exit) {
        code.aload(FRAME_LOCAL);
        helper(code, "iterate", ConstantDescs.CD_void, FRAME);
        final Label start = code.newLabel();
        final Label end = code.newLabel();
        final Label handler = code.newLabel();
        code.labelBinding(start);
        this.block(code, block, next);
        code.labelBinding(end);
        code.goto_(next);
        code.labelBinding(handler);
        helper(code, "continues", ConstantDescs.CD_boolean, SIGNAL);
        code.ifeq(exit);
        code.goto_(next);
        code.exceptionCatch(start, end, handler, SIGNAL);
    }

    /** A block's statements. A flag set by an interpreted statement ends the block, as in the closure. */
    private void block(final CodeBuilder code, final ExecutionScopeExpression block, final Label end) {
        for (final Expression statement : block.expressions()) {
            this.emit(code, statement, Context.EFFECT);
            code.aload(FRAME_LOCAL);
            helper(code, "flagged", ConstantDescs.CD_boolean, FRAME);
            code.ifne(end);
        }
    }

    /** Moves a construct with a handler into its own method and calls it. */
    private Context outline(final CodeBuilder code, final Context context, final Body body) {
        return this.outline(code, context, body, null);
    }

    /** Moves an expression into its own method. A part of a quiet region stays quiet there. */
    private Context outline(final CodeBuilder code, final Context context, final Body body, final Expression expression) {
        final String name = "o" + this.methods++;
        final boolean quiet = expression != null && this.quiet;
        this.outlined.add(new Outlined(name, this.statement, context, body, quiet, expression));
        this.invokeOwn(code, name, context);
        return context;
    }

    private Context fallback(final CodeBuilder code, final Expression expression, final Context context) {
        this.constant(code, MoLangControlFlow.compile(expression), NODE);
        code.aload(FRAME_LOCAL);
        return switch (context) {
            case NUMBER -> {
                code.invokeinterface(NODE, "number", MethodTypeDesc.of(ConstantDescs.CD_float, FRAME));
                yield Context.NUMBER;
            }
            case TEST -> {
                code.invokeinterface(NODE, "test", MethodTypeDesc.of(ConstantDescs.CD_boolean, FRAME));
                yield Context.TEST;
            }
            case EFFECT -> {
                code.invokeinterface(NODE, "run", MethodTypeDesc.of(ConstantDescs.CD_void, FRAME));
                yield Context.EFFECT;
            }
            default -> {
                code.invokeinterface(NODE, "eval", MethodTypeDesc.of(VALUE, FRAME));
                yield Context.VALUE;
            }
        };
    }

    private static Context zero(final CodeBuilder code, final Context context) {
        switch (context) {
            case VALUE -> code.invokestatic(NUMBER_VALUE, "zero", MethodTypeDesc.of(NUMBER_VALUE));
            case NUMBER -> code.fconst_0();
            case TEST -> code.iconst_0();
            default -> {
            }
        }
        return context;
    }

    /** Leaves a placeholder after a throw. The class file builder replaces such unreachable code. */
    private static Context unreachable(final CodeBuilder code, final Context context) {
        switch (context) {
            case VALUE -> code.aconst_null();
            case NUMBER -> code.fconst_0();
            case TEST -> code.iconst_0();
            default -> {
            }
        }
        return context;
    }

    private static Object member(final String name) {
        return MoLangControlFlow.memberSlot(name);
    }

    private static MoLangMath.Numeric mathFunction(final AccessExpression access) {
        return access.object() instanceof IdentifierExpression identifier && identifier.name().equalsIgnoreCase("math")
            ? MoLangMath.function(access.property()) : null;
    }

    /** Whether the closure of an expression always answers a number, mirroring {@code Node.numeric()}. */
    private static boolean numeric(final Expression expression) {
        return switch (expression) {
            case FloatExpression _ -> true;
            case UnaryExpression unary -> unary.op() == UnaryExpression.Op.LOGICAL_NEGATION
                || unary.op() == UnaryExpression.Op.ARITHMETICAL_NEGATION;
            case BinaryExpression binary -> switch (binary.op()) {
                case AND, OR, LT, LTE, GT, GTE, ADD, SUB, MUL, DIV, EQ, NEQ -> true;
                default -> false;
            };
            case TernaryConditionalExpression ternary -> !(ternary.trueExpression() instanceof ExecutionScopeExpression)
                && !(ternary.falseExpression() instanceof ExecutionScopeExpression)
                && numeric(ternary.trueExpression()) && numeric(ternary.falseExpression());
            case CallExpression call when call.function() instanceof IdentifierExpression identifier -> switch (identifier.name()) {
                case MoLangControlFlow.LOAD -> call.arguments().size() == 1 && numeric(call.arguments().getFirst());
                case MoLangControlFlow.EQUAL -> call.arguments().size() == 2;
                default -> false;
            };
            case CallExpression call -> call.function() instanceof AccessExpression access
                && access.object() instanceof IdentifierExpression identifier && identifier.name().equalsIgnoreCase("math")
                && MoLangMath.numeric(access.property().toLowerCase(Locale.ROOT));
            default -> false;
        };
    }

    /** The form of a value an emitted expression must leave. */
    private enum Context {
        VALUE(MoLangBytecode.VALUE),
        NUMBER(ConstantDescs.CD_float),
        TEST(ConstantDescs.CD_boolean),
        EFFECT(ConstantDescs.CD_void);

        private final ClassDesc type;

        Context(final ClassDesc type) {
            this.type = type;
        }

        private MethodTypeDesc descriptor() {
            return MethodTypeDesc.of(this.type, FRAME);
        }

        private void returnFrom(final CodeBuilder code) {
            switch (this) {
                case VALUE -> code.areturn();
                case NUMBER -> code.freturn();
                case TEST -> code.ireturn();
                default -> code.return_();
            }
        }
    }

    private enum Branch {
        IF_EQ, IF_NE, IF_LT, IF_GE, IF_GT, IF_LE;

        private void jump(final CodeBuilder code, final Label target) {
            switch (this) {
                case IF_EQ -> code.ifeq(target);
                case IF_NE -> code.ifne(target);
                case IF_LT -> code.iflt(target);
                case IF_GE -> code.ifge(target);
                case IF_GT -> code.ifgt(target);
                default -> code.ifle(target);
            }
        }
    }

    @FunctionalInterface
    private interface Body {
        void emit(CodeBuilder code);
    }

    /** Class bytes compared by content. */
    private record Shape(byte[] bytes, int hash) {
        Shape(final byte[] bytes) {
            this(bytes, Arrays.hashCode(bytes));
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof Shape shape && shape.hash == this.hash && Arrays.equals(shape.bytes, this.bytes);
        }

        @Override
        public int hashCode() {
            return this.hash;
        }
    }

    private record Outlined(String name, int statement, Context context, Body body, boolean quiet, Expression expression) {
    }

}
