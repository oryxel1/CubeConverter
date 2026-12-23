package net.pistonmaster.cubeconverter.resource;

import net.pistonmaster.cubeconverter.animation.AnimationClip;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.animation.AnimationGraph;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;

import java.util.Map;

/** Resolve only the controller and clip references used by an actor. Playback state belongs to each instance. */
public record PackAnimations(ResourceIndex<AnimationClip> clips, ResourceIndex<AnimationController> controllers) {
    public AnimationGraph<AnimationController, AnimationClip, RuntimeException> bind(BedrockActorData actor) {
        return bind(actor.resources().animations());
    }

    public AnimationGraph<AnimationController, AnimationClip, RuntimeException> bind(Map<String, String> aliases) {
        return new AnimationGraph<>(aliases) {
            protected boolean isController(String name) { return controllers.names().contains(name); }
            protected AnimationController controller(String name) { return controllers.get(name); }
            protected AnimationClip clip(String name) { return clips.get(name); }
            protected Iterable<String> references(AnimationController controller) {
                return controller.states().values().stream().flatMap(state -> state.animations().stream())
                        .map(AnimationController.Reference::name).toList();
            }
        };
    }
}
