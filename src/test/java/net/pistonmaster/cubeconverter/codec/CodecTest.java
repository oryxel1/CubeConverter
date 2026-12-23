package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.animation.AnimationEvents;
import net.pistonmaster.cubeconverter.animation.BoneTrackReader;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.particle.ParticleComponents;
import net.pistonmaster.cubeconverter.resource.ClientItem;
import net.pistonmaster.cubeconverter.resource.PackManifest;
import net.pistonmaster.cubeconverter.resource.PackManifestReader;
import net.pistonmaster.cubeconverter.resource.ResourceLibrary;
import net.pistonmaster.cubeconverter.resource.SoundDefinition;
import net.pistonmaster.cubeconverter.resource.TextureAtlas;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;
import static org.junit.jupiter.api.Assertions.*;

class CodecTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    @Test void reportsBothInvalidCollectionsAtTheirOriginalPaths() {
        var document = json("""
                {"names":["a","A"],"sizes":[2,-1]}
                """);
        var names = STRING.distinctBy(String::toLowerCase).required("names").tryDecode(document);
        var sizes = INT.positive().list().required("sizes").tryDecode(document);
        var result = names.combine(sizes, (keys, values) -> Map.entry(keys, values));
        assertNull(result.value());
        assertEquals(List.of("$.names[1]", "$.sizes[1]"), result.errors().stream().map(Diagnostic::path).toList());
    }

    @Test void adaptsDifferentReaderAndWriterTypesInBothDirections() {
        Codec<ByteBuffer, StringBuilder, Integer> number = Codec.of(StringBuilder::append, ByteBuffer::getInt);
        var hex = number.xmap(Integer::toHexString, value -> Integer.parseInt(value, 16));
        assertEquals("ff", hex.decode(ByteBuffer.wrap(new byte[]{0, 0, 0, -1})));
        var output = new StringBuilder();
        hex.encode(output, "ff");
        assertEquals("255", output.toString());
    }

    @Test void omitsDefaultFieldsAndRejectsExplicitNullInsteadOfReplacingIt() {
        var modifiers = ClientItem.USE_MODIFIERS.decode(json("{\"use_duration\":4}"));
        assertEquals(new ClientItem.UseModifiers(1, true, 4F), modifiers);
        assertEquals(json("{\"use_duration\":4}"), ClientItem.USE_MODIFIERS.encode(modifiers));
        assertThrows(CodecException.class, () -> ClientItem.USE_MODIFIERS.decode(json("{\"emit_vibrations\":null}")));
        assertTrue(BOOLEAN.optional().decode(JsonNull.INSTANCE).isEmpty());
    }

    @Test void includesPackPathAndNestedFieldInFailures() {
        var pack = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var document = json("""
                {"minecraft:item":{"description":{"identifier":"demo:tool"},"components":{
                    "minecraft:cooldown":{"category":"tools","duration":false}}}}
                """);
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(pack, Map.of("items/tool.json", document))));
        var error = assertThrows(CodecException.class, () -> library.get(ResourceLibrary.ITEMS, "demo:tool"));
        assertEquals("items/tool.json.minecraft:item.components.minecraft:cooldown.duration: Expected number, found false",
                error.getMessage());
    }

    @Test void reportsWhichParticleEventFailedAndPreservesUnknownComponents() {
        var data = json("""
                {"extension":{"opaque":1},"minecraft:particle_motion_collision":{
                  "events":[{"event":"bounce"},{"min_speed":3}]}}
                """);
        var components = new ParticleComponents(data);
        var failure = assertThrows(CodecException.class, () -> components.get(ParticleComponents.COLLISION));
        assertTrue(failure.getMessage().contains("minecraft:particle_motion_collision.events[1].event"));
        assertEquals(json("{\"opaque\":1}"), data.get("extension"));
    }

    @Test void defaultVectorsAreIndependentAndPivotsSurviveBedrockRoundTrips() {
        var first = ItemDisplayTransform.parse(new JsonObject());
        first.rotation().setX(45);
        assertEquals(0, first.translation().getX());
        assertEquals(0, ItemDisplayTransform.parse(new JsonObject()).rotation().getX());
        first.scalePivot().setZ(2);
        var encoded = first.toBedrock();
        assertFalse(encoded.has("fit_to_frame"));
        assertEquals(2, ItemDisplayTransform.parse(encoded).scalePivot().getZ());
        first.scale().setY(Float.NaN);
        var error = assertThrows(CodecException.class, first::toBedrock);
        assertTrue(error.getMessage().contains("$.scale[1]"));
    }

    @Test void preservesNumericScriptsAndConstantsInTheSameTuple() {
        var array = JsonParser.parseString("[1,\"1\",\"query.age\"]");
        var components = BoneTrackReader.COMPONENTS.decode(array);
        assertEquals(new Expression.Constant(1), components.x());
        assertEquals(new Expression.Script("1"), components.y());
        assertEquals(array, BoneTrackReader.COMPONENTS.encode(components));
        assertThrows(CodecException.class, () -> BoneTrackReader.COMPONENTS.decode(JsonParser.parseString("[1,2]")));
    }

    @Test void keepsTheChannelAndTimestampInKeyframeErrors() {
        var track = json("""
                {"rotation":{"0.5":{"pre":[0,0,0],"post":[0,false,2]}}}
                """);
        var error = assertThrows(CodecException.class, () ->
                BoneTrackReader.decoder(10, 1).decode(track, "walk.animation.json"));
        assertTrue(error.getMessage().contains("walk.animation.json.rotation.0.5.post[1]"));
    }

    private record Node(String name, List<Node> children) {
        static final JsonCodec<Node> CODEC = JsonCodec.object(
                field("name", STRING, Node::name),
                field("children", JsonCodec.lazy(() -> Node.CODEC).list(), Node::children).defaulted(List.of()),
                Node::new);
    }

    @Test void recursivelyEditsNestedValuesWithoutMutatingTheSource() {
        var original = json("""
                {"roots":{"tree":{"name":"root","children":[{"name":"leaf"}]}},"extension":{"a":1},"count":2}
                """);
        var codec = Node.CODEC.map();
        var roots = codec.decode(original.get("roots"));
        assertEquals("leaf", roots.get("tree").children().get(0).name());
        var edited = JsonOutput.edit(original).put("roots", codec, roots)
                .putIfNonDefault("count", INT, 0, 0).build();
        assertEquals(original.get("roots"), edited.get("roots"));
        assertFalse(edited.has("count"));
        edited.getAsJsonObject("extension").addProperty("a", 9);
        assertEquals(1, original.getAsJsonObject("extension").get("a").getAsInt());
        assertTrue(original.has("count"));
    }

    @Test void textureSelectionSkipsZeroWeightsAndDrawsOnlyForPlayableVariants() {
        var tile = TextureAtlas.readTile(json("""
                {"textures":[{"variations":[{"path":"unused","weight":0},{"path":"a","weight":2},{"path":"b","weight":1}]}]}
                """));
        assertEquals("a", tile.select(0, bound -> 0).path());
        assertEquals("b", tile.select(0, bound -> bound - 1).path());
        assertNull(tile.select(1, bound -> fail()));
    }

    @Test void reportsTheOriginalIndexWhenSkippingScriptDependencies() {
        var document = json("""
                {"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":"1"},
                 "dependencies":[{"module_name":"script"},{"uuid":"bad","version":"2"}]}
                """);
        var failure = assertThrows(CodecException.class, () -> PackManifestReader.GRAPH.decode(document, "manifest.json"));
        assertTrue(failure.getMessage().contains("manifest.json.dependencies[1].uuid"));
    }

    @Test void retainsDistinctKeySpellingsUntilTheControllerChecksForDuplicateTimes() {
        var source = json("""
                {"states":{"idle":{"variables":{"speed":{"remap_curve":{"1":0,"1.0":1}}}}}}
                """);
        var failure = assertThrows(CodecException.class, () -> AnimationController.decoder(2, 4).decode(source));
        assertTrue(failure.getMessage().contains("$.states.idle.variables.speed"));
    }

    @Test void reportsTheSampleKeyWhenAnObjectContainsAnInvalidWeight() {
        var source = json("""
                {"sounds":{"first":"step","next":{"name":"step","weight":1e20}}}
                """);
        var failure = assertThrows(CodecException.class, () -> SoundDefinition.DECODER.decode(source, "walk"));
        assertTrue(failure.getMessage().contains("walk.sounds.next.weight"));
    }

    @Test void rejectsUnknownTagsAtTheDiscriminatorWithoutReadingThePayload() {
        JsonDecoder<String> action = JsonDecoder.dispatch("kind", Map.of("play", in -> in.get("name", STRING)));
        var failure = assertThrows(CodecException.class, () -> action.list().decode(JsonParser.parseString("""
                [{"kind":"play","name":"bell"},{"kind":"unknown"}]
                """)));
        assertTrue(failure.getMessage().contains("$[1].kind"));
    }

    @Test void replacingOwnedFieldsDropsOmittedDefaultsAndKeepsDetachedExtensions() {
        var source = json("""
                {"name":"old","children":[{"name":"leaf"}],"extra":{"flag":true}}
                """);
        var codec = Node.CODEC.preserving("name", "children");
        var saved = codec.decode(source);
        source.getAsJsonObject("extra").remove("flag");
        var edited = codec.encode(saved.withValue(new Node("new", List.of()))).getAsJsonObject();
        assertFalse(edited.has("children"));
        assertTrue(edited.getAsJsonObject("extra").get("flag").getAsBoolean());
        edited.remove("extra");
        assertTrue(codec.encode(saved).getAsJsonObject().has("extra"));
        assertEquals("old", saved.value().name());
    }

    @Test void skippedModelShapesDoNotShiftTransformDiagnostics() {
        var document = json("""
                {"minecraft:geometry":[false,{"description":{"identifier":"geometry.bad"},
                  "item_display_transforms":{"gui":{"scale":[1,2]}}}]}
                """);
        var error = assertThrows(CodecException.class, () -> BedrockGeometryParser.parse(document));
        assertEquals("$.minecraft:geometry[1].item_display_transforms.gui.scale", error.diagnostic().path());
    }

    @Test
    void inlineFragmentsShareTheParentPathAndOmitDefaults() {
        record Size(int width, int height) {}
        record Image(String name, Size size) {}
        var size = JsonCodec.object(INT.fieldOf("width", Size::width),
                INT.fieldOf("height", Size::height).defaulted(1), Size::new);
        var image = JsonCodec.object(STRING.fieldOf("name", Image::name),
                JsonField.inline(size, Image::size), Image::new);
        var input = json("""
                {"name":"layer","width":4}
                """);
        assertEquals(input, image.encode(image.decode(input)));
        input.addProperty("height", "bad");
        assertEquals("$.height", assertThrows(CodecException.class, () -> image.decode(input)).diagnostic().path());
    }

    @Test
    void eventGroupsShareOneBudgetAndKeepEqualTimeOrder() {
        var input = json("""
                {"timeline":{"2":"end","1.0":["a","b"],"1":"c"}}
                """);
        var events = AnimationEvents.read(input, false, 4, 2);
        assertEquals(List.of("a", "b", "c", "end"), events.scripts().stream().map(AnimationEvents.Script::source).toList());
        assertThrows(CodecException.class, () -> AnimationEvents.read(input, false, 3, 2));
        assertThrows(CodecException.class, () -> AnimationEvents.read(input, false, 4, 1));
    }

    @Test
    void switchingTaggedVariantsRetiresOldAliasesAndKeepsExtensions() {
        record Action(String type, String value) {}
        var sound = JsonCodec.object(STRING.fieldOf("sound", Action::value).aliases("old_sound"),
                name -> new Action("play", name));
        var log = JsonCodec.object(STRING.fieldOf("message", Action::value), text -> new Action("log", text));
        var action = JsonCodec.dispatchedBy("type", Action::type, Map.of("play", sound, "log", log)).preservingUnknown();
        var original = json("""
                {"type":"play","old_sound":"pop","custom":{"color":12}}
                """);
        var saved = action.decode(original);
        assertEquals(original, action.encode(saved));
        assertEquals(json("""
                {"type":"log","message":"done","custom":{"color":12}}
                """), action.encode(saved.withValue(new Action("log", "done"))));
    }

    @Test
    void indexedDocumentsKeepSourcePathsForDuplicateAndInvalidValues() {
        var input = JsonParser.parseString("""
                [{"id":"a","value":2},{"id":"a","value":4}]
                """);
        var id = STRING.required("id");
        var unique = INPUT.keyedBy(id::decode, JsonDecoder.Duplicate.REJECT);
        assertEquals("$[1]", assertThrows(CodecException.class, () -> unique.decode(input)).diagnostic().path());
        var mapped = INT.mapValues((key, value) -> Integer.parseInt(key) * value);
        assertEquals("$.bad", assertThrows(CodecException.class, () -> mapped.decode(json("""
                {"bad":2}
                """))).diagnostic().path());
    }
}
