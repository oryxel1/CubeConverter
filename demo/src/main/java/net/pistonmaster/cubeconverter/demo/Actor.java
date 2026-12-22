package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.ActorPlayback;
import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.animation.AnimationEvents;
import net.pistonmaster.cubeconverter.animation.AnimationGraph;
import net.pistonmaster.cubeconverter.animation.ControllerPlayback;
import net.pistonmaster.cubeconverter.animation.Molang;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.parser.bedrock.data.BedrockDataParser;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Each reference owns its own clock, even when two states refer to the same animation. */
final class Actor extends AnimationGraph<AnimationController, AnimationClip, RuntimeException> {
    private final Viewer viewer;
    private final JsonObject resources;
    private final BedrockActorData.Scripts scripts;
    private final List<Root> roots = new ArrayList<>();
    private final Molang.Numbers<RuntimeException> engine;
    private final Set<String> missing = new LinkedHashSet<>();
    private final List<String> states = new ArrayList<>();
    private boolean started;
    private int budget;

    private record Root(Child child, String weight) {}

    static Actor read(Viewer viewer, JsonObject resources) {
        JsonObject doc = resources.getAsJsonObject("actor");
        BedrockActorData data = BedrockDataParser.parseEntity(doc);
        if (data == null) data = BedrockDataParser.parseAttachable(doc);
        return new Actor(viewer, resources, data);
    }

    private Actor(Viewer viewer, JsonObject resources, BedrockActorData data) {
        super(data.resources().animations());
        this.viewer = viewer;
        this.resources = resources;
        engine = viewer::number;
        scripts = data.scripts();
        viewer.surfaces(data, resources);
        for (var controller : data.animationControllers()) add(controller.identifier(), true, "");
        for (var ref : scripts.animates()) add(ref.name(), false, ref.expression());
    }

    private void add(String reference, boolean direct, String weight) {
        if (resolve(reference, direct)) roots.add(new Root(new Child(name(reference, direct)), weight));
        else missing.add(reference);
    }

    @Override protected boolean isController(String name) {
        return resources.getAsJsonObject("controllers").has(name);
    }

    @Override protected AnimationController controller(String name) {
        if (!isController(name)) {
            missing.add(name);
            return null;
        }
        return AnimationController.read(resources.getAsJsonObject("controllers").getAsJsonObject(name), 256, 256);
    }

    @Override protected AnimationClip clip(String name) {
        var body = resources.getAsJsonObject("clips").getAsJsonObject(name);
        if (body == null) {
            missing.add(name);
            return null;
        }
        return AnimationClip.read(body, 1024, 4096, 1024, 3600);
    }

    @Override protected Iterable<String> references(AnimationController controller) {
        var names = new ArrayList<String>();
        for (var state : controller.states().values()) {
            for (var ref : state.animations()) names.add(ref.name());
        }
        return names;
    }

    String status() {
        return String.join(" · ", states) + (missing.isEmpty() ? "" : " Missing: " + String.join(", ", missing));
    }

    void reset() {
        started = false;
        for (var root : roots) root.child.reset();
    }

    void advance(float delta, Viewer.Pose pose) {
        budget = 2048;
        states.clear();
        if (!started) scripts.initialize().forEach(viewer::number);
        started = true;
        viewer.setupEquipment();
        scripts.preAnimation().forEach(viewer::number);
        for (var root : roots) {
            float weight = root.weight.isEmpty() ? 1 : engine.evaluate(root.weight);
            root.child.play(delta, weight, pose);
        }
        var scale = scripts.scale();
        pose.scale(engine.evaluate(scale.scale()), engine.evaluate(scale.scaleX()),
                engine.evaluate(scale.scaleY()), engine.evaluate(scale.scaleZ()));
    }

    private final class Child {
        final ClipPlayer clip;
        final Player player;
        boolean finished;

        Child(String id) {
            var animation = resolvedClip(id);
            clip = animation == null ? null : new ClipPlayer(viewer, animation);
            player = resolvedController(id) == null ? null : new Player(id);
        }

        void reset() {
            finished = false;
            if (clip != null) clip.reset();
            if (player != null) player.reset();
        }

        void play(float delta, float weight, Viewer.Pose pose) {
            if (--budget < 0) throw new IllegalArgumentException("Too many active animation references");
            if (weight == 0) return;
            if (player != null) {
                // State crossfades produce a complete pose. Apply the inherited weight once to the result.
                var before = weight == 1 ? null : pose.copy();
                player.advance(player.definition.initial(), player.deferred, delta, 1, true, pose);
                if (before != null) pose.weight(before, weight);
                states.add(player.id.substring(player.id.lastIndexOf('.') + 1) + " / " + player.current().name);
            } else if (clip != null) {
                clip.play(delta, weight, pose);
                finished = clip.finished;
            }
        }
    }

    private final class Player extends ActorPlayback<Layer, Viewer.Pose> {
        final String id;
        final AnimationController definition;
        final boolean deferred;

        Player(String id) {
            this.id = id;
            definition = resolvedController(id);
            deferred = deferredEntry(resources.getAsJsonObject("versions").get(id).getAsString());
        }

        @Override protected Layer createState(String name) { return new Layer(id, name, definition.states().get(name)); }
        @Override protected Viewer.Pose emptyPose() { return viewer.new Pose(); }
        @Override protected void blend(Viewer.Pose out, Viewer.Pose before, Viewer.Pose after, float progress) {
            out.blend(before, after, progress);
        }
        @Override protected void bindQueries(Layer layer) {
            viewer.query("anim_time", layer.time());
            viewer.query("any_animation_finished", layer.children.stream().anyMatch(c -> c.finished) ? 1 : 0);
            viewer.query("all_animations_finished", layer.children.stream().allMatch(c -> c.finished) ? 1 : 0);
        }
    }

    private final class Layer extends ActorPlayback.State<Viewer.Pose> {
        final String name;
        final AnimationController.State state;
        final List<Child> children = new ArrayList<>();
        private float previous;

        final AnimationEvents events;

        Layer(String id, String name, AnimationController.State state) {
            events = AnimationEvents.read(resources.getAsJsonObject("controllers").getAsJsonObject(id)
                    .getAsJsonObject("states").getAsJsonObject(name), true, 1024, 3600);
            this.name = name;
            this.state = state;
            for (var ref : state.animations()) children.add(new Child(Actor.this.name(ref.name(), false)));
        }

        @Override protected void restartChildren() {
            previous = 0;
            children.forEach(Child::reset);
        }

        @Override protected String transition() {
            viewer.query("anim_time", time());
            for (var edge : state.transitions()) if (engine.value(edge.condition()) != 0) return edge.target();
            return null;
        }

        @Override protected void enter() { state.entry().forEach(viewer::number); }
        @Override protected void exit() { state.exit().forEach(viewer::number); }
        @Override protected void effects() { viewer.events(events, -1, 0); }
        @Override protected float blendDuration() { return state.blend(); }
        @Override protected boolean shortestPath() { return state.shortestPath(); }

        @Override protected void sample(float weight, Viewer.Pose pose) {
            viewer.query("anim_time", time());
            var references = new ArrayList<ControllerPlayback.Weighted>();
            ControllerPlayback.sample(state, weight, engine, viewer::variable, references);
            for (int i = 0; i < references.size(); i++)
                children.get(i).play(time() - previous, references.get(i).weight(), pose);
            previous = time();
        }
    }
}
