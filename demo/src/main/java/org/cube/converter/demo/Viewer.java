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
    private float movementWeight = 1;
    private float distanceRate = 1;
    private final MutableObjectBinding variables = new MutableObjectBinding();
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

    /** Standalone clips lack their entity controller's movement blend. */
    public void movementWeight(float weight, float rate) {
        distanceRate = rate;
        movementWeight = Math.clamp(weight, 0, 1);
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

    private Vector3f sample(BoneTrack.Channel channel, float time, Vector3f initial) {
        return ChannelSampler.sample(channel, time, initial, (expression, current, fraction) ->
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
        queries.set("modified_distance_moved", Value.of(time * speed * distanceRate));
        queries.set("modified_move_speed", Value.of(speed));
        variables.set("charge_amount", Value.of(Math.min(1, time)));
        variables.set("wing_flap", Value.of((float) (20 * (1 + Math.sin(time * Math.PI * 4)))));
        if (clip != null && clip.timing().timeUpdate() instanceof Script update)
            queries.set("anim_time", Value.of(evaluate(update, time, 0)));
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
                position = sample(track.position(), time, position).mul(movementWeight);
                angles.add(sample(track.rotation(), time, angles).mul(movementWeight));
                scale.lerp(sample(track.scale(), time, scale), movementWeight);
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
