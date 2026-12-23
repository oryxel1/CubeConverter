package net.pistonmaster.cubeconverter.data.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import lombok.Builder;
import lombok.Singular;
import net.pistonmaster.cubeconverter.animation.MolangCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

public abstract sealed class BedrockActorData permits BedrockEntityData, BedrockAttachableData {
    private final String identifier;
    private final Scripts scripts;
    private final List<RenderController> controllers;
    private final List<AnimationController> animationControllers;
    private final BedrockEntityOptions options;
    private final ResourceBindings resources;

    BedrockActorData(ActorBuilder<?> builder) {
        identifier = builder.identifier;
        scripts = builder.scripts;
        controllers = List.copyOf(builder.controllers);
        animationControllers = List.copyOf(builder.animationControllers);
        options = builder.options;
        resources = new ResourceBindings(builder.materials, builder.animations, builder.textures, builder.geometries);
    }

    public String identifier() { return identifier; }
    public Scripts scripts() { return scripts; }
    public List<RenderController> controllers() { return controllers; }
    public List<AnimationController> animationControllers() { return animationControllers; }
    public BedrockEntityOptions options() { return options; }
    public ResourceBindings resources() { return resources; }

    public record ResourceBindings(Map<String, String> materials, Map<String, String> animations,
                                   Map<String, String> textures, Map<String, String> geometries) {
        public ResourceBindings {
            materials = snapshot(materials);
            animations = snapshot(animations);
            textures = snapshot(textures);
            geometries = snapshot(geometries);
        }

        // The first alias wins when multiple names resolve to the same resource.
        private static Map<String, String> snapshot(Map<String, String> values) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }

    public static final class ActorBuilder<T extends BedrockActorData> {
        private final String identifier;
        private final Function<ActorBuilder<T>, T> factory;
        private Scripts scripts = Scripts.EMPTY;
        private List<RenderController> controllers = List.of();
        private List<AnimationController> animationControllers = List.of();
        private BedrockEntityOptions options = BedrockEntityOptions.EMPTY;
        private final Map<String, String> materials = new LinkedHashMap<>();
        private final Map<String, String> animations = new LinkedHashMap<>();
        private final Map<String, String> textures = new LinkedHashMap<>();
        private final Map<String, String> geometries = new LinkedHashMap<>();

        ActorBuilder(String identifier, Function<ActorBuilder<T>, T> factory) {
            this.identifier = Objects.requireNonNull(identifier);
            this.factory = factory;
        }

        public ActorBuilder<T> scripts(Scripts value) {
            scripts = Objects.requireNonNull(value);
            return this;
        }

        public ActorBuilder<T> controllers(List<RenderController> value) {
            controllers = Objects.requireNonNull(value);
            return this;
        }

        public ActorBuilder<T> animationControllers(List<AnimationController> value) {
            animationControllers = Objects.requireNonNull(value);
            return this;
        }

        public ActorBuilder<T> options(BedrockEntityOptions value) {
            options = Objects.requireNonNull(value);
            return this;
        }

        public ActorBuilder<T> material(String alias, String value) {
            materials.put(alias, value);
            return this;
        }

        public ActorBuilder<T> materials(Map<String, String> values) {
            materials.putAll(values);
            return this;
        }

        public ActorBuilder<T> animation(String alias, String value) {
            animations.put(alias, value);
            return this;
        }

        public ActorBuilder<T> animations(Map<String, String> values) {
            animations.putAll(values);
            return this;
        }

        public ActorBuilder<T> texture(String alias, String value) {
            textures.put(alias, value);
            return this;
        }

        public ActorBuilder<T> textures(Map<String, String> values) {
            textures.putAll(values);
            return this;
        }

        public ActorBuilder<T> geometry(String alias, String value) {
            geometries.put(alias, value);
            return this;
        }

        public ActorBuilder<T> geometries(Map<String, String> values) {
            geometries.putAll(values);
            return this;
        }

        public T build() {
            return factory.apply(this);
        }
    }

    private static boolean string(JsonElement value) {
        return value instanceof JsonPrimitive primitive && primitive.isString();
    }

    public record AnimationController(String alias, String identifier) {
        public static final JsonDecoder<List<AnimationController>> DECODER = JsonDecoder.flatten(
                JsonCodecs.STRING.entries(BedrockActorData::string, AnimationController::new)
                        .when(JsonElement::isJsonObject, in -> List.of()));

        public static List<AnimationController> parse(JsonArray array) {
            return array == null ? List.of() : DECODER.decode(array);
        }
    }

    public record RenderController(String identifier, String condition) {
        public static final JsonDecoder<List<RenderController>> DECODER = MolangCodecs.bindings(RenderController::new, true);

        public static List<RenderController> parse(JsonArray array) {
            return array == null ? List.of() : DECODER.decode(array);
        }
    }

    @Builder
    public record Scripts(@Singular("initialization") List<String> initialize,
                          @Singular("preAnimationLine") List<String> preAnimation, Scale scale,
                          @Singular("animate") List<Animate> animates,
                          @Singular("parentSetupLine") List<String> parentSetup,
                          @Singular("variable") Map<String, String> variables, String hideHeldItems,
                          String shouldUpdateBonesAndEffectsOffscreen, String shouldUpdateEffectsOffscreen) {
        public static final Scripts EMPTY = builder().build();

        public static class ScriptsBuilder {
            private Scale scale = new Scale("1", "1", "1", "1");
        }

        public Scripts {
            initialize = List.copyOf(initialize);
            preAnimation = List.copyOf(preAnimation);
            animates = List.copyOf(animates);
            parentSetup = List.copyOf(parentSetup);
            variables = Map.copyOf(variables);
        }

        public record Scale(String scale, String scaleX, String scaleY, String scaleZ) {
            public static final JsonCodec<Scale> CODEC = JsonCodec.object(
                    MolangCodecs.EXPRESSION.fieldOf("scale", Scale::scale).defaulted("1"),
                    MolangCodecs.EXPRESSION.fieldOf("scaleX", Scale::scaleX).aliases("scalex").defaulted("1"),
                    MolangCodecs.EXPRESSION.fieldOf("scaleY", Scale::scaleY).aliases("scaley").defaulted("1"),
                    MolangCodecs.EXPRESSION.fieldOf("scaleZ", Scale::scaleZ).aliases("scalez").defaulted("1"), Scale::new);
        }

        public record Animate(String name, String expression) {
            private static final JsonDecoder<List<Animate>> DECODER = MolangCodecs.bindings(Animate::new, false);
        }

        public static final JsonDecoder<Scripts> DECODER = JsonDecoder.object(in -> new Scripts(
                in.get("initialize", MolangCodecs.INITIALIZE, List.of()),
                in.get("pre_animation", MolangCodecs.SCRIPT, List.of()), Scale.CODEC.decode(in),
                in.get("animate", Animate.DECODER, List.of()), in.get("parent_setup", MolangCodecs.SCRIPT, List.of()),
                in.get("variables", BedrockEntityOptions.ENTRIES, Map.of()), in.get("hide_held_items", BedrockEntityOptions.VALUE, null),
                in.get("should_update_bones_and_effects_offscreen", BedrockEntityOptions.VALUE, null),
                in.get("should_update_effects_offscreen", BedrockEntityOptions.VALUE, null)));

        public static Scripts parse(JsonObject object) { return DECODER.decode(object); }
    }
}
