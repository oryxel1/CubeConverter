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

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.MolangInterpreter;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MoLangMathTest {

    @Test
    void libraryMathKeepsTheLibraryResultsWithoutItsReflectiveCalls() throws Exception {
        final Object[][] calls = {
            {"abs", -2.5F}, {"acos", .5F}, {"asin", .5F}, {"atan", 2F}, {"atan2", 1F, -1F}, {"ceil", 1.2F},
            {"copy_sign", 3F, -1F}, {"cos", 60F}, {"exp", 1.5F}, {"floor", -1.2F}, {"hermite_blend", .3F},
            {"lerp", 2F, 6F, .25F}, {"ln", 10F}, {"max", 2F, 7F}, {"min", 2F, 7F}, {"mod", -7F, 3F},
            {"pow", .7F, 2F}, {"round", 2.5F}, {"sin", 36F}, {"sqrt", 2F}, {"trunc", -2.7F}, {"d2r", 180F},
            {"r2d", 1F}, {"pow", 3F}, {"lerp", 2F, 6F}, {"max", 1F, 2F, 9F}
        };
        final ObjectValue library = (ObjectValue) MolangInterpreter.standard().scope().get("math");
        final Scope scope = Scope.create();
        final MutableObjectBinding variables = new MutableObjectBinding();
        scope.set("v", variables);
        scope.set("math", library);
        for (final Object[] call : calls) {
            final String name = (String) call[0];
            final float[] arguments = new float[call.length - 1];
            final StringBuilder source = new StringBuilder("math.").append(name).append('(');
            for (int index = 0; index < arguments.length; index++) {
                arguments[index] = (Float) call[index + 1];
                // Variable operands keep the call out of constant folding.
                variables.set("a" + index, Value.of(arguments[index]));
                source.append(index == 0 ? "" : ", ").append("v.a").append(index);
            }
            final String expression = source.append(')').toString();
            assertEquals(library(library, name, arguments), MoLangEngine.eval(scope, expression).getAsNumber(), expression);
        }
        variables.set("n", Value.of(1F));
        assertEquals(2F, MoLangEngine.eval(scope, "v.n = 1; return math.max(1, 2, v.n = 9) * v.n;").getAsNumber(),
                "a call does not evaluate arguments beyond its arity");
    }

    @SuppressWarnings("unchecked")
    private static float library(final ObjectValue math, final String name, final float... values) {
        final Function<Object> function = (Function<Object>) math.getProperty(name).value();
        return function.evaluate(null, new Function.Arguments() {
            private int next;

            @Override
            public Function.Argument next() {
                final int index = this.next++;
                return new Function.Argument() {
                    @Override
                    public Expression expression() {
                        return null;
                    }

                    @Override
                    public Value eval() {
                        return index < values.length ? NumberValue.of(values[index]) : NumberValue.zero();
                    }
                };
            }

            @Override
            public int length() {
                return values.length;
            }
        }).getAsNumber();
    }

    @Test
    void reducesHalfTurnsAndLargeFiniteAnglesWithoutIteration() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(-180F, MoLangMath.minAngle(180F));
            assertEquals(-180F, MoLangMath.minAngle(-180F));
            assertEquals(-180F, MoLangMath.minAngle(540F));
            assertEquals(0F, MoLangMath.minAngle(-720F));
            assertEquals(-60F, MoLangMath.minAngle(1E30F));
            assertEquals(60F, MoLangMath.minAngle(-1E30F));
            assertTrue(Float.isFinite(MoLangMath.minAngle(Float.MAX_VALUE)));
            assertTrue(Float.isFinite(MoLangMath.minAngle(-Float.MAX_VALUE)));
        });
    }

    @Test
    void preservesDirectedEndpointsWrapsTiesAndAllowsExtrapolation() throws Exception {
        final float[][] cases = {
            {90F, 0F, 0F, 90F}, {90F, 0F, .25F, 67.5F}, {90F, 0F, 1F, 0F},
            {350F, 10F, .5F, 360F}, {10F, 350F, .5F, 0F}, {0F, 180F, .5F, -90F},
            {180F, 0F, .5F, 90F}, {90F, 0F, 2F, -90F}, {720F, -90F, 1F, 630F}
        };
        for (float[] row : cases) {
            assertEquals(row[3], MoLangMath.lerpRotate(row[0], row[1], row[2]));
        }
        final Scope scope = MolangInterpreter.standard().scope();
        final MutableObjectBinding variables = new MutableObjectBinding();
        scope.set("v", variables);
        assertEquals(1.25F, MoLangEngine.eval(scope,
                "v.n=0; return math.lerprotate(v.n=v.n+1,v.n=v.n+1,(v.n=v.n+1)/12);").getAsNumber());
        assertEquals(3F, variables.get("n").getAsNumber());
        assertEquals(-180F, MoLangEngine.eval(scope, "math.min_angle(180)").getAsNumber());
        assertEquals(.25F, MoLangEngine.eval(scope, "math.ease_in_quad(0,1,0.5)").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "math.inverse_lerp(5,7,9)").getAsNumber());
        assertEquals(3F, MoLangEngine.eval(scope, "math.abs(-3)").getAsNumber());
    }

    @Test
    void matchesNativeSignClampAndDieRollEdges() throws Exception {
        final Scope scope = MolangInterpreter.standard().scope();
        assertEquals(1F, MoLangEngine.eval(scope, "math.sign(0)").getAsNumber());
        assertEquals(-1F, MoLangEngine.eval(scope, "math.sign(-0.5)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.clamp(5, 10, 0)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.die_roll(1.5, 1, 1)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.die_roll(-1, 1, 1)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "1 / 0").getAsNumber());
    }

    @Test
    void clampsOutwardRandomIntegersToFractionalBounds() throws Exception {
        assertEquals(1.7F, MoLangMath.randomInteger(1.7F, 3.2F, 1L));
        assertEquals(2F, MoLangMath.randomInteger(1.7F, 3.2F, 2L));
        assertEquals(3.2F, MoLangMath.randomInteger(1.7F, 3.2F, 4L));
        final Scope scope = MolangInterpreter.standard().scope();
        final Set<Float> seen = new HashSet<>();
        for (int i = 0; i < 400; i++) {
            seen.add(MoLangEngine.eval(scope, "math.random_integer(3.2, 1.7)").getAsNumber());
        }
        assertEquals(Set.of(1.7F, 2F, 3F, 3.2F), seen);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_ANGLES", matches = ".+")
    void matchesNativeConstantAndRuntimeAngleCases() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_ANGLES")))).getAsJsonObject();
        final Scope scope = MolangInterpreter.standard().scope();
        final MutableObjectBinding queries = new MutableObjectBinding();
        scope.set("q", queries);
        final var angleProgram = MoLangEngine.parse("math.min_angle(q.a)");
        final var rotationProgram = MoLangEngine.parse("math.lerprotate(q.a,q.b,q.t)");
        for (var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final var args = row.getAsJsonArray("arguments");
            final float a = args.get(0).getAsFloat();
            final boolean rotation = args.size() == 3;
            final float b = rotation ? args.get(1).getAsFloat() : 0F;
            final float t = rotation ? args.get(2).getAsFloat() : 0F;
            final float expected = Float.intBitsToFloat((int) row.get("resultBits").getAsLong());
            final float result = rotation ? MoLangMath.lerpRotate(a, b, t) : MoLangMath.minAngle(a);
            assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(result), row.toString());
            queries.set("a", Value.of(a));
            queries.set("b", Value.of(b));
            queries.set("t", Value.of(t));
            assertEquals(Float.isFinite(expected) ? (expected == 0F ? 0F : expected) : 0F,
                    MoLangEngine.eval(scope, rotation ? rotationProgram : angleProgram).getAsNumber(), row.toString());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_EASING", matches = ".+")
    void exposesNativeEasingToProtocolControllerEvaluation() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_EASING")))).getAsJsonObject();
        final Scope scope = MolangInterpreter.standard().scope();
        final MutableObjectBinding queries = new MutableObjectBinding();
        scope.set("q", queries);
        final var programs = new HashMap<String, List<Expression>>();
        for (var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final String name = row.get("name").getAsString();
            if (!programs.containsKey(name)) {
                programs.put(name, MoLangEngine.parse(name + "(q.a,q.b,q.t)"));
            }
            final var args = row.getAsJsonArray("arguments");
            queries.set("a", Value.of(args.get(0).getAsFloat()));
            queries.set("b", Value.of(args.get(1).getAsFloat()));
            queries.set("t", Value.of(args.get(2).getAsFloat()));
            final float expected = row.get("result").isJsonNull() ? 0F : row.get("result").getAsFloat();
            assertEquals(expected, MoLangEngine.eval(scope, programs.get(name)).getAsNumber(),
                    8 * Math.ulp(expected) + .00001F, row.toString());
        }
        assertEquals(31, programs.size());
    }

}
