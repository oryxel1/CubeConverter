package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationEvents;
import net.pistonmaster.cubeconverter.animation.AnimationTiming;
import net.pistonmaster.cubeconverter.animation.BonePose;
import net.pistonmaster.cubeconverter.animation.BoneTrack;
import net.pistonmaster.cubeconverter.animation.ChannelSampler;
import net.pistonmaster.cubeconverter.animation.Expression.Constant;
import net.pistonmaster.cubeconverter.animation.Expression.Script;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions.JavaModelTarget;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions.RotationFallback;
import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.converter.TextureMeshExporter;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityOptions;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.geometry.PoseTransforms;
import net.pistonmaster.cubeconverter.model.GeometryQueries;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry;
import net.pistonmaster.cubeconverter.model.element.BoneTransforms;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.GeometryBounds;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.particle.ParticleDocument;
import net.pistonmaster.cubeconverter.resource.AttachableIndex;
import net.pistonmaster.cubeconverter.resource.BoneMaterials;
import net.pistonmaster.cubeconverter.resource.ModelComposition;
import net.pistonmaster.cubeconverter.resource.PackLayout;
import net.pistonmaster.cubeconverter.resource.PackManifest;
import net.pistonmaster.cubeconverter.resource.PackManifestReader;
import net.pistonmaster.cubeconverter.resource.ResourceLibrary;
import net.pistonmaster.cubeconverter.resource.ResourceStack;
import net.pistonmaster.cubeconverter.resource.TextureAtlas;
import net.pistonmaster.cubeconverter.resource.TgaTexture;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.teavm.jso.JSExport;
import org.teavm.jso.JSObject;
import org.teavm.jso.core.JSMapLike;
import org.teavm.jso.core.JSNumber;
import org.teavm.jso.core.JSObjects;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A browser session owns one model. TeaVM exports the session directly to JavaScript. */
public final class Viewer {
    private final BedrockGeometryModel model;
    private final Scope scope = Scope.standard();
    private final MutableObjectBinding queries = new MutableObjectBinding();
    private final Map<String, List<Expression>> scripts = new HashMap<>();
    private final MoLangEngine.Evaluation evaluator;
    private final MoLangEngine.CompiledExpressions actorScripts = new MoLangEngine.CompiledExpressions();
    private ClipPlayer player;
    private boolean repeat;
    private boolean following = true;
    private Map<String, GeometryQueries.Pivot> pivots;
    private final MutableObjectBinding context = new MutableObjectBinding();
    private BedrockEntityOptions options = BedrockEntityOptions.EMPTY;
    private String hideHeldItems;
    private Actor actor;
    private List<String> parentSetup = List.of();
    private List<String> equippedSetup = List.of();
    private final Set<String> legacy = new HashSet<>();
    private float previous;
    private float distance;
    private MutableObjectBinding variables = new MutableObjectBinding();
    private final Map<String, BedrockGeometryModel> models = new LinkedHashMap<>();
    private BedrockGeometryModel selected;
    private Surfaces surfaces;
    private final List<Effect> effects = new ArrayList<>();

    record Effect(String kind, String id, String locator, boolean attached) {}
    record Frame(Map<String, float[][]> poses, Map<String, Map<String, float[]>> locators,
                 List<Surfaces.Layer> layers, List<Effect> effects, String state, boolean finished,
                 boolean hideItem, boolean hurt, boolean onFire, String item) {}

    @JSExport
    public static String resolve(String input) { return Library.resolve(input).toString(); }

    private int parts;
    private JavaItemModel imported;

    private record ModelInput(BedrockGeometryModel geometry, JavaItemModel item, boolean legacy) {
        static JsonDecoder<ModelInput> decoder(int index) {
            JsonDecoder<ModelInput> java = in -> {
                var item = JavaItemModel.fromJson(in.field("studio:java").object());
                return new ModelInput(JavaPreview.geometry(in.text("name"), item), item, false);
            };
            return java.when(value -> value instanceof JsonObject model && model.has("studio:java"),
                    in -> new ModelInput(BedrockGeometryModel.fromJson(in.object()).get(index), null,
                            !in.has("minecraft:geometry") || in.has("studio:legacy")));
        }
    }

    private BedrockGeometryModel read(String document, int index) {
        var input = ModelInput.decoder(index).decode(JsonParser.parseString(document));
        if (input.item != null) imported = input.item;
        if (input.legacy) legacy.add(input.geometry.identifier());
        return input.geometry;
    }

    @JSExport
    public void variant(String document, int index) {
        selected = read(document, index);
        models.put(selected.identifier(), selected);
        resolvePivots();
    }

    List<String> boneNames(String id) {
        var geometry = models.get(id);
        return geometry == null ? List.of() : geometry.bones().stream().map(Bone::getName).toList();
    }

    void surfaces(BedrockActorData data, Actor.Resources resources) {
        surfaces = new Surfaces(this, scope, data, resources);
        options = data.options();
        hideHeldItems = data.scripts().hideHeldItems();
        parentSetup = data.scripts().parentSetup();
        resolvePivots();
    }

    private void resolvePivots() {
        if (surfaces == null) return;
        var data = surfaces.entity();
        String id = options.queryableGeometry();
        if (id != null) {
            String alias = id.toLowerCase(Locale.ROOT);
            if (alias.startsWith("geometry.")) alias = alias.substring(9);
            pivots = GeometryQueries.pivots(models.getOrDefault(data.resources().geometries().getOrDefault(alias, id), model));
        }
    }

    @JSExport
    public String setup() {
        return JsonCodecs.STRING.list().encode(parentSetup).toString();
    }

    @JSExport
    public void equip(String scripts) {
        var values = JsonCodecs.TEXT.list().decode(JsonParser.parseString(scripts));
        if (!values.equals(equippedSetup)) {
            equippedSetup = List.copyOf(values);
            previous = Float.POSITIVE_INFINITY;
        }
    }

    void setupEquipment() {
        runScript(equippedSetup);
    }

    @JSExport
    public String options() {
        return ViewerJson.OPTIONS.encode(options).toString();
    }

    @JSExport
    public void follow(boolean enabled) {
        following = enabled;
    }

    @JSExport
    public String bindings() {
        return surfaces == null ? "{}" : JsonCodecs.STRING.list().map().encode(surfaces.bindings()).toString();
    }

    private String activeItem() {
        if (options.itemBindings().isEmpty()) return null;
        var item = AttachableIndex.activeItem(options.itemBindings(), condition -> number(condition) != 0);
        return item == null ? "" : item;
    }

    @JSExport
    public String itemBone(String slot, boolean firstPerson) {
        context.set("is_first_person", Value.of(firstPerson));
        context.set("item_slot", Value.of(slot));
        for (var bone : model.bones()) {
            var binding = bone.getGeometry().binding();
            if (binding != null) return name(binding);
        }
        return "";
    }

    @JSExport
    public void compose(String doc, int index, String parent) {
        var part = BedrockGeometryModel.fromJson(JsonParser.parseString(doc).getAsJsonObject()).get(index);
        String prefix = parts == 0 ? "part." : "part" + (parts + 1) + ".";
        selected = ModelComposition.attach(selected, part, prefix, parent);
        parts++;
        models.put(selected.identifier(), selected);
        pivots = GeometryQueries.pivots(selected);
        resolvePivots();
    }

    @JSExport
    public String materials() {
        return surfaces == null ? "{}" : ViewerJson.EFFECTIVE.map().encode(surfaces.effective()).toString();
    }

    String name(String source) {
        try {
            var parsed = scripts.get(source);
            if (parsed == null) {
                parsed = MoLangEngine.parse(source);
                scripts.put(source, parsed);
            }
            var value = evaluator.eval(parsed);
            return value.isString() ? value.getAsString() : "";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @JSExport
    public Viewer(String document, int index) {
        model = read(document, index);
        selected = model;
        models.put(model.identifier(), model);
        pivots = GeometryQueries.pivots(model);
        queries.set("get_default_bone_pivot", (Function<Object>) (ctx, args) -> {
            if (args.length() != 2) return Value.of(0);
            var bone = args.next().eval();
            var axis = args.next().eval();
            if (bone == null || axis == null) return Value.of(0);
            return Value.of(GeometryQueries.pivot(pivots, List.of(bone.getAsString().toLowerCase(Locale.ROOT),
                    axis.isString() ? axis.getAsString() : axis.getAsNumber())));
        });
        scope.set("q", queries);
        scope.set("query", queries);
        scope.set("variable", variables);
        scope.set("v", variables);
        queries.set("item_slot_to_bone_name", (Function<Object>) (ctx, args) -> {
            if (args.length() != 1) return Value.of("");
            return Value.of(switch (args.next().eval().getAsString()) {
                case "slot.weapon.mainhand" -> "rightitem";
                case "slot.weapon.offhand" -> "leftitem";
                case "slot.armor.head" -> "head";
                default -> "";
            });
        });
        context.set("is_first_person", Value.of(false));
        scope.set("c", context);
        scope.set("context", context);
        evaluator = MoLangEngine.createReusableEvaluation(scope);
    }

    private static final JsonDecoder<ModelFit> FIT = JsonDecoder.recordOf(
            JsonCodecs.NUMBER.required("horizontal"), JsonCodecs.NUMBER.required("below"),
            JsonCodecs.NUMBER.required("above"), ModelFit::new);

    private record Part(JsonElement model, JsonElement transform) {}

    private static final JsonCodec<Part> PART = JsonCodec.object(
            JsonCodecs.JSON.fieldOf("model", Part::model),
            JsonCodecs.JSON.fieldOf("transform", Part::transform), Part::new);

    private record Source(int pack, String path) {}
    private record Archive(PackManifest manifest, Map<String, Source> files) implements ResourceStack.Pack<Source> {}

    @JSExport
    public static String compiledParticle(byte[] bytes) throws IOException {
        return ParticleDocument.compiled(bytes).toString();
    }

    @JSExport
    public static JSObject tga(byte[] bytes, int maxPixels) {
        return Browser.image(TgaTexture.read(bytes, maxPixels));
    }

    @JSExport
    public static String atlas(String document) {
        var atlas = TextureAtlas.read(JsonParser.parseString(document).getAsJsonObject());
        var paths = new HashMap<String, String>();
        atlas.tiles().forEach((name, tile) -> {
            String path = tile.path(0);
            if (path != null) paths.put(name, path);
        });
        return JsonCodecs.STRING.map().encode(paths).toString();
    }

    /** Preview the first audible alternative consistently across timeline seeks. */
    @JSExport
    public static String sounds(String definitions) {
        var samples = new HashMap<String, ViewerJson.Sound>();
        for (var entry : ResourceLibrary.SOUND_ENTRIES.decode(JsonParser.parseString(definitions))) {
            try {
                var sound = entry.definition();
                var sample = sound.select(bound -> 0);
                if (sample != null) samples.put(entry.name(), new ViewerJson.Sound(sample.name(), sample.volume(), sample.pitch()));
            } catch (RuntimeException invalid) {
                // A malformed sound should not hide unrelated samples in the pack.
            }
        }
        return ViewerJson.SOUND.map().encode(samples).toString();
    }

    @JSExport
    public static String manifest(String paths) {
        return PackLayout.manifest(JsonCodecs.TEXT.list().decode(JsonParser.parseString(paths)));
    }

    @JSExport
    public static String subpacks(String manifest) {
        return JsonCodecs.STRING.map().encode(PackManifestReader.subpacks(JsonParser.parseString(manifest).getAsJsonObject())).toString();
    }

    private record PackInput(PackManifestReader.Document manifest, String selected, List<String> paths) {
        Archive archive(int index) {
            var options = PackManifestReader.subpacks(manifest.source());
            var layout = new PackLayout(options.containsKey(selected) ? selected : "");
            var files = new HashMap<String, Source>();
            layout.files(paths).forEach((name, path) -> files.put(name, new Source(index, path)));
            return new Archive(manifest.graph(), files);
        }
    }

    private static final JsonDecoder<List<Archive>> ARCHIVES = JsonDecoder.recordOf(
            PackManifestReader.DOCUMENT.required("manifest"), JsonCodecs.TEXT.defaulted("subpack", ""),
            JsonCodecs.TEXT.list().required("paths"), PackInput::new).indexedList((i, pack) -> pack.archive(i));

    @JSExport
    public static String stack(String input) {
        var packs = ARCHIVES.decode(JsonParser.parseString(input));
        var order = PackManifest.order(packs.stream().map(Archive::manifest).toList());
        var indices = new HashMap<PackManifest.Id, Integer>();
        for (int i = 0; i < packs.size(); i++) indices.put(packs.get(i).manifest().id(), i);
        var views = new JsonArray();
        for (var id : order) {
            int index = indices.get(id);
            var view = new JsonObject();
            view.addProperty("index", index);
            var paths = new JsonObject();
            packs.get(index).files().forEach((name, source) -> paths.addProperty(name, source.path()));
            view.add("paths", paths);
            views.add(view);
        }
        var result = new JsonObject();
        result.add("views", views);
        result.add("visible", visible(packs));
        return result.toString();
    }

    @JSExport
    public static String visible(String input) {
        return visible(ARCHIVES.decode(JsonParser.parseString(input))).toString();
    }

    private static JsonElement visible(List<Archive> packs) {
        var result = new ArrayList<ViewerJson.File>();
        for (var file : ResourceStack.visible(packs)) {
            var source = file.value();
            result.add(new ViewerJson.File(source.pack(), file.path(), source.path()));
        }
        return ViewerJson.FILE.list().encode(result);
    }

    record Box(Vec3 position, Vec3 size, Vec3 pivot, Vec3 rotation, float inflate,
               Map<Direction, Float[]> faces, Map<Direction, Float> turns, boolean boxUv,
               Map<Direction, String> instances) {}
    record SceneBone(String name, String parent, Vec3 pivot, GeometryBounds bounds, List<Box> boxes, List<List<BoneGeometry.Vertex>> polygons) {}
    record Scene(String name, Vec2 size, JsonObject bounds,
                 Map<String, ItemDisplayTransform> display, List<SceneBone> bones) {}

    private static Box box(Cube cube) {
        var uv = cube.getUvMap().clone();
        if (cube.isMirror()) uv.mirrorForJava();
        return new Box(cube.getPosition(), cube.getSize(), cube.getPivot(), cube.getRotation(),
                cube.getInflate(), uv.getUvMap(), uv.getUvRotation(), uv.getUvType() == UVMap.UVType.BOX, uv.getMaterialInstances());
    }

    @JSExport
    public String meshAliases() {
        var aliases = new LinkedHashSet<String>();
        for (var bone : selected.bones()) {
            if (bone.getGeometry().neverRender()) continue;
            for (var mesh : bone.getGeometry().textureMeshes()) aliases.add(mesh.texture());
        }
        return JsonCodecs.STRING.elements().encode(aliases).toString();
    }

    /** The browser decodes the selected PNG. Only its opacity is needed for extrusion. */
    @JSExport
    public void texture(String alias, int width, int height, String mask) {
        if (width <= 0 || height <= 0 || width > 512 || height > 512 || mask.length() != width * height)
            throw new IllegalArgumentException("Invalid texture mesh mask");
        var sprite = new BedrockGeometryModel.Sprite(width, height,
                (x, y) -> mask.charAt(y * width + x));
        for (var bone : selected.bones())
            for (var mesh : bone.getGeometry().textureMeshes())
                if (alias.isEmpty() || alias.equals(mesh.texture()))
                    selected.textureMeshSprites().put(mesh.texture(), sprite);
    }

    private List<Box> boxes(Bone bone) {
        if (bone.getGeometry().neverRender()) return List.of();
        var boxes = new ArrayList<Box>();
        bone.getCubes().values().forEach(cube -> boxes.add(box(cube)));

        for (var cube : TextureMeshExporter.cubes(bone, selected, 4096)) boxes.add(box(cube));
        return boxes;
    }

    @JSExport
    public String scene() {
        return ViewerJson.SCENE.encode(new Scene(selected.identifier(), selected.textureSize(),
                selected.visibleBounds(), selected.itemDisplayTransforms(), selected.bones().stream()
                .map(bone -> new SceneBone(bone.getName(), bone.getParent(), bone.getPivot(), GeometryBounds.cubes(List.of(bone)), boxes(bone),
                        bone.getGeometry().neverRender() ? List.of() : bone.getGeometry().polygons(
                                selected.textureSize().getX(), selected.textureSize().getY(), 65536, 65536))).toList())).toString();
    }

    @JSExport
    public String select(String geometry, String pattern) {
        return JsonCodecs.STRING.list().encode(models.get(geometry).bones().stream().filter(b -> BoneMaterials.matches(pattern, b.getName()))
                .map(b -> b.getName()).toList()).toString();
    }

    @JSExport
    public float animate(String body) {
        actor = null;
        surfaces = null;
        var clip = body.isEmpty() ? null : AnimationClip.read(JsonParser.parseString(body).getAsJsonObject(),
                1024, 4096, 1024, 3600);
        player = clip == null ? null : new ClipPlayer(this, clip);
        repeat = clip != null && clip.timing().loop() == AnimationTiming.Loop.REPEAT;
        if (clip == null) return 0;
        // Expression-driven loops often have no last key. Give them a scrub window.
        float start = clip.timing().startDelay() instanceof Constant c ? Math.max(0, c.value()) : 0;
        float gap = repeat && clip.timing().loopDelay() instanceof Constant c ? Math.max(0, c.value()) : 0;
        return start + (clip.length() == 0 && repeat ? 4 : clip.length()) + gap;
    }

    @JSExport
    public void actor(String resources) {
        actor = Actor.read(this, JsonParser.parseString(resources).getAsJsonObject());
    }

    void query(String name, float value) { queries.set(name, Value.of(value)); }
    void variable(String name, float value) { variables.set(name, Value.of(value)); }
    float number(String source) { return evaluate(new Script(source), 0, 0); }

    void runScript(List<String> lines) {
        if (lines.isEmpty()) return;
        queries.set("key_frame_lerp_time", Value.of(0));
        try {
            actorScripts.runScript(scope, lines);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String status() { return actor == null ? "" : actor.status(); }

    private float evaluate(Script script, float current, float fraction) {
        queries.set("key_frame_lerp_time", Value.of(fraction));
        try {
            var parsed = scripts.get(script.source());
            if (parsed == null) {
                parsed = MoLangEngine.parse(script.source());
                scripts.put(script.source(), parsed);
            }
            return evaluator.number(parsed, current);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Vector3f sample(BoneTrack.Channel channel, float time, Vector3fc initial) {
        return ChannelSampler.sample(channel, time, initial, (expression, current, fraction) ->
                expression instanceof Constant number ? number.value() : evaluate((Script) expression, current, fraction));
    }

    @JSExport
    public float evaluate(String expression, float time) throws IOException {
        queries.set("anim_time", Value.of(time));
        return MoLangEngine.eval(scope, expression).getAsNumber();
    }

    void events(AnimationEvents events, float from, float to) {
        // Events are sorted by clip time. Re-evaluating the same frame must not deliver them twice.
        for (var script : events.scripts()) {
            if (from < script.time() && script.time() <= to) number(script.source());
        }
        for (var sound : events.sounds()) {
            if (from < sound.time() && sound.time() <= to)
                effects.add(new Effect("sound", sound.effect(), sound.locator(), true));
        }
        for (var particle : events.particles()) {
            if (from < particle.time() && particle.time() <= to) {
                if (particle.initialization() instanceof Script init) number(init.source());
                effects.add(new Effect("particle", particle.effect(), particle.locator(), particle.attached()));
            }
        }
    }

    @JSExport
    public JSObject sample(float time, float speed, JSMapLike<JSNumber> inputs) {
        var values = new HashMap<String, Float>();
        for (String key : JSObjects.keys(inputs)) values.put(key, inputs.get(key).floatValue());
        return Browser.frame(draw(time, speed, values));
    }

    Frame draw(float time, float speed, Map<String, Float> inputs) {
        effects.clear();
        if (time < previous) {
            if (player != null) player.reset();
            previous = distance = 0;
            if (actor != null) actor.reset();
            query("any_animation_finished", 0);
            query("all_animations_finished", 0);
            variables = new MutableObjectBinding();
            scope.set("variable", variables);
            scope.set("v", variables);
        }
        float delta = time - previous;
        previous = time;
        distance += speed * delta;
        query("delta_time", delta);
        query("anim_time", time);
        query("life_time", time);
        query("ground_speed", speed);
        query("modified_distance_moved", distance);
        query("modified_move_speed", Math.min(1, speed / 4));
        for (var input : inputs.entrySet()) {
            float value = input.getValue();
            if (input.getKey().equals("c.is_first_person")) context.set("is_first_person", Value.of(value != 0));
            else if (input.getKey().startsWith("v.")) variable(input.getKey().substring(2), value);
            else query(input.getKey(), value);
        }
        var pose = new Pose();
        if (actor != null) {
            try {
                actor.advance(delta, pose);
            } catch (RuntimeException failure) {
                actor.reset();
                throw failure;
            }
        } else {
            setupEquipment();
            if (player != null) player.play(delta, 1, pose);
        }
        return pose.render();
    }

    private static Vector3f bindAngles(Bone bone) {
        var angles = bone.getRotation();
        return new Vector3f(angles.getX(), angles.getY(), angles.getZ());
    }

    private static BonePose rest(Bone bone) {
        return new BonePose().set(new Vector3f(), bindAngles(bone), new Vector3f(1), false);
    }

    final class Pose {
        private final Map<Bone, BonePose> bones = new IdentityHashMap<>();
        private final Vector3f rootScale = new Vector3f(1);

        Pose() {
            for (var geometry : models.values())
                for (var bone : geometry.bones()) bones.put(bone, rest(bone));
        }

        void scale(float uniform, float x, float y, float z) {
            rootScale.set(x, y, z).mul(uniform);
        }

        void apply(AnimationClip animation, float time, float weight) {
            for (var bone : bones.keySet()) {
                var track = animation.bones().get(bone.getName());
                if (track == null) continue;
                var value = bones.get(bone);
                if (animation.timing().overridePrevious()) value.set(rest(bone));
                value.compose(sample(track.position(), time, value.position()),
                        sample(track.rotation(), time, value.rotation()), sample(track.scale(), time, value.scale()),
                        track.entityRelative() && weight != 0, weight);
            }
        }

        Pose copy() {
            var copy = new Pose();
            bones.forEach((bone, value) -> copy.bones.get(bone).set(value));
            return copy;
        }

        void weight(Pose before, float weight) {
            bones.forEach((bone, value) -> value.weight(before.bones.get(bone), weight));
        }

        void blend(Pose before, Pose after, float progress) {
            bones.forEach((bone, value) -> value.blend(before.bones.get(bone), after.bones.get(bone), bindAngles(bone), progress));
        }

        private Matrix4f world(Bone bone, Map<String, Bone> parents, Map<Bone, Matrix4f> cache, int depth) {
            if (depth > 256) throw new IllegalArgumentException("Invalid bone hierarchy");
            if (cache.containsKey(bone)) return cache.get(bone);
            var parent = parents.get(bone.getParent());
            var matrix = parent == null ? new Matrix4f() : new Matrix4f(world(parent, parents, cache, depth + 1));
            var pivot = bone.getPivot();
            var value = bones.get(bone);
            var position = value.position();
            var angles = value.rotation();
            var scale = value.scale();
            float radians = (float) Math.PI / 180;
            PoseTransforms.compose(matrix, pivot.getX() + position.x(), pivot.getY() + position.y(),
                    pivot.getZ() + position.z(), -angles.x() * radians, angles.y() * radians, -angles.z() * radians,
                    scale.x(), scale.y(), scale.z(), value.entityRelative())
                    .translate(-pivot.getX(), -pivot.getY(), -pivot.getZ());
            cache.put(bone, matrix);
            return matrix;
        }

        Frame render() {
            var poses = new LinkedHashMap<String, float[][]>();
            var locators = new LinkedHashMap<String, Map<String, float[]>>();
            for (var geometry : models.values()) {
                var parents = new HashMap<String, Bone>();
                for (var bone : geometry.bones())
                    if (parents.put(bone.getName(), bone) != null) throw new IllegalArgumentException("Duplicate bone");
                var cache = new IdentityHashMap<Bone, Matrix4f>();
                var matrices = new float[parents.size()][16];
                int i = 0;
                var points = new LinkedHashMap<String, float[]>();
                for (var bone : geometry.bones()) {
                    var matrix = new Matrix4f(world(bone, parents, cache, 0)).scaleLocal(rootScale.x, rootScale.y, rootScale.z);
                    matrix.get(matrices[i++]);
                    bone.getGeometry().locators().forEach((name, locator) -> {
                        var pivot = bone.getPivot();
                        var local = BoneTransforms.resolve(pivot, locator, !legacy.contains(geometry.identifier()));
                        // The preview uses model-space Y-up matrices, while resolve returns pivot-relative Y-down values.
                        var attachment = new PoseTransforms.Attachment(pivot.getX() + local.x(),
                                pivot.getY() - local.y(), pivot.getZ() + local.z(), -local.rotationX(),
                                local.rotationY(), -local.rotationZ(), local.ignoreScale()).transform(matrix);
                        if (attachment != null) points.put(name, attachment.get(new float[16]));
                    });
                }
                locators.put(geometry.identifier(), points);
                poses.put(geometry.identifier(), matrices);
            }
            return new Frame(poses, locators, following && surfaces != null && surfaces.available() ? surfaces.evaluate() : null,
                    List.copyOf(effects), status(), player != null && player.finished && !repeat,
                    Boolean.FALSE.equals(options.enableAttachables()) ||
                            (hideHeldItems != null && !hideHeldItems.isBlank() && number(hideHeldItems) != 0),
                    number("q.is_hurt") != 0, number("q.is_on_fire") != 0, activeItem());
        }
    }

    private Map<String, String> faceTextures(BedrockGeometryModel geometry, String prefix) {
        var ids = new LinkedHashSet<String>();
        for (var bone : geometry.bones()) {
            for (var cube : bone.getCubes().values()) ids.addAll(cube.getUvMap().getMaterialInstances().values());
            for (var mesh : bone.getGeometry().textureMeshes()) ids.add(mesh.texture());
        }
        var result = new LinkedHashMap<String, String>();
        int serial = 0;
        for (String id : ids) {
            if (id.isBlank() || id.equals("*")) continue;
            String path = id;
            if (!id.matches("[a-z0-9_-]+")) {
                do { path = "face_" + serial++; } while (ids.contains(path));
            }
            result.put(id, prefix + path);
        }
        return result;
    }

    private static Map<Direction, String> textures(String path) {
        var textures = new EnumMap<Direction, String>(Direction.class);
        for (var side : Direction.values()) textures.put(side, path);
        return textures;
    }

    private BlockExporter.Block block(String geometry) {
        var source = models.get(geometry);
        return BlockExporter.export(source, textures("block/preview"), faceTextures(source, "block/"));
    }

    @JSExport
    public String blockSources(String geometry) {
        return ViewerJson.SOURCE.elements().encode(block(geometry).sources()).toString();
    }

    @JSExport
    public String exportBlock(String geometry) {
        return block(geometry).model().toString();
    }

    public String exportGeometry(String geometry) {
        return exportItem(geometry, "POST_1_21_11", "default");
    }

    private static ItemExportOptions rotationOptions(String rotation) {
        return switch (rotation) {
            case "POST_1_21_11" -> ItemExportOptions.MODERN;
            case "POST_1_21_6" -> new ItemExportOptions(JavaModelTarget.V1_21_6, RotationFallback.CLAMP);
            case "HACKY_POST_1_21_6" -> new ItemExportOptions(JavaModelTarget.V1_21_6, RotationFallback.APPROXIMATE);
            case "PRE_1_21_6" -> new ItemExportOptions(JavaModelTarget.PRE_1_21_6, RotationFallback.CLAMP);
            case "HACKY_PRE_1_21_6" -> new ItemExportOptions(JavaModelTarget.PRE_1_21_6, RotationFallback.APPROXIMATE);
            default -> throw new IllegalArgumentException("Unknown rotation format " + rotation);
        };
    }

    @JSExport
    public String exportItem(String geometry, String rotation, String fitting) {
        if (imported != null) return imported.toJson().toString();
        var source = models.get(geometry);
        var limits = switch (fitting) {
            case "default" -> ModelFit.JAVA_ITEM;
            case "unbounded" -> ModelFit.UNBOUNDED;
            default -> FIT.decode(JsonParser.parseString(fitting));
        };
        var item = ItemExporter.exportItem(textures("item/preview"), source, rotationOptions(rotation), limits);
        item.materialTextures().putAll(faceTextures(source, "item/"));
        return item.toJson().toString();
    }

    @JSExport
    public String exportParts(String geometry) {
        var source = models.get(geometry);
        var materials = faceTextures(source, "item/");
        var parts = new ArrayList<Part>();
        for (var item : source.toJavaMultiItemModel("item/preview")) {
            item.materialTextures().putAll(materials);
            parts.add(new Part(item.toJson(), ViewerJson.TRANSFORM.encode(item.defaultTransformation())));
        }
        return PART.list().encode(parts).toString();
    }
}
