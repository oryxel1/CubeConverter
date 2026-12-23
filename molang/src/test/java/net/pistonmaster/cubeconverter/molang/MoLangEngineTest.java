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
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.pistonmaster.cubeconverter.molang.parser.ParseException;
import net.pistonmaster.cubeconverter.molang.parser.ast.CallExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.Map;
import java.util.List;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MoLangEngineTest {

    @Test
    void keepsLiteralsAndErrorPositionsIndependentAcrossInputs() throws IOException {
        for (final String text : List.of("café", "日本語", "", "🎵", "plain")) {
            assertEquals(text, MoLangEngine.eval(scope(), "'" + text + "'").getAsString());
        }
        MoLangParser.parse("v.x=1;\nreturn v.x;");
        final var error = assertThrows(ParseException.class, () -> MoLangParser.parse("'🎵' + @"));
        assertEquals(1, error.cursor().line());
        assertEquals(7, error.cursor().column());
        final var afterSuffix = assertThrows(ParseException.class, () -> MoLangParser.parse("1.0f + @"));
        assertEquals(8, afterSuffix.cursor().column());
        assertEquals(3F, MoLangEngine.eval(scope(), "1+2").getAsNumber());
    }

    @Test
    void concurrentParsesKeepTheirOwnTokensAndGrouping() throws Exception {
        final var workers = Executors.newFixedThreadPool(4);
        try {
            final List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 100; i++) {
                final String source = "(v.x+" + i + ")";
                tasks.add(workers.submit(() -> {
                    final var syntax = MoLangParser.parseSyntax(source);
                    assertTrue(syntax.isParenthesized(syntax.expressions().get(0)));
                    return syntax.expressions();
                }));
            }
            for (int i = 0; i < tasks.size(); i++) {
                assertEquals(MoLangParser.parse("v.x+" + i), tasks.get(i).get());
            }
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void bindsArrowMoreTightlyThanNegationOnEitherSide() throws IOException {
        assertEquals(MoLangParser.parse("-(a -> b)"), MoLangParser.parse("-a -> b"));
        assertEquals(MoLangParser.parse("a -> (-(b -> c))"), MoLangParser.parse("a -> -b -> c"));
        assertEquals(MoLangParser.parse("(a -> b) -> c"), MoLangParser.parse("a -> b -> c"));
    }

    @Test
    void rejectsInvalidInputWithoutSkippingCharactersOrInsertingDelimiters() {
        for (final String source : List.of("1 @ + 2", "1 + 2 #", "f(1,)", "(1 + 2", "'unclosed", "1e+", "1 2")) {
            assertThrows(ParseException.class, () -> MoLangParser.parse(source), source);
        }
        final var error = assertThrows(ParseException.class, () -> MoLangParser.parse("v.x=1;\n  @return 2;"));
        assertEquals(10, error.cursor().index());
        assertEquals(2, error.cursor().line());
        assertEquals(3, error.cursor().column());
    }

    @Test
    void reportsTheFirstInvalidOperandEvenWhenTheRestOfTheScriptIsMalformed() {
        final var error = assertThrows(ParseException.class, () -> MoLangParser.parse("f(-v.x=1, v.y=);"));
        assertEquals(7, error.cursor().column());
        assertTrue(error.getMessage().contains("assignment requires a variable member"));
        final var member = assertThrows(ParseException.class, () -> MoLangParser.parse(".name"));
        assertEquals(2, member.cursor().column());
    }

    @Test
    void distinguishesResourceSegmentsFromFieldsAndFloatSuffixes() throws IOException {
        final var resources = new MutableObjectBinding();
        resources.set("16_0", Value.of(5));
        resources.set("16", Value.of(2));
        resources.set("layer.5f1f.0", Value.of(7));
        final var scope = scope();
        scope.set("texture", resources);
        scope.set("geometry", resources);
        assertEquals(7F, MoLangEngine.eval(scope, "geometry.16 + texture.16_0").getAsNumber());
        assertEquals(7F, MoLangEngine.eval(scope, "texture.layer.5f1f.0").getAsNumber());
        assertEquals(MoLangParser.parse("v.x"), MoLangParser.parse("v . x"));
        for (final String source : List.of("v.true", "v.1", "texture.layer. field", "1f.x", "1 f")) {
            assertThrows(ParseException.class, () -> MoLangParser.parse(source), source);
        }
    }

    @Test
    void evaluatesLongBoneConditionsAndNestedFrameOffsets() throws IOException {
        final Scope scope = Scope.standard();
        MoLangEngine.eval(scope, "v.frame = 1;");
        assertEquals(1, MoLangEngine.eval(scope, "v.frame == 0 || ".repeat(512)
                + "v.frame == 1 || v.unset").getAsNumber());
        assertEquals(7, MoLangEngine.eval(scope, "math.floor(" + "(v.frame == 0 ? 0 : ".repeat(60)
                + "7.5" + ")".repeat(60) + ")").getAsNumber());
    }

    @Test
    void limitsRecursiveOperandsButParsesLongFlatChains() {
        assertDoesNotThrow(() -> MoLangParser.parse("1+".repeat(4096) + "1"));
        assertDoesNotThrow(() -> MoLangParser.parse("1?".repeat(63) + "1" + ":0".repeat(63)));
        assertThrowsExactly(IOException.class, () -> MoLangParser.parse("1?".repeat(4096) + "1"));
        assertThrowsExactly(IOException.class, () -> MoLangParser.parse("!".repeat(4096) + "1"));
        assertThrowsExactly(IOException.class, () -> MoLangParser.parse("v.x=" + "!".repeat(4096) + "1;"));
        assertThrowsExactly(IOException.class, () -> MoLangParser.parse("f(".repeat(4096) + "1"));
    }

    @Test
    void distinguishesControllerFloatSuffixesFromQuotedTextAndAliasSpelling() throws IOException {
        assertEquals(179.5F, MoLangEngine.eval(scope(), "180.0f - .5F").getAsNumber());
        assertEquals("1.0f", MoLangEngine.eval(scope(), "'1.0f'").getAsString());
        final var resources = new MutableObjectBinding();
        resources.set("layer.1f", Value.of(7));
        final var scope = scope();
        scope.set("texture", resources);
        assertEquals(7, MoLangEngine.eval(scope, "texture.layer.1f").getAsNumber());
    }

    @Test
    void foldsLiteralOperationsAtFloatPrecisionBeforeEvaluation() throws IOException {
        final var parsed = MoLangEngine.parse("!(2 > 3) && 1 != 0 ? (16777216 + 1 - 16777216) + 2 * 3 + 1 / 0 : 7");
        assertEquals(List.of(FloatExpression.of(6F)), parsed);
    }

    @Test
    void compiledArithmeticReadsLiveVariablesAndDoesNotRunSkippedAssignments() throws IOException {
        final Scope scope = Scope.standard();
        final var program = MoLangEngine.parse("v.x * (2 + 3)");
        MoLangEngine.eval(scope, "v.x = 2;");
        assertEquals(10F, MoLangEngine.eval(scope, program).getAsNumber());
        MoLangEngine.eval(scope, "v.x = 4; (1 > 2) && (v.x = 9);");
        assertEquals(20F, MoLangEngine.eval(scope, program).getAsNumber());
        assertEquals(0F, MoLangEngine.eval(Scope.standard(), "v.x").getAsNumber());
    }

    @Test
    void preservesTheResultPointerWhenStoringNumericConstantsInTemporaries() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertEquals(0, group.eval("return (t.x=3);").getAsNumber());
        assertEquals(7, group.eval("v.seed=0;return 7;").getAsNumber());
        assertEquals(99, group.eval("99").getAsNumber());
        assertEquals(7, group.eval("return (t.x=1+2);").getAsNumber());
        assertEquals(3, group.eval("t.x").getAsNumber());
        assertEquals(4, group.eval("return (t.x=4);").getAsNumber());
        assertEquals(1, group.eval("return (t.x='a'=='a');").getAsNumber());
    }

    @Test
    void reusableEvaluationIsolatesTemporariesAndReadsTheLiveScope() throws Exception {
        final Scope scope = scope();
        final var evaluation = MoLangEngine.createReusableEvaluation(scope);
        assertEquals(3, evaluation.eval(MoLangEngine.parse("t.x=3;return t.x;")).getAsNumber());
        assertEquals(0, evaluation.eval(MoLangEngine.parse("t.x")).getAsNumber());
        assertEquals(0, evaluation.eval(MoLangEngine.parse("return (t.x=3);")).getAsNumber());
        evaluation.eval(MoLangEngine.parse("v.seed=5;"));
        assertEquals(5, MoLangEngine.eval(scope, "v.seed").getAsNumber());
        assertEquals(6, evaluation.eval(MoLangEngine.parse("this+1"), 5).getAsNumber());
    }

    @Test
    void restartedGroupSharesTemporariesOnlyWithinTheGroup() throws Exception {
        final var group = MoLangEngine.createGroupEvaluation(scope());
        group.restart();
        assertEquals(0, group.eval(MoLangEngine.parse("return (t.x=3);")).getAsNumber());
        assertEquals(3, group.eval(MoLangEngine.parse("t.x")).getAsNumber());
        group.restart();
        assertEquals(0, group.eval(MoLangEngine.parse("t.x")).getAsNumber());
        assertEquals(0, group.eval(MoLangEngine.parse("return (t.x=4);")).getAsNumber());
    }

    @Test
    void runsEveryStatementInParenthesizedListsLikeNativeBedrock() throws Exception {
        // BDS 1.26.66.1 runs all four forms; an unclosed list is its "Could not find Right Parenthesis" error.
        final var group = MoLangEngine.createEvaluation(scope());
        group.eval("v.first = 0.0; v.first ? (v.a = 1; v.b = 2;) : (v.a = 3; v.b = 4;);");
        assertEquals(3, group.eval("v.a").getAsNumber());
        assertEquals(4, group.eval("v.b").getAsNumber());
        group.eval("v.first = 1.0; v.first ? (v.first = 0.0; v.c = 5; v.d = 6;) : (v.c = 7;);");
        assertEquals(5, group.eval("v.c").getAsNumber());
        assertEquals(6, group.eval("v.d").getAsNumber());
        assertEquals(0, group.eval("v.first").getAsNumber());
        group.eval("(v.g = 1; v.h = 2;);");
        assertEquals(2, group.eval("v.h").getAsNumber());
        assertThrows(ParseException.class, () -> MoLangParser.parse("v.t ? (v.k = 1; v.l = 2; : (v.k = 3;);"));
    }

    @Test
    void preAnimationKeepsSplitBranchesAndTemporariesTogetherAcrossFrames() throws IOException {
        final Scope scope = scope();
        final var compiled = new MoLangEngine.CompiledExpressions();
        final var lines = List.of("t.index = 3;", "v.enabled ? {", "  v.model = t.index;",
                "  v.detail ? {", "    v.model = v.model + 1;", "  };", "} : {", "  v.model = 2;", "};",
                "v.after = v.model;");
        for (int enabled : List.of(0, 1, 0)) {
            compiled.eval(scope, "v.enabled = " + enabled + "; v.detail = 1;");
            compiled.runPreAnimation(scope, lines);
            assertEquals(enabled == 1 ? 4 : 2, compiled.eval(scope, "v.after").getAsNumber());
        }
        MoLangEngine.runPreAnimation(scope, List.of("v.enabled ? {", "v.model = 10;", "};"));
        assertEquals(2, compiled.eval(scope, "v.model").getAsNumber());
    }

    @Test
    void invalidPreAnimationNeverRunsAnOrphanedBranchBody() throws IOException {
        final var compiled = new MoLangEngine.CompiledExpressions();
        final Scope scope = scope();
        final var lines = List.of("v.model = 0;", "0 ? {", "v.model = 1;", "v.bad = (1;", "};", "v.after = 2;");
        assertThrows(IOException.class, () -> compiled.runPreAnimation(scope, lines));
        compiled.runPreAnimation(scope, lines);
        assertEquals(0, compiled.eval(scope, "v.model").getAsNumber());
        assertEquals(2, compiled.eval(scope, "v.after").getAsNumber());
    }

    @Test
    void unsetReadStopsOnlyTheCurrentEntryAndKeepsEarlierTemporaries() throws IOException {
        final var compiled = new MoLangEngine.CompiledExpressions();
        final Scope scope = scope();
        final var lines = List.of("t.index = 3; v.model = 1;", "v.count = v.count + 1; v.model = 9;",
                "v.after = v.model + t.index;");
        compiled.runPreAnimation(scope, lines);
        assertEquals(4, compiled.eval(scope, "v.after").getAsNumber());
        compiled.eval(scope, "v.count = 0;");
        compiled.runPreAnimation(scope, lines);
        assertEquals(12, compiled.eval(scope, "v.after").getAsNumber());
    }

    @Test
    void returnFromSplitBlockEndsTheScriptBeforeLaterEntries() throws IOException {
        final Scope scope = scope();
        MoLangEngine.runPreAnimation(scope, List.of("v.model=3;", "1 ? {", "return 1;", "};", "v.model=9;"));
        assertEquals(3, MoLangEngine.eval(scope, "v.model").getAsNumber());
    }

    @Test
    void syntaxErrorCannotExposeAnInactiveParenthesizedBodyOrPartialEntry() throws IOException {
        final var compiled = new MoLangEngine.CompiledExpressions();
        final Scope scope = scope();
        final var lines = List.of("v.model = 0;", "0 ? (v.x = 1;", "v.model = 4;", "v.y = 2;);",
                "v.after = v.model;", "v.model = 7; v.bad = (1;");
        assertThrows(IOException.class, () -> compiled.runPreAnimation(scope, lines));
        assertEquals(0, compiled.eval(scope, "v.after").getAsNumber());
        assertEquals(0, compiled.eval(scope, "v.model").getAsNumber());
    }

    @Test
    void preAnimationSkipsAnInvalidListAfterReportingItOnceAndRunsTheRest() throws Exception {
        final var compiled = new MoLangEngine.CompiledExpressions();
        final Scope scope = scope();
        final List<String> sources = List.of("v.count = (v.count ?? 0) + 1;", "v.k = (1;", "v.after = (v.after ?? 0) + 1;");
        assertThrows(IOException.class, () -> compiled.runPreAnimation(scope, sources));
        compiled.runPreAnimation(scope, sources);
        compiled.runPreAnimation(scope, sources);
        assertEquals(3, MoLangEngine.eval(scope, "v.count").getAsNumber());
        assertEquals(3, MoLangEngine.eval(scope, "v.after").getAsNumber());
    }

    @Test
    void snapshotsOperandsWhileKeepingTheSelectedVariableSlotLive() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertFalse(group.eval("t.x=2;return t.x==(t.x=3);").getAsBoolean());
        assertFalse(group.eval("t.x=2;return (t.y=t.x)==(t.x=3);").getAsBoolean());
        assertEquals(3, group.eval("t.x=2;return t.x+(1?(t.x=3):0);").getAsNumber());
        assertEquals(3, group.eval("t.x").getAsNumber());
    }

    @Test
    void preservesBranchAndLoopResultsAcrossScopesAndJumps() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertEquals(2, group.eval("loop(2,{break;});return (t.z=4);").getAsNumber());
        assertEquals(2, group.eval("loop(2,{continue;});return (t.z=4);").getAsNumber());
        assertEquals(0, group.eval("t.x=2;loop(2,{t.y=(t.z=3);});return t.y;").getAsNumber());
        assertEquals(2, group.eval("t.x=2;loop(2,{t.y=(t.z=3);continue;});return t.y;").getAsNumber());
        assertEquals(0, group.eval("t.x=2;return (t.y={t.z=3;});").getAsNumber());
        assertEquals(3, group.eval("t.z").getAsNumber());
        assertEquals(3, group.eval("t.x=0;t.x?2;return (t.x=3);").getAsNumber());
        assertEquals(0, group.eval("t.y=t.missing??(t.x=3);return t.y;").getAsNumber());
    }

    @Test
    void retainsGroupingByOccurrenceWithoutChangingTheEvaluationTree() throws Exception {
        final var syntax = MoLangParser.parseSyntax("first(v.a=1,(v.a=1));");
        final var call = (CallExpression) syntax.expressions().get(0);
        assertEquals(call.arguments().get(0), call.arguments().get(call.arguments().size() - 1));
        assertFalse(syntax.isParenthesized(call.arguments().get(0)));
        assertTrue(syntax.isParenthesized(call.arguments().get(call.arguments().size() - 1)));
        assertEquals(MoLangParser.parse("first(v.a=1,(v.a=1));"), syntax.expressions());
    }

    @Test
    void resolvesDottedResourceAliasesAsOneNameWithoutChangingNumericExpressions() throws Exception {
        final Scope scope = scope();
        for (final String namespace : List.of("texture", "geometry", "material")) {
            final var resources = new MutableObjectBinding();
            resources.set("num.0", Value.of(7));
            resources.set("num.00", Value.of(8));
            resources.set("num.1.5", Value.of(9));
            resources.set("num.0f", Value.of(10));
            resources.set("num.1a", Value.of(11));
            resources.set("num..0", Value.of(12));
            resources.block();
            scope.set(namespace, resources);
            assertEquals(7, MoLangEngine.eval(scope, namespace + ".num.0").getAsNumber());
            assertEquals(8, MoLangEngine.eval(scope, namespace + ".num.00").getAsNumber());
            assertEquals(9, MoLangEngine.eval(scope, namespace + ".num.1.5").getAsNumber());
            assertEquals(10, MoLangEngine.eval(scope, namespace + ".num.0f").getAsNumber());
            assertEquals(11, MoLangEngine.eval(scope, namespace + ".num.1a").getAsNumber());
            assertEquals(12, MoLangEngine.eval(scope, namespace + ".num..0").getAsNumber());
            assertEquals(8, MoLangEngine.eval(scope, "0 ? " + namespace + ".num.0 : " + namespace + ".num.00").getAsNumber());
            assertEquals(9.5F, MoLangEngine.eval(scope, namespace + ".num.0 + 2.5").getAsNumber());
            assertEquals(7.5F, MoLangEngine.eval(scope, namespace + ".num.0 + .5").getAsNumber());
            assertEquals(9, MoLangEngine.eval(scope, namespace + ".num.0 + 2f").getAsNumber());
        }
        assertEquals(7, MoLangEngine.eval(scope, "Texture.num.0").getAsNumber());
        assertEquals("Texture.num.0", MoLangEngine.eval(scope, "'Texture.num.0'").getAsString());
        assertDoesNotThrow(() -> MoLangParser.parse("texture.0"));
        assertThrows(ParseException.class, () -> MoLangParser.parse("t.a.0"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_NATIVE_RESOURCE_ALIASES", matches = ".+")
    void matchesNativeResourceAliasAdmission() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_NATIVE_RESOURCE_ALIASES")))).getAsJsonObject();
        for (final var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final String source = row.get("source").getAsString();
            if (row.get("accepted").getAsBoolean()) {
                assertDoesNotThrow(() -> MoLangParser.parse(source), source);
            } else {
                assertThrows(IOException.class, () -> MoLangParser.parse(source), source);
            }
        }
        assertFalse(fixture.getAsJsonArray("cases").isEmpty());
    }

    @Test
    void abortsUnsetTemporaryReadsWithoutUndoingEarlierWrites() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertEquals(0, group.eval("t.a=2;t.b=t.missing+1;t.a=9;return t.a;").getAsNumber());
        assertEquals(2, group.eval("t.a").getAsNumber());
        assertEquals(7, group.eval("t.b??7").getAsNumber());
        assertEquals(0, group.eval("return t.missing+(t.a=3);").getAsNumber());
        assertEquals(2, group.eval("t.a").getAsNumber());
        assertEquals(0, group.eval("return (t.a=3)+t.missing;").getAsNumber());
        assertEquals(3, group.eval("t.a").getAsNumber());
        assertEquals(0, group.eval("t.a=t.missing;return t.a;").getAsNumber());
        assertEquals(3, group.eval("t.a").getAsNumber());
        assertEquals(0, group.eval("t.missing?{t.a=9;};return t.a;").getAsNumber());
        assertEquals(3, group.eval("t.a").getAsNumber());
    }

    @Test
    void coalescesUndefinedValuesWhileRetainingZeroAndEmptyStrings() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertEquals(3, group.eval("(t.missing+1)??3").getAsNumber());
        assertEquals(0, group.eval("t.a=0;return t.a??3;").getAsNumber());
        assertEquals("", group.eval("t.label='';return t.label??'fallback';").getAsString());
        assertEquals(0, group.eval("return t.a??(t.a=9);").getAsNumber());
        assertEquals(0, group.eval("t.a").getAsNumber());
        assertEquals(4, group.eval("t.missing??t.other??4").getAsNumber());
        assertEquals(1, group.eval("t.b=(t.b??0)+1;return t.b;").getAsNumber());
        assertEquals(1, group.eval("t.b").getAsNumber());
        assertEquals(2, group.eval("1?{return 2;}??3;return 4;").getAsNumber());
    }

    @Test
    void skipsUndefinedReadsInInactiveLogicalBranches() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        assertEquals(0, group.eval("0&&t.missing").getAsNumber());
        assertEquals(1, group.eval("1||t.missing").getAsNumber());
        assertEquals(0, group.eval("t.missing||1").getAsNumber());
        assertEquals(0, group.eval("!t.missing").getAsNumber());
        assertEquals(0, group.eval("t.missing!=0").getAsNumber());
        assertEquals(0, group.eval("loop(t.missing,{t.a=3;});return 2;").getAsNumber());
        assertEquals(7, group.eval("t.a??7").getAsNumber());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_TEMPORARY_REFERENCE", matches = ".+")
    void matchesNativeTemporaryProgramResultsAndRetainedWrites() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_TEMPORARY_REFERENCE")))).getAsJsonObject();
        for (final var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final var expressions = row.getAsJsonObject("input").getAsJsonObject("direction").getAsJsonArray("custom_direction");
            for (final var sample : row.getAsJsonArray("samples")) {
                final Scope nativeScope = Scope.standard();
                final var variables = new MutableObjectBinding();
                nativeScope.set("variable", variables);
                nativeScope.set("v", variables);
                final var group = MoLangEngine.createEvaluation(nativeScope);
                final var input = row.getAsJsonObject("input");
                final var uv = input.getAsJsonObject("uv");
                // Native billboard sampling executes these programs before direction.
                for (final var fields : List.of(input.getAsJsonArray("size"), uv.getAsJsonArray("uv"), uv.getAsJsonArray("uv_size"))) {
                    for (final var field : fields) {
                        group.eval(field.getAsString());
                    }
                }
                final var expected = sample.getAsJsonObject().getAsJsonArray("direction");
                for (int axis = 0; axis < 3; axis++) {
                    assertEquals(expected.get(axis).getAsFloat(), group.eval(expressions.get(axis).getAsString()).getAsNumber(), expressions.toString());
                }
            }
        }
        assertFalse(fixture.getAsJsonArray("cases").isEmpty());
    }

    @Test
    void compilesValidatedSyntaxWithTheSameFaultAndJumpSemantics() throws Exception {
        final var group = MoLangEngine.createEvaluation(scope());
        final var syntax = MoLangParser.parse("t.a=2;1?{return (t.missing+1)??t.a;};t.a=9;return t.a;");
        assertEquals(2, group.eval(MoLangEngine.compile(syntax)).getAsNumber());
        assertEquals(2, group.eval("t.a").getAsNumber());
    }

    @Test
    void rejectsUnparenthesizedAssignmentChainsBeforeMutatingVariables() throws Exception {
        final Scope scope = scope();
        MoLangEngine.eval(scope, "v.a=7;v.b=9;");
        for (final String expression : List.of("v.a=v.b=3;return v.a;", "v.a=0;v.b=0;return (v.a=v.b=3)+1;", "v.a=v.b=0?2:3;return v.a+v.b-3;")) {
            assertThrows(ParseException.class, () -> MoLangEngine.eval(scope, expression));
        }
        assertEquals(7, MoLangEngine.eval(scope, "v.a").getAsNumber());
        assertEquals(9, MoLangEngine.eval(scope, "v.b").getAsNumber());
        assertDoesNotThrow(() -> MoLangEngine.parse("return v.a=(v.b=2);"));
    }

    @Test
    void sharesTemporaryValuesAcrossAnExplicitEvaluationGroup() throws Exception {
        final Scope scope = scope();
        final var evaluation = MoLangEngine.createEvaluation(scope);
        assertEquals(2, evaluation.eval("t.a=2;return t.a;").getAsNumber());
        assertEquals(3, evaluation.eval("temp.a=temp.a+1;return t.a;").getAsNumber());
        assertEquals("Top", evaluation.eval("t.label='Top';return t.label;").getAsString());
        assertTrue(evaluation.eval("temp.label=='Top'").getAsBoolean());
        assertEquals(3, evaluation.eval("1?{return t.a;};temp.a=99;return temp.a;").getAsNumber());
        assertEquals(3, evaluation.eval("t.a").getAsNumber());
        assertEquals(6, evaluation.eval(MoLangEngine.parse("this+t.a"), 3).getAsNumber());
        assertEquals(7, evaluation.eval(MoLangEngine.parse("this+t.a"), 4).getAsNumber());
        assertEquals(0, MoLangEngine.eval(scope, "t.a??0").getAsNumber());
        assertEquals(0, MoLangEngine.createEvaluation(scope).eval("temp.a??0").getAsNumber());
        assertNull(scope.getProperty("temp"));
        assertNull(scope.getProperty("this"));
    }

    @Test
    void keepsPersistentBindingsWhileIsolatingEvaluationGroups() throws Exception {
        final Scope scope = scope();
        final var first = MoLangEngine.createEvaluation(scope);
        final var second = MoLangEngine.createEvaluation(scope);
        first.eval("v.count=4;t.count=2;");
        assertEquals(4, second.eval("v.count").getAsNumber());
        assertEquals(0, second.eval("t.count??0").getAsNumber());
        second.eval("v.count=5;t.count=9;");
        assertEquals(5, first.eval("v.count").getAsNumber());
        assertEquals(2, first.eval("t.count").getAsNumber());
        assertEquals(9, second.eval("t.count").getAsNumber());
    }

    @Test
    void comparesEnumPropertiesWithoutNumericCoercion() throws Exception {
        final Scope scope = scope();
        final MutableObjectBinding queries = new MutableObjectBinding();
        MoLangEngine.bindPropertyQueries(queries, Map.of("example:part", "middle", "example:enabled", true));
        scope.set("query", queries);
        scope.set("q", queries);
        assertFalse(MoLangEngine.eval(scope, "q.property('example:part') == 'left'").getAsBoolean());
        assertTrue(MoLangEngine.eval(scope, "q.property('example:part') == 'middle' && q.property('example:enabled')").getAsBoolean());
        assertTrue(MoLangEngine.eval(scope, "q.property('example:part') != 'left'").getAsBoolean());
        assertFalse(MoLangEngine.eval(scope, "'Middle' == 'middle'").getAsBoolean());
        assertFalse(MoLangEngine.eval(scope, "'0' == 0").getAsBoolean());
        assertTrue(MoLangEngine.eval(scope, "1 == 1 && 1 != 2").getAsBoolean());
    }

    @Test
    void assignsConditionalResultsAfterLogicalExpressions() throws Exception {
        final Scope scope = scope();
        assertEquals(2D, MoLangEngine.eval(scope, "v.frames = 1 && 1 ? 2 : 1; return v.frames;").getAsNumber());
        assertEquals(1D, MoLangEngine.eval(scope, "v.frames = 1 && 0 ? 2 : 1; return v.frames;").getAsNumber());
        assertEquals(2D, MoLangEngine.eval(scope, "v.animated = 1 && 1; v.frames = v.animated ? 2 : 1; return v.frames;").getAsNumber());
        assertEquals(3D, MoLangEngine.eval(scope, "v.b = 0 ? 2 : 3; v.a = v.b; return v.a + v.b - 3;").getAsNumber());
        assertEquals(4D, MoLangEngine.eval(scope, "v.a = 0 ? 2 : 0 ? 3 : 4; return v.a;").getAsNumber());
    }

    @Test
    void preservesExplicitAssignmentConditionsAndNestedBoundaries() throws Exception {
        final Scope scope = scope();
        scope.set("first", (Function<Object>) (context, arguments) -> arguments.next().eval());
        assertEquals(2D, MoLangEngine.eval(scope, "return (v.a = 1) ? 2 : 3;").getAsNumber());
        assertEquals(1D, MoLangEngine.eval(scope, "v.a").getAsNumber());
        assertEquals(3D, MoLangEngine.eval(scope, "v.a = first((v.b = 0 ? 2 : 3), 1); return v.a;").getAsNumber());
        assertEquals(2D, MoLangEngine.eval(scope, "1 ? v.a = 2 : v.a = 3; return v.a;").getAsNumber());
        assertEquals("a=b?:c", MoLangEngine.eval(scope, "v.text = 'a=b?:c'; return v.text;").getAsString());
    }

    @Test
    void appliesUnaryOperatorsToQueryResultsAndArrayElements() throws Exception {
        final Scope scope = scope();
        final MutableObjectBinding queries = new MutableObjectBinding();
        MoLangEngine.bindPropertyQueries(queries, Map.of("example:enabled", false, "example:amount", 3));
        scope.set("query", queries);
        scope.set("q", queries);
        final MutableObjectBinding arrays = new MutableObjectBinding();
        arrays.set("values", Value.of(new double[]{2, 0}));
        scope.set("array", arrays);
        assertTrue(MoLangEngine.eval(scope, "!q.property('example:enabled')").getAsBoolean());
        assertFalse(MoLangEngine.eval(scope, "!q.has_property('example:enabled')").getAsBoolean());
        assertEquals(-3D, MoLangEngine.eval(scope, "-q.property('example:amount')").getAsNumber());
        assertFalse(MoLangEngine.eval(scope, "!-q.property('example:amount')").getAsBoolean());
        assertTrue(MoLangEngine.eval(scope, "!array.values[1]").getAsBoolean());
    }

    @Test
    void roundsEachArithmeticOperationAndAssignedValueToFloat() throws Exception {
        final Scope scope = scope();
        assertEquals(0F, MoLangEngine.eval(scope, "16777216 + 1 - 16777216").getAsNumber());
        assertTrue(MoLangEngine.eval(scope, "(0.1 + 0.2) == 0.3").getAsBoolean());
        assertTrue(MoLangEngine.eval(scope, "16777217 == 16777216").getAsBoolean());
        assertEquals(0F, MoLangEngine.eval(scope, "v.number = 16777216; v.number = v.number + 1; return v.number - 16777216;").getAsNumber());
        final MutableObjectBinding queries = new MutableObjectBinding();
        MoLangEngine.bindPropertyQueries(queries, Map.of("example:amount", 16777217));
        scope.set("q", queries);
        assertEquals(0F, MoLangEngine.eval(scope, "q.property('example:amount') - 16777216").getAsNumber());
    }

    @Test
    void sharesStatementAdmissionDecimalFractionsAndReaderParsing() throws Exception {
        final Scope scope = scope();
        MoLangEngine.eval(scope, "v.a=7;");
        for (final String expression : List.of(";", " ;2", "1;2", "v.a=2", "(v.a=2)?1:0")) {
            assertThrows(ParseException.class, () -> MoLangEngine.eval(scope, expression));
        }
        assertEquals(7F, MoLangEngine.eval(scope, "v.a").getAsNumber());
        assertThrows(ParseException.class, () -> MoLangEngine.parse("\0viabedrock_loop(1,2)"));
        assertEquals(.75F, MoLangEngine.eval(scope, ".5+.25F").getAsNumber());
        assertEquals(-.5F, MoLangEngine.eval(scope, "-.5").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "1.").getAsNumber());
        assertEquals("a=b;c", MoLangEngine.eval(scope, "'a=b;c'").getAsString());
        assertEquals(2F, MoLangEngine.eval(scope, MoLangEngine.parse(new StringReader("v.a=2;return v.a; \n\t"))).getAsNumber());
        assertThrowsExactly(IOException.class, () -> MoLangParser.parse("(".repeat(4096) + "1" + ")".repeat(4096)));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_STATEMENT_REFERENCE", matches = ".+")
    void matchesNativeStatementAdmissionAndQuotedTokens() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_STATEMENT_REFERENCE")))).getAsJsonObject();
        for (final var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final String expression = row.getAsJsonObject("input").getAsJsonObject("direction").getAsJsonArray("custom_direction").get(1).getAsString();
            final boolean rejected = row.getAsJsonArray("rejected").get(0).getAsInt() != 0;
            if (rejected) {
                assertThrows(ParseException.class, () -> MoLangEngine.parse(expression), expression);
            } else {
                assertDoesNotThrow(() -> MoLangEngine.parse(expression), expression);
            }
        }
        assertFalse(fixture.getAsJsonArray("cases").isEmpty());
    }

    @Test
    void returnsZeroForStatementsAndPreservesExplicitScopeReturns() throws Exception {
        final Scope scope = scope();
        assertEquals(0F, MoLangEngine.eval(scope, "v.a=7;v.a+1;").getAsNumber());
        assertEquals(7F, MoLangEngine.eval(scope, "v.a").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "1?2:3;").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "1?2:3").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "return 2").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "1?{return 2;};").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "0?{return 2;};").getAsNumber());
        assertThrows(ParseException.class, () -> MoLangEngine.parse("return 2;3;"));
        assertThrows(ParseException.class, () -> MoLangEngine.parse("1?return 2:3;"));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_EVALUATION_REFERENCE", matches = ".+")
    void matchesNativeConstantStatementResults() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_EVALUATION_REFERENCE")))).getAsJsonObject();
        for (final var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final String expression = row.getAsJsonObject("input").getAsJsonObject("direction").getAsJsonArray("custom_direction").get(1).getAsString();
            if (row.getAsJsonArray("rejected").get(0).getAsInt() != 0) {
                assertThrows(ParseException.class, () -> MoLangEngine.parse(expression), expression);
            } else {
                for (final var sample : row.getAsJsonArray("samples")) {
                    final float expected = sample.getAsJsonObject().getAsJsonArray("direction").get(1).getAsFloat();
                    assertEquals(expected, MoLangEngine.eval(scope(), expression).getAsNumber(), expression);
                }
            }
        }
        assertFalse(fixture.getAsJsonArray("cases").isEmpty());
    }

    @Test
    void unwindsNestedReturnsBeforeLaterMutations() throws Exception {
        final Scope scope = scope();
        assertEquals(2F, MoLangEngine.eval(scope, "v.a=0;1?{1?{return 2;};v.a=1;};v.a=2;return 3;").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "v.a").getAsNumber());
        assertEquals(4F, MoLangEngine.eval(scope, "loop(3,{1?{return 4;};v.a=1;});v.a=2;return 3;").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "v.a").getAsNumber());
    }

    @Test
    void countsFloatLoopRemaindersAndTargetsTheNearestLoop() throws Exception {
        final Scope scope = scope();
        assertEquals(1F, MoLangEngine.eval(scope, "v.n=0;loop(.5,{v.n=v.n+1;});return v.n;").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "v.n=0;loop(1.5,{v.n=v.n+1;});return v.n;").getAsNumber());
        assertEquals(1025F, MoLangEngine.eval(scope, "v.n=0;loop(1025,{v.n=v.n+1;});return v.n;").getAsNumber());
        assertEquals(3F, MoLangEngine.eval(scope, "v.n=0;loop(3,{loop(3,{v.n=v.n+1;break;});});return v.n;").getAsNumber());
        assertEquals(3F, MoLangEngine.eval(scope, "v.n=0;loop(3,{v.n=v.n+1;1?{continue;};v.n=v.n+100;});return v.n;").getAsNumber());
    }

    @Test
    void sharesTheHostBudgetAcrossLoopsAndPreservesCompletedMutations() throws Exception {
        final Scope scope = scope();
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(0F, MoLangEngine.eval(scope, "v.n=0;loop(10000,{v.n=v.n+1;});loop(10000,{v.n=v.n+1;});return v.n;").getAsNumber());
            assertEquals(16384F, MoLangEngine.eval(scope, "v.n").getAsNumber());
            assertEquals(0F, MoLangEngine.eval(scope, "loop(1000000,{continue;});return 3;").getAsNumber());
        });
    }

    @Test
    void iteratesArraysWithNestedReturnsAndJumps() throws Exception {
        final Scope scope = scope();
        final MutableObjectBinding arrays = new MutableObjectBinding();
        arrays.set("values", Value.of(new double[]{1, 2, 3}));
        scope.set("array", arrays);
        assertEquals(6F, MoLangEngine.eval(scope, "v.sum=0;for_each(v.item,array.values,{v.sum=v.sum+v.item;});return v.sum;").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "for_each(v.item,array.values,{v.item==2?{return v.item;};});return 4;").getAsNumber());
        assertEquals(4F, MoLangEngine.eval(scope, "v.sum=0;for_each(v.item,array.values,{v.item==2?{continue;};v.sum=v.sum+v.item;v.item==3?{break;};});return v.sum;").getAsNumber());
    }

    @Test
    void reusedProgramsKeepVariablesInTheirCallerAndResetTemporaryState() throws Exception {
        final var expressions = new MoLangEngine.CompiledExpressions();
        final Scope first = scope();
        final Scope second = scope();
        final String source = "v.n=(v.n??0)+1;t.n=(t.n??0)+1;return v.n+t.n;";
        assertEquals(2F, expressions.eval(first, source).getAsNumber());
        assertEquals(3F, expressions.eval(first, source).getAsNumber());
        assertEquals(2F, expressions.eval(second, source).getAsNumber());
        assertEquals(4F, expressions.eval(first, source).getAsNumber());
        assertEquals(0F, expressions.eval(first, "t.n??0").getAsNumber());
    }

    private static Scope scope() {
        final Scope scope = Scope.create();
        final MutableObjectBinding variables = new MutableObjectBinding();
        scope.set("variable", variables);
        scope.set("v", variables);
        return scope;
    }

}
