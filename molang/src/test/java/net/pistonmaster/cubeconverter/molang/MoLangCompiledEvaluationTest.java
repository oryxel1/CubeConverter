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

import org.junit.jupiter.api.Test;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.ArrayValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/** The compiled closures must produce the interpreter's results and side effects for every lowered form. */
class MoLangCompiledEvaluationTest {

    private static final List<String> SOURCES = List.of(
        "1 + 2 * 3 - 4 / 8",
        "10 / 0",
        "v.a = 5; v.b = v.a * 2; return v.b + 1;",
        "v.a = 2; return v.a > 1 && v.b < 3 || v.missing;",
        "!v.a; -v.a; return !(v.a <= 1) ? -v.a : v.a >= 2;",
        "v.zero ? 1 : (v.a ? 2 : 3)",
        "v.unset ?? 7",
        "v.deep.chain.value ?? 3",
        "(v.deep.chain.value ?? v.a) + (q.answer(2, 3) ?? 1)",
        "t.i = 0; loop(10, { t.i = t.i + 1; t.i > 5 ? break; }); return t.i;",
        "loop(3, { v.n = (v.n ?? 0) + 1; continue; v.never = 1; }); return v.n;",
        "v.k = 0; loop(20000, { v.k = v.k + 1; }); return v.k;",
        "t.sum = 0; for_each(t.entry, array.numbers, { t.sum = t.sum + t.entry; t.entry > 2 ? break; }); return t.sum;",
        "array.numbers[q.answer(1, 1)] + array.numbers[-3] + array.numbers[17]",
        "q.answer(4, 5) * q.flag + q.name.length",
        "q.name == 'steve' ? 1 : 0; return 'abc' == 'abc';",
        "v.text = 'abc'; return v.text != 'abd';",
        "math.sin(90) + math.clamp(v.a, 0, 3) + math.pi",
        "return (v.result = 4);",
        "return (t.x = 3);",
        "t.x = 1; t.x = t.x + 1; return t.x;",
        "c.owner.value + context.owner.value * 2",
        "this * 2 + 1",
        "v.a ? { v.r = 1; v.s = 2; } : { v.r = 3; }; return v.r + (v.s ?? 0);",
        "v.zero ? { v.r = 1; } : { v.r = 3; v.q = 4; }; return v.r + v.q;",
        "{ v.scoped = 9; }; return v.scoped;",
        "v.zero ? { return 5; } : { v.after = 1; }; return 2;",
        "v.fn = q.answer; return v.fn;",
        "q.missing_query(1) + q.answer()",
        "v.a = v.a * 1.5; v.a = v.a - 0.25; return v.a;"
    );

    @Test
    void compiledClosuresMatchTheInterpreterForLoweredForms() throws Exception {
        for (final String source : SOURCES) {
            final List<Expression> lowered = MoLangEngine.parse(source);
            assertNotSame(ArrayList.class, lowered.getClass(), source);
            final Scope compiledScope = scope();
            final Scope interpretedScope = scope();
            final var compiled = MoLangEngine.createReusableEvaluation(compiledScope);
            final var interpreted = MoLangEngine.createReusableEvaluation(interpretedScope);
            // Evaluate twice so stores from the first run feed the second.
            for (int run = 0; run < 2; run++) {
                final String expected = outcome(() -> interpreted.eval(new ArrayList<>(lowered), 1.5F));
                final String actual = outcome(() -> compiled.eval(lowered, 1.5F));
                assertEquals(expected, actual, source + " (run " + run + ")");
                assertEquals(variables(interpretedScope), variables(compiledScope), source + " variables (run " + run + ")");
            }
        }
    }

    private static String outcome(final Evaluation evaluation) {
        try {
            return describe(evaluation.run());
        } catch (final Exception failure) {
            return failure.getClass().getName();
        }
    }

    private static String describe(final Value value) {
        if (value instanceof NumberValue number) {
            return "number " + number.value();
        }
        if (value instanceof StringValue string) {
            return "string " + string.value();
        }
        if (value instanceof ArrayValue array) {
            return "array " + array.values().length;
        }
        if (value instanceof Function<?>) {
            return "function";
        }
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    @Test
    void reusableEvaluationsReadRebindingsOfRevisionedScopes() throws Exception {
        final Revisioned scope = new Revisioned();
        final MutableObjectBinding first = new MutableObjectBinding();
        first.set("x", NumberValue.of(1));
        scope.set("v", first);
        final var evaluation = MoLangEngine.createReusableEvaluation(scope);
        final List<Expression> expression = MoLangEngine.parse("v.x + v.x");
        assertEquals(2, evaluation.eval(expression).getAsNumber());
        first.set("x", NumberValue.of(2));
        assertEquals(4, evaluation.eval(expression).getAsNumber());
        final MutableObjectBinding second = new MutableObjectBinding();
        second.set("x", NumberValue.of(5));
        scope.set("v", second);
        assertEquals(10, evaluation.eval(expression).getAsNumber());
    }

    @Test
    void rootsThatShareOneCacheEntryReadTheirOwnBindings() throws Exception {
        // Find two root names whose slots land in the same entry of a layer's root cache.
        final String first = "collide_" + System.nanoTime();
        final int slot = MoLangEngine.Layer.rootSlot(first);
        String second = null;
        for (int index = 0; second == null; index++) {
            final String name = first + "_" + index;
            final int other = MoLangEngine.Layer.rootSlot(name);
            if (other != slot && (other & 15) == (slot & 15)) {
                second = name;
            }
        }
        final Revisioned scope = new Revisioned();
        final MutableObjectBinding one = new MutableObjectBinding();
        one.set("x", NumberValue.of(1));
        final MutableObjectBinding two = new MutableObjectBinding();
        two.set("x", NumberValue.of(20));
        scope.set(first, one);
        scope.set(second, two);
        final var evaluation = MoLangEngine.createReusableEvaluation(scope);
        final List<Expression> expression = MoLangEngine.parse(first + ".x + " + second + ".x * 2 + " + first + ".x");
        assertEquals(42, evaluation.eval(expression).getAsNumber());
        assertEquals(42, evaluation.eval(expression).getAsNumber());
    }

    @Test
    void compiledMemberAccessUsesTheKeysOfKeyedMembers() throws Exception {
        final Scope scope = Scope.create();
        final CaseFolded members = new CaseFolded();
        members.set("speed", NumberValue.of(3));
        scope.set("v", members);
        final var evaluation = MoLangEngine.createReusableEvaluation(scope);
        assertEquals(6, evaluation.eval(MoLangEngine.parse("v.Speed = v.SPEED * 2; return v.speed;")).getAsNumber());
        assertEquals(6, members.get("speed").getAsNumber());
    }

    private static Map<String, String> variables(final Scope scope) {
        final Map<String, String> result = new TreeMap<>();
        if (scope.get("variable") instanceof MutableObjectBinding variables) {
            for (final Map.Entry<String, ObjectProperty> entry : variables.entries().entrySet()) {
                result.put(entry.getKey(), describe(entry.getValue().value()));
            }
        }
        return result;
    }

    private static Scope scope() {
        final Scope scope = Scope.create();
        final MutableObjectBinding variables = new MutableObjectBinding();
        variables.set("a", NumberValue.of(2));
        variables.set("zero", NumberValue.zero());
        scope.set("variable", variables);
        scope.set("v", variables);
        final MutableObjectBinding query = new MutableObjectBinding();
        query.set("answer", (Function<Object>) (ignoredContext, arguments) -> {
            final float first = arguments.next().eval().getAsNumber();
            final float second = arguments.next().eval().getAsNumber();
            return NumberValue.of(first * 10 + second);
        });
        query.set("flag", NumberValue.one());
        query.set("name", StringValue.of("steve"));
        scope.set("query", query);
        scope.set("q", query);
        final MutableObjectBinding arrays = new MutableObjectBinding();
        arrays.set("numbers", ArrayValue.of(new Value[]{NumberValue.of(1), NumberValue.of(2), NumberValue.of(3), NumberValue.of(4)}));
        scope.set("array", arrays);
        final MutableObjectBinding owner = new MutableObjectBinding();
        owner.set("value", NumberValue.of(6));
        final MutableObjectBinding context = new MutableObjectBinding();
        context.set("owner", owner);
        scope.set("context", context);
        scope.set("c", context);
        return scope;
    }

    private interface Evaluation {
        Value run() throws Exception;
    }

    /** A caller scope that counts its rebindings, as actor scopes do. */
    private static final class Revisioned implements MoLangEngine.RevisionedScope {
        private final Scope delegate = Scope.create();
        private long revision;

        @Override
        public ObjectProperty getProperty(final String name) {
            return this.delegate.getProperty(name);
        }

        @Override
        public boolean set(final String name, final Value value) {
            this.revision++;
            return this.delegate.set(name, value);
        }

        @Override
        public Scope copy() {
            return this.delegate.copy();
        }

        @Override
        public void readOnly(final boolean readOnly) {
            this.delegate.readOnly(readOnly);
        }

        @Override
        public boolean readOnly() {
            return this.delegate.readOnly();
        }

        @Override
        public Map<String, ObjectProperty> entries() {
            return this.delegate.entries();
        }

        @Override
        public long revision() {
            return this.revision;
        }
    }

    /** Members keyed by their lowercase name, so only key-based access finds differently cased names. */
    private static final class CaseFolded extends MutableObjectBinding implements MoLangEngine.KeyedMembers {

        private final Map<Long, ObjectProperty> properties = new HashMap<>();

        @Override
        public ObjectProperty getProperty(final String name) {
            return this.properties.get((long) name.hashCode());
        }

        @Override
        public boolean set(final String name, final Value value) {
            return this.set((long) name.hashCode(), value);
        }

        @Override
        public long memberKey(final String name) {
            return name.toLowerCase(Locale.ROOT).hashCode();
        }

        @Override
        public ObjectProperty property(final long key) {
            return this.properties.get(key);
        }

        @Override
        public boolean set(final long key, final Value value) {
            this.properties.put(key, ObjectProperty.property(value, false));
            return true;
        }

    }

}
