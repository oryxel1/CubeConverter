package org.cube.converter.demo;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.cube.converter.animation.AnimationClip;
import org.cube.converter.animation.AnimationTiming;
import org.cube.converter.animation.BoneTrack;
import org.cube.converter.animation.ChannelSampler;
import org.cube.converter.animation.Expression.Constant;
import org.cube.converter.animation.Expression.Script;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.geometry.PoseTransforms;
import org.cube.converter.model.element.Cube;
import org.cube.converter.model.element.Parent;
import org.cube.converter.model.element.TextureMeshExtruder;
import org.cube.converter.model.impl.bedrock.BedrockGeometryModel;
import org.cube.converter.molang.MoLangEngine;
import org.cube.converter.molang.parser.ast.Expression;
import org.cube.converter.molang.runtime.MolangInterpreter;
import org.cube.converter.molang.runtime.Scope;
import org.cube.converter.molang.runtime.value.MutableObjectBinding;
import org.cube.converter.molang.runtime.value.Value;
import org.cube.converter.resource.BoneMaterials;
import org.cube.converter.resource.PackManifest;
import org.cube.converter.resource.PackManifestReader;
import org.cube.converter.resource.ResourceStack;
import org.cube.converter.util.element.Direction;
import org.cube.converter.util.element.Position2V;
import org.cube.converter.util.element.Position3V;
import org.cube.converter.util.element.UVMap;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A browser session owns one model. Only strings cross the asynchronous JS boundary. */
public final class Viewer {
    private static final Gson JSON = new Gson();
    private final BedrockGeometryModel model;
    private final Scope scope = MolangInterpreter.standard().scope();
    private final MutableObjectBinding queries = new MutableObjectBinding();
    private final Map<String, List<Expression>> scripts = new HashMap<>();
    private final MoLangEngine.Evaluation evaluator;
    private AnimationClip clip;
    private Actor actor;
    private float previous;
    private float distance;
    private MutableObjectBinding variables = new MutableObjectBinding();
    private BedrockGeometryModel.Sprite sprite;

    public Viewer(String document, int index) {
        model = BedrockGeometryModel.fromJson(document).get(index);
        scope.set("q", queries);
        scope.set("query", queries);
        scope.set("variable", variables);
        scope.set("v", variables);
        var context = new MutableObjectBinding();
        context.set("is_first_person", Value.of(true));
        scope.set("c", context);
        scope.set("context", context);
        evaluator = MoLangEngine.createReusableEvaluation(scope);
    }

    private record Archive(PackManifest manifest, Map<String, Integer> files) implements ResourceStack.Pack<Integer> {}

    // Resolve overrides by path without copying images or model documents into Java.
    public static String visible(String input) {
        var packs = new ArrayList<Archive>();
        for (var entry : JsonParser.parseString(input).getAsJsonArray()) {
            var pack = entry.getAsJsonObject();
            var files = new HashMap<String, Integer>();
            for (var path : pack.getAsJsonArray("paths")) files.put(path.getAsString(), packs.size());
            packs.add(new Archive(PackManifestReader.read(pack.getAsJsonObject("manifest")), files));
        }
        var result = new ArrayList<List<Object>>();
        for (var file : ResourceStack.visible(packs)) result.add(List.of(file.value(), file.path()));
        return JSON.toJson(result);
    }

    private record Box(Position3V position, Position3V size, Position3V pivot, Position3V rotation, float inflate,
                       Map<Direction, Float[]> faces, Map<Direction, Float> turns, boolean boxUv) {}
    private record Bone(String name, String parent, List<Box> boxes) {}
    private record Scene(String name, Position2V size, List<Bone> bones) {}

    private static Box box(Cube cube) {
        var uv = cube.getUvMap().clone();
        if (cube.isMirror()) uv.mirrorForJava();
        return new Box(cube.getPosition(), cube.getSize(), cube.getPivot(), cube.getRotation(),
                cube.getInflate(), uv.getUvMap(), uv.getUvRotation(), uv.getUvType() == UVMap.UVType.BOX);
    }

    /** The browser decodes the selected PNG. Only its opacity is needed for extrusion. */
    public void texture(int width, int height, String mask) {
        if (width <= 0 || height <= 0 || width > 512 || height > 512 || mask.length() != width * height)
            throw new IllegalArgumentException("Invalid texture mesh mask");
        sprite = new BedrockGeometryModel.Sprite(width, height,
                (x, y) -> mask.charAt(y * width + x) == '1' ? 255 : 0);
        for (var bone : model.getParents())
            for (var mesh : bone.getGeometry().textureMeshes())
                model.getTextureMeshSprites().put(mesh.texture(), sprite);
    }

    private List<Box> boxes(Parent bone) {
        if (bone.getGeometry().neverRender()) return List.of();
        var boxes = new ArrayList<Box>();
        bone.getCubes().values().forEach(cube -> boxes.add(box(cube)));
        if (sprite == null) return boxes;
        var size = model.getTextureSize();
        for (var mesh : bone.getGeometry().textureMeshes()) {
            for (var pixel : TextureMeshExtruder.extrude(mesh, size.getX(), size.getY(),
                    sprite.width(), sprite.height(), sprite.alpha(), 4096)) {
                var faces = new EnumMap<Direction, Float[]>(Direction.class);
                for (var face : Direction.values())
                    faces.put(face, new Float[]{pixel.u(), pixel.v(), pixel.u(), pixel.v()});
                boxes.add(new Box(pixel.origin(), pixel.size(), mesh.position(), mesh.rotation(),
                        0, faces, Map.of(), false));
            }
        }
        return boxes;
    }

    public String scene() {
        return JSON.toJson(new Scene(model.getIdentifier(), model.getTextureSize(), model.getParents().stream()
                .map(bone -> new Bone(bone.getName(), bone.getParent(), boxes(bone))).toList()));
    }

    public String select(String pattern) {
        return JSON.toJson(model.getParents().stream().filter(b -> BoneMaterials.matches(pattern, b.getName()))
                .map(b -> b.getName()).toList());
    }

    public float animate(String body) {
        clip = body.isEmpty() ? null : AnimationClip.read(JsonParser.parseString(body).getAsJsonObject(),
                1024, 4096, 1024, 3600);
        if (clip == null) return 0;
        // Expression-driven loops often have no last key. Give them a scrub window.
        return clip.length() == 0 && clip.timing().loop() == AnimationTiming.Loop.REPEAT
                ? 4 : clip.length();
    }

    public void actor(String resources) {
        actor = Actor.read(this, JsonParser.parseString(resources).getAsJsonObject());
    }

    void query(String name, float value) { queries.set(name, Value.of(value)); }
    void variable(String name, float value) { variables.set(name, Value.of(value)); }
    float number(String source) { return evaluate(new Script(source), 0, 0); }

    public String status() { return actor == null ? "" : actor.status(); }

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

    private Vector3f sample(BoneTrack.Channel channel, float time, Vector3f initial) {
        return ChannelSampler.sample(channel, time, initial, (expression, current, fraction) ->
                expression instanceof Constant number ? number.value() : evaluate((Script) expression, current, fraction));
    }

    public float evaluate(String expression, float time) throws IOException {
        queries.set("anim_time", Value.of(time));
        return MoLangEngine.eval(scope, expression).getAsNumber();
    }

    public String pose(float time, float speed) {
        return frame(time, speed, "{}");
    }

    public String frame(float time, float speed, String inputs) {
        if (time < previous) {
            previous = distance = 0;
            if (actor != null) actor.reset();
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
        for (var input : JsonParser.parseString(inputs).getAsJsonObject().entrySet()) {
            float value = input.getValue().getAsFloat();
            if (input.getKey().startsWith("v.")) variable(input.getKey().substring(2), value);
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
        } else if (clip != null) {
            if (clip.timing().timeUpdate() instanceof Script update) time = evaluate(update, time, 0);
            query("anim_time", time);
            pose.apply(clip, time, 1);
        }
        return pose.matrices();
    }

    private record Transform(Vector3f position, Vector3f angles, Vector3f scale) {
        Transform(Parent bone) {
            this(new Vector3f(), new Vector3f(bone.getRotation().getX(), bone.getRotation().getY(),
                    bone.getRotation().getZ()), new Vector3f(1));
        }
    }

    final class Pose {
        private final Map<String, Transform> bones = new HashMap<>();
        private final Vector3f rootScale = new Vector3f(1);

        Pose() {
            for (var bone : model.getParents()) bones.put(bone.getName(), new Transform(bone));
        }

        void scale(float uniform, float x, float y, float z) {
            rootScale.set(x, y, z).mul(uniform);
        }

        void apply(AnimationClip animation, float time, float weight) {
            for (var bone : model.getParents()) {
                var track = animation.bones().get(bone.getName());
                if (track == null) continue;
                var value = bones.get(bone.getName());
                if (animation.timing().overridePrevious()) {
                    value = new Transform(bone);
                    bones.put(bone.getName(), value);
                }
                value.position.fma(weight, sample(track.position(), time, value.position));
                value.angles.fma(weight, sample(track.rotation(), time, value.angles));
                var factor = sample(track.scale(), time, value.scale);
                value.scale.mul(new Vector3f(1).lerp(factor, weight));
            }
        }

        Pose copy() {
            var copy = new Pose();
            for (var entry : bones.entrySet()) {
                var out = copy.bones.get(entry.getKey());
                var value = entry.getValue();
                out.position.set(value.position);
                out.angles.set(value.angles);
                out.scale.set(value.scale);
            }
            return copy;
        }

        void weight(Pose before, float weight) {
            for (var entry : bones.entrySet()) {
                var out = entry.getValue();
                var base = before.bones.get(entry.getKey());
                out.position.lerp(base.position, 1 - weight);
                out.angles.lerp(base.angles, 1 - weight);
                out.scale.lerp(base.scale, 1 - weight);
            }
        }

        void blend(Pose before, Pose after, float progress) {
            for (var bone : model.getParents()) {
                var out = bones.get(bone.getName());
                var a = before.bones.get(bone.getName());
                var b = after.bones.get(bone.getName());
                out.position.add(a.position.lerp(b.position, progress));
                out.scale.mul(a.scale.lerp(b.scale, progress));
                var bind = new Transform(bone).angles;
                for (int i = 0; i < 3; i++) {
                    float change = (float) Math.IEEEremainder(b.angles.get(i) - a.angles.get(i), 360);
                    out.angles.setComponent(i, out.angles.get(i) + a.angles.get(i) - bind.get(i) + change * progress);
                }
            }
        }

        String matrices() {
            var matrices = new float[bones.size()][16];
            int i = 0;
            for (var bone : model.getParents()) {
                var pivot = bone.getPivot();
                var value = bones.get(bone.getName());
                var position = value.position;
                var angles = value.angles;
                var scale = value.scale;
                float radians = (float) Math.PI / 180;
                var local = PoseTransforms.compose(new Matrix4f(), pivot.getX() + position.x, pivot.getY() + position.y,
                        pivot.getZ() + position.z, -angles.x * radians, angles.y * radians, -angles.z * radians,
                        scale.x, scale.y, scale.z, false)
                        .translate(-pivot.getX(), -pivot.getY(), -pivot.getZ());
                if (!bones.containsKey(bone.getParent())) local.scaleLocal(rootScale.x, rootScale.y, rootScale.z);
                local.get(matrices[i++]);
            }
            return JSON.toJson(matrices);
        }
    }

    public String exportItem() {
        return model.toJavaItemModel("item/preview", RotationType.POST_1_21_11).compile().toString();
    }
}
