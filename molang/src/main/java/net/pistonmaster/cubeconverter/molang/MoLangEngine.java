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

import net.pistonmaster.cubeconverter.molang.lexer.MolangLexer;
import net.pistonmaster.cubeconverter.molang.lexer.TokenKind;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@SuppressWarnings("UnstableApiUsage")
public final class MoLangEngine {

    /*
     * Root names are slotted as written, and servers that load many packs use more spellings than a small limit
     * allows. A name past the limit resolves through the scope on every read.
     */
    private static final int MAX_ROOT_SLOTS = 1 << 16;
    private static final Map<String, Integer> ROOT_SLOTS = new ConcurrentHashMap<>();

    public static void bindPropertyQueries(final MutableObjectBinding queries, final Map<String, Object> properties) {
        queries.set("has_property", (Function<Object>) (context, arguments) -> Value.of(arguments.length() > 0 && properties.containsKey(arguments.next().eval().getAsString())));
        queries.set("property", (Function<Object>) (context, arguments) -> arguments.length() == 0 ? NumberValue.zero() : Value.of(properties.getOrDefault(arguments.next().eval().getAsString(), 0)));
    }

    public static void runPreAnimation(final Scope scope, final List<String> expressions) throws IOException {
        new CompiledExpressions().runPreAnimation(scope, expressions);
    }

    public static Value eval(final Scope scope, final String expression) throws IOException {
        return eval(scope, parse(expression));
    }

    public static Value eval(final Scope scope, final List<Expression> expressions) {
        // A single evaluation cannot observe later scope changes, so it reads the caller scope directly.
        return new Evaluation(scope, false).eval(expressions);
    }

    /** Creates a caller-owned group sharing temporary variables and the VM result slot over a scope snapshot. */
    public static Evaluation createEvaluation(final Scope scope) {
        return new Evaluation(scope.copy(), false);
    }

    /**
     * Creates a caller-owned evaluator over the live scope. Each call behaves like {@link #eval(Scope, List)},
     * with fresh temporary variables and result slot, but reuses the bindings that eval would build per call.
     */
    public static Evaluation createReusableEvaluation(final Scope scope) {
        return new Evaluation(scope, true);
    }

    /**
     * Creates a caller-owned group evaluator over the live scope. Each {@link Evaluation#restart} begins a group like
     * {@link #createEvaluation}, with fresh temporary variables and result slot, but keeps the function table and
     * resolved bindings. Callers must not change top-level scope bindings while a group runs.
     */
    public static Evaluation createGroupEvaluation(final Scope scope) {
        return new Evaluation(scope, false);
    }

    public static List<Expression> parse(final String expression) throws IOException {
        return parse(expression, MoLangParser.Rules.MODERN);
    }

    public static List<Expression> parse(String expression, MoLangParser.Rules rules) throws IOException {
        return compile(MoLangParser.parseSyntax(expression, rules).expressions());
    }

    /** Compiles parsed source after consumer-specific validation and query binding. */
    public static List<Expression> compile(final List<Expression> expressions) throws IOException {
        return MoLangControlFlow.lower(expressions);
    }

    public static List<Expression> parse(final Reader reader) throws IOException {
        return compile(MoLangParser.parse(reader));
    }

    private MoLangEngine() {
    }

    /**
     * A scope that counts changes to its top-level bindings. Reusable evaluations over it keep the bindings that
     * compiled identifiers resolved, such as {@code query} and {@code variable}, until the next change.
     */
    public interface RevisionedScope extends Scope {
        long revision();
    }

    /**
     * An object whose members resolve through a key derived from the member name, such as a struct of hashed
     * variables. Compiled member reads and writes derive each name's key once for every implementing class.
     */
    public interface KeyedMembers extends ObjectValue {
        /** The key for a member name. It must depend only on the name and the implementing class. */
        long memberKey(String name);

        /** The member under a key, or {@code null}. */
        ObjectProperty property(long key);

        /** Stores a member under a key with the same rules as {@link #set(String, Value)}. */
        boolean set(long key, Value value);
    }

    /**
     * Members stored at fixed slots, such as {@link MoLangSlots}. Compiled expressions resolve each member name to
     * its slot once for every implementing class, then read and write the slot without boxing numbers.
     */
    public interface SlottedMembers extends ObjectValue {
        /** The slot for a member name, or -1 to use the name. It must depend only on the name and the implementing class. */
        int memberSlot(String name);

        /** Whether reading the slot finds a member, as a non-null {@link #getProperty} would report. */
        boolean has(int slot);

        /** The member's {@link Value#getAsNumber()}, without boxing a number. */
        float number(int slot);

        /** The member's {@link Value#getAsBoolean()}, without boxing a number. */
        boolean test(int slot);

        /** The member, or {@code null} when {@link #has} is false. */
        Value value(int slot);

        /** Stores a member with the same rules as {@link #set(String, Value)}. */
        boolean set(int slot, Value value);

        /** Stores a number with the same rules as {@link #set(String, Value)} for its {@link NumberValue}. */
        boolean set(int slot, float number);
    }

    /**
     * An object whose members never change once read, such as a table of bound host functions. Compiled calls
     * keep the function they read from it while the same object stays bound.
     */
    public interface StableMembers extends ObjectValue {
    }

    /** Caller-owned compiled source. Evaluation state always belongs to the supplied scope. */
    public static final class CompiledExpressions {

        private final MoLangParser.Rules rules;

        public CompiledExpressions() { this(MoLangParser.Rules.MODERN); }

        public CompiledExpressions(MoLangParser.Rules rules) {
            this.rules = rules;
        }

        private final Map<String, List<Expression>> expressions = new HashMap<>();
        private final Map<List<String>, Script> scripts = new HashMap<>();
        // Bedrock rejects invalid source once when it loads and skips it afterwards.
        private final Map<String, IOException> failures = new HashMap<>();

        public Value eval(final Scope scope, final String source) throws IOException {
            List<Expression> compiled = this.expressions.get(source);
            if (compiled == null) {
                final IOException failure = this.failures.get(source);
                if (failure != null) {
                    throw failure;
                }
                try {
                    compiled = parse(source, rules);
                } catch (final IOException invalid) {
                    this.failures.put(source, invalid);
                    throw invalid;
                }
                this.expressions.put(source, compiled);
            }
            return MoLangEngine.eval(scope, compiled);
        }

        public void runPreAnimation(final Scope scope, final List<String> sources) throws IOException {
            runScript(scope, sources);
        }

        /** Share temporaries for one invocation. Report invalid entries once, after running valid siblings. */
        public void runScript(final Scope scope, final List<String> sources) throws IOException {
            if (sources.isEmpty()) return;
            Script script = this.scripts.get(sources);
            final boolean firstRun = script == null;
            if (firstRun) {
                script = new Script(sources, rules);
                this.scripts.put(List.copyOf(sources), script);
            }
            final Evaluation frame = new Evaluation(scope, false);
            frame.runtime.runScript(frame.scope, script.parts, frame.result);
            if (firstRun && script.failure != null) throw script.failure;
        }
    }

    private static final class Script {
        private final List<MoLangControlFlow.Lowered> parts = new ArrayList<>();
        private IOException failure;

        // Only a complete entry is a recovery boundary. A semicolon within a branch never is.
        private final MoLangParser.Rules rules;

        Script(final List<String> lines, MoLangParser.Rules rules) throws IOException {
            this.rules = rules;
            int start = 0;
            final var closing = new ArrayDeque<TokenKind>();
            boolean guarded = false;
            for (int i = 0; i < lines.size(); i++) {
                final String line = lines.get(i);
                TokenKind last = null;
                try (MolangLexer lexer = MolangLexer.lexer(line)) {
                    for (TokenKind kind = lexer.next().kind(); kind != TokenKind.EOF; kind = lexer.next().kind()) {
                        switch (kind) {
                            case LBRACE -> {
                                guarded = true;
                                closing.push(TokenKind.RBRACE);
                            }
                            case LPAREN -> closing.push(TokenKind.RPAREN);
                            case LBRACKET -> closing.push(TokenKind.RBRACKET);
                            case RBRACE, RPAREN, RBRACKET -> {
                                // A broken inner expression can still have an identifiable outer boundary.
                                if (closing.contains(kind)) {
                                    while (closing.pop() != kind) {
                                        // Discard unmatched inner delimiters. Parsing reports the error.
                                    }
                                }
                            }
                            case QUES -> guarded = true;
                            case QUESQUES, AMPAMP, BARBAR -> guarded |= closing.isEmpty();
                            default -> { }
                        }
                        last = kind;
                    }
                }
                if (closing.isEmpty() && last == TokenKind.SEMICOLON) {
                    add(lines.subList(start, i + 1));
                    start = i + 1;
                    guarded = false;
                }
            }
            if (start == lines.size()) return;
            final var tail = lines.subList(start, lines.size());
            if (!closing.isEmpty() && !guarded) {
                // A broken standalone assignment must not swallow the remaining independent entries.
                for (String line : tail) add(List.of(line));
            } else {
                add(tail);
            }
        }

        private void add(final List<String> lines) {
            try {
                parts.add(MoLangControlFlow.lower(MoLangParser.parseSyntax(String.join("\n", lines), rules).expressions()));
            } catch (final IOException invalid) {
                if (failure == null) failure = invalid;
            }
        }
    }

    public static final class Evaluation {

        private final Layer scope;
        private final MoLangControlFlow runtime = new MoLangControlFlow();
        private final MoLangControlFlow.Result result = new MoLangControlFlow.Result();
        private final boolean isolated;

        private Evaluation(final Scope scope, final boolean isolated) {
            this.isolated = isolated;
            final Map<String, ObjectProperty> functions = this.runtime.functions(this.result);
            functions.put(MoLangControlFlow.EQUAL, ObjectProperty.property((Function<Object>) (context, arguments) -> {
                final Value left = arguments.next().eval();
                final Value right = arguments.next().eval();
                final boolean equal = left != null && right != null && (left.isString() || right.isString()
                    ? left.isString() && right.isString() && left.getAsString().equals(right.getAsString())
                    : left.getAsNumber() == right.getAsNumber());
                return Value.of(equal);
            }, false));
            this.scope = new Layer(scope, functions);
        }

        public Value eval(final String expression) throws IOException {
            return this.eval(parse(expression));
        }

        /** Starts a new group: later calls share fresh temporary variables and result slot until the next restart. */
        public void restart() {
            this.scope.temp = null;
            this.result.reset();
        }

        public Value eval(final List<Expression> expressions) {
            if (this.isolated) {
                this.scope.temp = null;
                this.result.reset();
            }
            return this.runtime.evaluate(this.scope, expressions, this.result);
        }

        public Value eval(final List<Expression> expressions, final float current) {
            this.scope.current(current);
            return this.eval(expressions);
        }

        /** Evaluates like {@link #eval(List)} and converts the result to a number without boxing a numeric result. */
        public float number(final List<Expression> expressions) {
            if (this.isolated) {
                this.scope.temp = null;
                this.result.reset();
            }
            return this.runtime.evaluateNumber(this.scope, expressions, this.result);
        }

        /** Evaluates like {@link #eval(List, float)} and converts the result like {@link #number(List)}. */
        public float number(final List<Expression> expressions, final float current) {
            this.scope.current(current);
            return this.number(expressions);
        }

    }

    /**
     * Read-only evaluation bindings over a caller scope. Copying the caller scope for every expression made
     * per-frame actor evaluation allocate and rehash every top-level binding, so group-owned names live here.
     */
    static final class Layer implements Scope {

        static final int BASE = 0;
        static final int FUNCTION = 1;
        static final int TEMP = 2;
        static final int MATH = 3;
        static final int THIS = 4;
        private static final int ROOT_CACHE = 16;

        private final Scope base;
        private final Map<String, ObjectProperty> functions;
        private final RevisionedScope revisioned;
        /*
         * Resolved root values in a small direct-mapped cache, tagged with their slot plus one. An expression reads a
         * handful of roots, and particles own a layer each, so the cache stays small whatever the number of slots.
         * Scope bindings are immutable properties, and every change bumps the revision.
         */
        private Value[] roots;
        private int[] rootSlots;
        private long rootsRevision = -1;
        // Most expressions never touch temporary variables, so the binding is created on first use.
        private ObjectProperty temp;
        private final ObjectProperty math;
        // Channels pass their current value on every evaluation, but few expressions read it, so it is boxed on use.
        private ObjectProperty current;
        private boolean hasCurrent;
        private float currentNumber;

        private Layer(final Scope base, final Map<String, ObjectProperty> functions) {
            this.base = base;
            this.functions = functions;
            this.revisioned = base instanceof RevisionedScope revisionedBase ? revisionedBase : null;
            this.math = base.get("math") instanceof ObjectValue standard ? ObjectProperty.property(MoLangMath.extend(standard), false) : null;
        }

        private ObjectProperty temp() {
            if (this.temp == null) {
                this.temp = ObjectProperty.property(new Temporaries(), false);
            }
            return this.temp;
        }

        private void current(final float current) {
            this.hasCurrent = true;
            this.currentNumber = current;
            this.current = null;
        }

        private ObjectProperty current() {
            if (this.current == null && this.hasCurrent) {
                this.current = ObjectProperty.property(NumberValue.of(this.currentNumber), false);
            }
            return this.current;
        }

        @Override
        public ObjectProperty getProperty(final String name) {
            final ObjectProperty local = this.local(name);
            return local != null ? local : this.base.getProperty(name);
        }

        /** Resolves a name classified by {@link #kind} with the same precedence as {@link #getProperty}. */
        Value lookup(final int kind, final String name) {
            final ObjectProperty local = switch (kind) {
                case FUNCTION -> this.functions.get(name);
                case TEMP -> this.temp();
                case MATH -> this.math;
                case THIS -> this.current();
                default -> null;
            };
            final ObjectProperty property = local != null ? local : this.base.getProperty(name);
            return property == null ? Value.nil() : property.value();
        }

        /** Resolves a caller-scope name through its {@link #rootSlot}, reusing the binding until the scope changes. */
        Value lookupBase(final int slot, final String name) {
            if (slot >= 0 && this.revisioned != null) {
                final long revision = this.revisioned.revision();
                int[] slots = this.rootSlots;
                if (slots == null) {
                    slots = this.rootSlots = new int[ROOT_CACHE];
                    this.roots = new Value[ROOT_CACHE];
                }
                if (revision != this.rootsRevision) {
                    Arrays.fill(slots, 0);
                    this.rootsRevision = revision;
                }
                final int index = slot & ROOT_CACHE - 1;
                if (slots[index] == slot + 1) {
                    return this.roots[index];
                }
                final ObjectProperty property = this.base.getProperty(name);
                if (property == null) {
                    return Value.nil();
                }
                final Value value = property.value();
                this.roots[index] = value;
                slots[index] = slot + 1;
                return value;
            }
            final ObjectProperty property = this.base.getProperty(name);
            return property == null ? Value.nil() : property.value();
        }

        /** A small index for a caller-scope name as written, or -1 once the shared index is full. */
        static int rootSlot(final String name) {
            final Integer known = ROOT_SLOTS.get(name);
            if (known != null) {
                return known;
            }
            synchronized (ROOT_SLOTS) {
                final Integer existing = ROOT_SLOTS.get(name);
                if (existing != null) {
                    return existing;
                }
                if (ROOT_SLOTS.size() >= MAX_ROOT_SLOTS) {
                    return -1;
                }
                final int slot = ROOT_SLOTS.size();
                ROOT_SLOTS.put(name, slot);
                return slot;
            }
        }

        /** The local binding a name selects, decided once for compiled identifiers. */
        static int kind(final String name) {
            if (!name.isEmpty() && name.charAt(0) == '\0') {
                return FUNCTION;
            } else if (name.equalsIgnoreCase("t") || name.equalsIgnoreCase("temp")) {
                return TEMP;
            } else if (name.equalsIgnoreCase("math")) {
                return MATH;
            } else if (name.equalsIgnoreCase("this")) {
                return THIS;
            }
            return BASE;
        }

        private ObjectProperty local(final String name) {
            if (!name.isEmpty() && name.charAt(0) == '\0') {
                return this.functions.get(name);
            } else if (name.equalsIgnoreCase("t") || name.equalsIgnoreCase("temp")) {
                return this.temp();
            } else if (name.equalsIgnoreCase("math")) {
                return this.math;
            } else if (name.equalsIgnoreCase("this")) {
                return this.current();
            }
            return null;
        }

        @Override
        public boolean set(final String name, final Value value) {
            return false;
        }

        @Override
        public Map<String, ObjectProperty> entries() {
            final Map<String, ObjectProperty> entries = new HashMap<>(this.base.entries());
            entries.putAll(this.functions);
            entries.put("temp", this.temp());
            entries.put("t", this.temp());
            if (this.math != null) {
                entries.put("math", this.math);
            }
            if (this.current() != null) {
                entries.put("this", this.current());
            }
            return entries;
        }

        @Override
        public Scope copy() {
            final Scope copy = Scope.create();
            this.entries().forEach((name, property) -> copy.set(name, property.value()));
            copy.readOnly(true);
            return copy;
        }

        @Override
        public void readOnly(final boolean readOnly) {
        }

        @Override
        public boolean readOnly() {
            return true;
        }

    }

    /**
     * Temporary variables in fixed slots. They keep {@link MutableObjectBinding}'s exact-name rules, and names
     * beyond the registry's bound use its map.
     */
    static final class Temporaries extends MutableObjectBinding implements SlottedMembers {

        private static final MoLangSlots.Registry<String> NAMES = new MoLangSlots.Registry<>(4096);
        private final MoLangSlots slots = new MoLangSlots();

        @Override
        public ObjectProperty getProperty(final String name) {
            final int slot = NAMES.find(name);
            if (slot < 0) {
                return super.getProperty(name);
            }
            final Value value = this.slots.value(slot);
            return value == null ? null : ObjectProperty.property(value, false);
        }

        @Override
        public boolean set(final String name, final Value value) {
            final int slot = NAMES.index(name);
            return slot < 0 ? super.set(name, value) : this.set(slot, value);
        }

        @Override
        public int memberSlot(final String name) {
            return NAMES.index(name);
        }

        @Override
        public boolean has(final int slot) {
            return this.slots.has(slot);
        }

        @Override
        public float number(final int slot) {
            return this.slots.number(slot);
        }

        @Override
        public boolean test(final int slot) {
            return this.slots.test(slot);
        }

        @Override
        public Value value(final int slot) {
            return this.slots.value(slot);
        }

        @Override
        public boolean set(final int slot, final Value value) {
            if (this.blocked()) {
                return false;
            }
            this.slots.set(slot, value);
            return true;
        }

        @Override
        public boolean set(final int slot, final float number) {
            if (this.blocked()) {
                return false;
            }
            this.slots.set(slot, number);
            return true;
        }

    }

}
