package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData.Scripts.Scale;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;
import net.pistonmaster.cubeconverter.resource.BlockEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static org.junit.jupiter.api.Assertions.*;

class ValidationTest {
    @Test void checksSizesBeforeReadingAnElementAndBeforeWriting() {
        JsonDecoder<Integer> never = in -> fail("Oversized input reached the element decoder");
        assertThrows(CodecException.class, () -> never.list(0, 1).decode(JsonParser.parseString("[1,2]")));
        assertThrows(CodecException.class, () -> never.members(1, 1).decode(JsonParser.parseString("{\"a\":1,\"b\":2}")));
        assertThrows(CodecException.class, () -> INT.listOfSize(2).encode(List.of(1)));
        assertThrows(CodecException.class, () -> STRING.map(1, 2).encode(Map.of()));
        assertEquals(255, INT.range(0, 255).decode(new JsonPrimitive(255)));
        assertThrows(CodecException.class, () -> FLOAT.positive().encode(0F));
        assertEquals(.5F, FLOAT.clamped(0F, .5F).encode(2F).getAsFloat());
        assertThrows(CodecException.class, () -> FLOAT.clamped(0F, .5F).encode(Float.NaN));
    }

    @Test void keepsGoodBlocksAndReportsEveryRejectedEntryOnlyWhenRecoveryIsRequested() {
        var input = JsonParser.parseString("""
                {"format_version":"1.0","broken":false,"valid":{"textures":"stone"},
                 "bad":{"ambient_occlusion_exponent":"NaN"}}
                """);
        var result = BlockEntry.RECOVERING_DOCUMENT.tryDecode(input, "pack/blocks.json", DecodeContext.DEFAULT);
        assertEquals(Set.of("valid"), result.value().keySet());
        assertEquals(List.of("pack/blocks.json.broken", "pack/blocks.json.bad.ambient_occlusion_exponent"),
                result.errors().stream().map(Diagnostic::path).toList());
        assertThrows(IllegalArgumentException.class, result::getOrThrow);
        assertThrows(CodecException.class, () -> BlockEntry.DOCUMENT.decode(input));
    }

    @Test void canonicalScaleWinsOverAnAliasAndWritesOnlyTheCanonicalName() {
        var scale = Scale.CODEC.decode(JsonParser.parseString("""
                {"scalex":"old","scaleX":"new","scaley":2}
                """));
        assertEquals(JsonParser.parseString("{\"scaleX\":\"new\",\"scaleY\":\"2\"}"), Scale.CODEC.encode(scale));
    }

    @Test void distinguishesAbsentNullAndMalformedOptionalFields() {
        record Data(Integer count) {}
        var codec = JsonCodec.object(INT.positive().fieldOf("count", Data::count).defaulted(1).lenient(), Data::new);
        assertTrue(codec.tryDecode(JsonParser.parseString("{}")).diagnostics().isEmpty());
        var result = codec.tryDecode(JsonParser.parseString("{\"count\":0}"));
        assertEquals(new Data(1), result.getOrThrow());
        assertEquals(Diagnostic.Severity.WARNING, result.diagnostics().get(0).severity());
        assertEquals("$.count", result.diagnostics().get(0).path());
        assertNull(INT.nullable().decode(JsonNull.INSTANCE));
        assertEquals(JsonNull.INSTANCE, INT.nullable().encode(null));
        assertThrows(CodecException.class, () -> INT.withDefault(1).decode(JsonNull.INSTANCE));
    }

    @Test void resolvesKeyCollisionsBeforeLosingTheOriginalSpelling() {
        var source = JsonParser.parseString("{\"2\":1,\"1\":2,\"1.0\":3}");
        var failure = assertThrows(CodecException.class, () -> INT.mapKeys(BedrockCodecs.TIME).decode(source));
        assertEquals("$.1.0", failure.diagnostic().path());
        var first = INT.mapKeys(BedrockCodecs.TIME, JsonDecoder.Duplicate.FIRST).decode(source);
        var last = INT.sortedKeys(BedrockCodecs.TIME, JsonDecoder.Duplicate.LAST).decode(source);
        assertEquals(List.of(1, 2), List.copyOf(first.values()));
        assertEquals(List.of(3, 1), List.copyOf(last.values()));
        assertEquals(last, INT.mapKeys(BedrockCodecs.TIME).decode(INT.mapKeys(BedrockCodecs.TIME).encode(last)));
    }

    @Test void appliesTheClosestSchemaToNestedFieldsAndForwardsWarnings() {
        var version = BedrockCodecs.FORMAT_VERSION.decode(JsonParser.parseString("[1,10,1]"));
        var issues = new ArrayList<Diagnostic>();
        var context = new DecodeContext(version, issues::add);
        JsonDecoder<String> schema = JsonDecoder.versioned(Map.of(
                FormatVersion.parse("1.9.0"), in -> "old",
                FormatVersion.parse("1.10.0"), in -> {
                    in.warnUnknown(Set.of("name"));
                    return in.get("name", STRING);
                },
                FormatVersion.parse("1.11.0"), in -> "future"));
        var result = schema.list().tryDecode(JsonParser.parseString("[{\"name\":\"current\",\"x\":1}]"), "pack", context);
        assertEquals(List.of("current"), result.getOrThrow());
        assertEquals("pack[0].x", issues.get(0).path());
        assertEquals(issues, result.diagnostics());
        assertThrows(CodecException.class, () -> schema.decode(JsonNull.INSTANCE));
    }

    @Test void failedConversionsIdentifyTheFieldOnBothReadAndWrite() {
        var port = INT.<String>flatXmap(value -> value > 0 ? DecodeResult.success(value.toString()) : DecodeResult.error("positive"),
                value -> value.equals("auto") ? DecodeResult.error("not concrete") : DecodeResult.success(Integer.parseInt(value)));
        assertEquals("$[0]", port.list().tryDecode(JsonParser.parseString("[0]")).errors().get(0).path());
        var error = assertThrows(CodecException.class, () -> port.list().encode(List.of("auto")));
        assertEquals("$[0]", error.diagnostic().path());
    }

    @Test void preservesSourcePathsAcrossAnimationBudgetsAndNestedExpressions() {
        var clip = AnimationClip.decoder(new AnimationClip.Limits(1, 2, 1, 10));
        var input = JsonParser.parseString("{\"bones\":{\"body\":{\"position\":{\"1\":[0,false,0]}}}}");
        assertEquals("walk.bones.body.position.1[1]", clip.tryDecode(input, "walk", DecodeContext.DEFAULT).errors().get(0).path());
        assertThrows(CodecException.class, () -> clip.decode(JsonParser.parseString("{\"bones\":{\"a\":{},\"b\":{}}}")));
    }

    @Test void readsPackedAndNormalizedColorsAndPreservesPackKeyCase() {
        var color = BedrockCodecs.COLOR.decode(new JsonPrimitive("#0080ff"));
        assertEquals(0x0080ff, color.rgb());
        assertEquals(color, BedrockCodecs.COLOR.decode(BedrockCodecs.COLOR.encode(color)));
        assertThrows(CodecException.class, () -> BedrockCodecs.COLOR.decode(JsonParser.parseString("[0,2,0]")));
        assertEquals("minecraft:Stone", BedrockCodecs.IDENTIFIER.decode(new JsonPrimitive("Stone")).toString());
        assertEquals("textures/Stone", BedrockCodecs.RESOURCE_PATH.decode(new JsonPrimitive("textures\\/Stone")).value());
    }
}
