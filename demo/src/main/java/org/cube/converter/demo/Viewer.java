package org.cube.converter.demo;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.cube.converter.animation.AnimationClip;
import org.cube.converter.animation.BoneTrack;
import org.cube.converter.animation.ChannelSampler;
import org.cube.converter.animation.Expression.Constant;
import org.cube.converter.animation.Expression.Script;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.geometry.PoseTransforms;
import org.cube.converter.model.element.Cube;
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

    public Viewer(String document, int index) {
        model = BedrockGeometryModel.fromJson(document).get(index);
        scope.set("q", queries);
        scope.set("query", queries);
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

    public String scene() {
        return JSON.toJson(new Scene(model.getIdentifier(), model.getTextureSize(), model.getParents().stream()
                .map(bone -> new Bone(bone.getName(), bone.getParent(), bone.getGeometry().neverRender()
                        ? List.of() : bone.getCubes().values().stream().map(Viewer::box).toList())).toList()));
    }

    public String select(String pattern) {
        return JSON.toJson(model.getParents().stream().filter(b -> BoneMaterials.matches(pattern, b.getName()))
                .map(b -> b.getName()).toList());
    }

    public float animate(String body) {
        clip = body.isEmpty() ? null : AnimationClip.read(JsonParser.parseString(body).getAsJsonObject(),
                1024, 4096, 1024, 3600);
        return clip == null ? 0 : clip.length();
    }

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

    private Vector3f sample(BoneTrack.Channel channel, float time, float initial) {
        return ChannelSampler.sample(channel, time, new Vector3f(initial), (expression, current, fraction) ->
                expression instanceof Constant number ? number.value() : evaluate((Script) expression, current, fraction));
    }

    public float evaluate(String expression, float time) throws IOException {
        queries.set("anim_time", Value.of(time));
        return MoLangEngine.eval(scope, expression).getAsNumber();
    }

    /** Column-major local transforms in model coordinates, in scene order. */
    public String pose(float time, float speed) {
        queries.set("anim_time", Value.of(time));
        queries.set("life_time", Value.of(time));
        queries.set("ground_speed", Value.of(speed));
        var matrices = new float[model.getParents().size()][16];
        int i = 0;
        for (var bone : model.getParents()) {
            var pivot = bone.getPivot();
            var rotation = bone.getRotation();
            var position = new Vector3f();
            var angles = new Vector3f(rotation.getX(), rotation.getY(), rotation.getZ());
            var scale = new Vector3f(1);
            var track = clip == null ? null : clip.bones().get(bone.getName());
            if (track != null) {
                position = sample(track.position(), time, 0);
                angles.add(sample(track.rotation(), time, 0));
                scale = sample(track.scale(), time, 1);
            }
            float radians = (float) Math.PI / 180;
            PoseTransforms.compose(new Matrix4f(), pivot.getX() + position.x, pivot.getY() + position.y,
                    pivot.getZ() + position.z, -angles.x * radians, angles.y * radians, -angles.z * radians,
                    scale.x, scale.y, scale.z, false)
                    .translate(-pivot.getX(), -pivot.getY(), -pivot.getZ()).get(matrices[i++]);
        }
        return JSON.toJson(matrices);
    }

    public String exportItem() {
        return model.toJavaItemModel("item/preview", RotationType.POST_1_21_11).compile().toString();
    }
}
