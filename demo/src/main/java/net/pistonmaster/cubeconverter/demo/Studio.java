package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.MoLangParser;
import net.pistonmaster.cubeconverter.molang.parser.ast.AccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ArrayAccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.BinaryExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.CallExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.ExecutionScopeExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.parser.ast.TernaryConditionalExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.UnaryExpression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.resource.LanguageTable;
import net.pistonmaster.cubeconverter.resource.PackFiles;
import net.pistonmaster.cubeconverter.resource.PackResources;
import net.pistonmaster.cubeconverter.resource.SkinPack;
import net.pistonmaster.cubeconverter.resource.TextureAtlas;
import net.pistonmaster.cubeconverter.resource.WaveSound;
import net.pistonmaster.cubeconverter.ui.UiBindings;
import net.pistonmaster.cubeconverter.ui.UiDefinitions;
import net.pistonmaster.cubeconverter.ui.UiExpressions;
import org.teavm.jso.JSExport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/** Browser adapters. Images and audio stay in the browser, only their paths enter the index. */
public final class Studio {
    private Studio() {}

    // TeaVM has no navigable map wrappers. Curve maps stay private to the read-only inspector.
    public static <K, V> NavigableMap<K, V> emptyNavigableMap() { return new TreeMap<>(); }
    public static <K, V> NavigableMap<K, V> unmodifiableNavigableMap(NavigableMap<K, V> keys) { return keys; }

    @JSExport
    public static String inspect(String input, String version) {
        var layers = new ArrayList<PackResources.Layer>();
        var locales = new ArrayList<>(List.of("en_US"));
        var result = new JsonObject();
        var problems = new JsonArray();
        result.add("problems", problems);
        for (var layer : JsonParser.parseString(input).getAsJsonArray()) {
            var object = layer.getAsJsonObject();
            var entries = new LinkedHashMap<String, byte[]>();
            for (var file : object.getAsJsonObject("files").entrySet()) {
                String path = file.getKey();
                entries.put(path, file.getValue().getAsString().getBytes(StandardCharsets.UTF_8));
                if (path.startsWith("texts/") && path.endsWith(".lang")) {
                    String locale = path.substring(6, path.length() - 5);
                    if (!locales.contains(locale)) locales.add(locale);
                }
            }
            layers.add(new PackResources.Layer(object.get("name").getAsString(), PackFiles.of(entries)));
        }
        var resources = new PackResources(layers, version, p ->
                problems.add(p.pack() + " / " + p.path() + " · " + p.cause().getMessage()));
        var languages = new JsonObject();
        for (var locale : locales) {
            var entries = resources.translations(locale);
            if (!entries.isEmpty()) languages.add(locale, JsonCodecs.STRING.map().encode(entries));
        }
        result.add("languages", languages);
        var tiles = new JsonObject();
        var terrain = resources.terrainTextures();
        for (var name : terrain.names()) terrain.find(name).ifPresent(entry ->
                tiles.add("Terrain / " + name, tile(entry.value(), entry.source().layer().name())));
        resources.itemTextures().forEach((name, tile) -> tiles.add("Items / " + name, tile(tile, null)));
        result.add("tiles", tiles);
        var items = new JsonObject();
        resources.items().forEach((id, item) -> items.add(id, JsonCodecs.STRING.map().encode(item.icons())));
        result.add("items", items);
        var sounds = new JsonObject();
        resources.sounds().definitions().forEach((name, definition) -> {
            var samples = new JsonArray();
            try {
                for (var sample : definition.samples(4096)) {
                    var value = new JsonObject();
                    value.addProperty("name", sample.name());
                    value.addProperty("volume", sample.volume());
                    value.addProperty("pitch", sample.pitch());
                    value.addProperty("weight", sample.weight());
                    samples.add(value);
                }
                sounds.add(name, samples);
            } catch (RuntimeException error) {
                problems.add(name + " · " + error.getMessage());
            }
        });
        result.add("sounds", sounds);
        var flips = new JsonArray();
        resources.flipbooks().values().forEach(book -> {
            var value = new JsonObject();
            value.addProperty("tile", book.tile());
            value.addProperty("path", book.path());
            value.addProperty("ticks", book.ticks());
            value.addProperty("count", book.count());
            value.addProperty("blend", book.blend());
            var frames = new JsonArray();
            book.frames().forEach(frames::add);
            value.add("frames", frames);
            flips.add(value);
        });
        result.add("flips", flips);
        var environments = new JsonObject();
        resources.biomes().forEach((id, biome) -> {
            var value = new JsonObject();
            var environment = resources.environment(biome);
            if (environment.lighting() != null && environment.lighting().sun() != null) {
                var sun = environment.lighting().sun().illuminance();
                if (sun != null) {
                    var curve = new JsonObject();
                    if (sun.constant() != null) curve.addProperty("0", sun.constant());
                    sun.keys().forEach((time, level) -> curve.addProperty(time.toString(), level));
                    value.add("sunIlluminance", curve);
                }
            }
            value.addProperty("sky", biome.skyColor());
            value.addProperty("water", biome.waterColor());
            value.addProperty("fog", biome.fogIdentifier());
            value.addProperty("atmosphere", biome.atmosphereIdentifier());
            value.addProperty("lighting", biome.lightingIdentifier());
            value.addProperty("waterSettings", biome.waterIdentifier());
            value.addProperty("grading", biome.colorGradingIdentifier());
            environments.add(id, value);
        });
        result.add("biomes", environments);
        var music = new JsonObject();
        resources.musicDefinitions().names().forEach(name -> resources.musicDefinitions().find(name).ifPresent(entry -> {
            var value = new JsonObject();
            value.addProperty("event", entry.value().eventName());
            value.addProperty("minDelay", entry.value().minDelay());
            value.addProperty("maxDelay", entry.value().maxDelay());
            music.add(name, value);
        }));
        result.add("music", music);
        var entities = new JsonObject();
        resources.entities().keySet().forEach(id -> entities.add(id, resources.entityDescription(id)));
        result.add("entities", entities);
        var sets = resources.textureSets();
        sets.names().forEach(sets::find);
        var particles = resources.particleDefinitions();
        particles.names().forEach(particles::find);
        resources.fogs();
        resources.attachables();
        resources.renderControllers();
        var animations = resources.animations();
        animations.clips().names().forEach(animations.clips()::find);
        animations.controllers().names().forEach(animations.controllers()::find);
        resources.blocks();
        return result.toString();
    }

    private static JsonObject tile(TextureAtlas.Tile tile, String layer) {
        var result = new JsonObject();
        result.addProperty("layer", layer);
        var variants = new JsonArray();
        for (var group : tile.variants()) {
            var choices = new JsonArray();
            for (var choice : group) {
                var value = new JsonObject();
                value.addProperty("path", choice.texture().value());
                value.addProperty("weight", choice.weight());
                choices.add(value);
            }
            variants.add(choices);
        }
        result.add("variants", variants);
        return result;
    }

    @JSExport
    public static String wave(byte[] bytes) throws IOException {
        var info = WaveSound.metadata(bytes);
        var value = new JsonObject();
        value.addProperty("bits", info.bits());
        value.addProperty("rate", info.sampleRate());
        value.addProperty("channels", info.channels());
        value.addProperty("frames", info.frames());
        return value.toString();
    }

    @JSExport
    public static String translate(String table, String key, String arguments) {
        return new LanguageTable(JsonCodecs.STRING.map().decode(JsonParser.parseString(table)))
                .translate(key, JsonCodecs.TEXT.list().decode(JsonParser.parseString(arguments)));
    }

    @JSExport
    public static String skins(String document, String translations) {
        var pack = SkinPack.read(JsonParser.parseString(document).getAsJsonObject(),
                JsonCodecs.STRING.map().decode(JsonParser.parseString(translations)));
        var result = new JsonArray();
        for (var skin : pack.skins()) {
            var data = skin.source().deepCopy();
            data.addProperty("name", skin.name());
            result.add(data);
        }
        return result.toString();
    }

    @JSExport
    public static String ui(String input, String name, String bindings, String expression) {
        var definitions = new UiDefinitions();
        for (var file : JsonParser.parseString(input).getAsJsonArray()) {
            var doc = file.getAsJsonObject();
            definitions.add(doc.get("path").getAsString(), doc.getAsJsonObject("value"));
        }
        var result = new JsonObject();
        var keys = new JsonArray();
        definitions.definitions().keySet().forEach(keys::add);
        result.add("keys", keys);
        var values = new LinkedHashMap<>(definitions.globals());
        values.putAll(JsonParser.parseString(bindings).getAsJsonObject().asMap());
        if (!name.isEmpty()) {
            var control = definitions.templates().resolve(name);
            if (control != null) {
                var engine = new UiBindings();
                result.add("template", control);
                result.add("control", resolve(engine, control, values, 0));
            }
        }
        if (!expression.isBlank()) result.add("expression", UiExpressions.evaluate(expression, values));
        return result.toString();
    }

    private static JsonElement resolve(UiBindings engine, JsonElement element, Map<String, JsonElement> values, int depth) {
        if (depth > 48) throw new IllegalArgumentException("UI preview nesting exceeds 48 levels");
        if (element instanceof JsonObject object) {
            var result = new JsonObject();
            var local = new LinkedHashMap<>(values);
            engine.declarations(object, local);
            object.entrySet().forEach(entry -> {
                if (!entry.getKey().startsWith("$") && !entry.getKey().equals("variables"))
                    result.add(entry.getKey(), resolve(engine, entry.getValue(), local, depth + 1));
            });
            return result;
        }
        if (element instanceof JsonArray array) {
            var result = new JsonArray();
            array.forEach(child -> result.add(resolve(engine, child, values, depth + 1)));
            return result;
        }
        return engine.resolveValue(element, values, 0);
    }

    @JSExport
    public static String molang(String expression, String version, String values) throws IOException {
        var scope = Scope.standard();
        var bindings = JsonParser.parseString(values).getAsJsonObject();
        for (String name : List.of("query", "variable", "context")) {
            var group = new MutableObjectBinding();
            String alias = name.substring(0, 1);
            for (var pair : bindings.entrySet()) {
                String key = pair.getKey();
                if (key.startsWith(name + ".") || key.startsWith(alias + "."))
                    group.set(key.substring(key.indexOf('.') + 1), Value.of(pair.getValue().getAsFloat()));
            }
            scope.set(alias, group);
            scope.set(name, group);
        }
        var rules = MoLangParser.Rules.forPack(version);
        var syntax = MoLangParser.parseSyntax(expression, rules);
        var result = new JsonObject();
        var parsed = new JsonArray();
        syntax.expressions().forEach(node -> parsed.add(node.toString()));
        result.add("parsed", parsed);
        var tree = new JsonArray();
        syntax.expressions().forEach(node -> tree.add(tree(node)));
        result.add("tree", tree);
        result.addProperty("rules", rules.name());
        result.addProperty("value", MoLangEngine.eval(scope, MoLangEngine.compile(syntax.expressions())).getAsString());
        return result.toString();
    }

    private static JsonObject tree(Expression expression) {
        var node = new JsonObject();
        if (expression instanceof BinaryExpression binary) {
            node.addProperty("operation", binary.op().name());
            node.add("left", tree(binary.left()));
            node.add("right", tree(binary.right()));
        } else if (expression instanceof UnaryExpression unary) {
            node.add(unary.op().name(), tree(unary.expression()));
        } else if (expression instanceof TernaryConditionalExpression test) {
            node.add("if", tree(test.condition()));
            node.add("then", tree(test.trueExpression()));
            node.add("else", tree(test.falseExpression()));
        } else if (expression instanceof ArrayAccessExpression access) {
            node.add("array", tree(access.array()));
            node.add("index", tree(access.index()));
        } else if (expression instanceof AccessExpression access) {
            node.add("object", tree(access.object()));
            node.addProperty("property", access.property());
        } else if (expression instanceof CallExpression call) {
            node.add("function", tree(call.function()));
            var args = new JsonArray();
            call.arguments().forEach(arg -> args.add(tree(arg)));
            node.add("arguments", args);
        } else if (expression instanceof ExecutionScopeExpression block) {
            var body = new JsonArray();
            block.expressions().forEach(child -> body.add(tree(child)));
            node.add("body", body);
        } else {
            node.addProperty("value", expression.toString());
        }
        return node;
    }
}
