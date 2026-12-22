package net.pistonmaster.cubeconverter.data.bedrock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import lombok.Builder;
import lombok.Singular;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import static net.pistonmaster.cubeconverter.util.GsonUtil.*;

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

    public record AnimationController(String alias, String identifier) {
        public static List<AnimationController> parse(final JsonArray array) {
            if (array == null) {
                return List.of();
            }
            final List<AnimationController> controllers = new ArrayList<>();
            for (final JsonElement element : array) {
                if (!element.isJsonObject()) {
                    continue;
                }
                for (final var entry : element.getAsJsonObject().entrySet()) {
                    if (entry.getValue().isJsonPrimitive() && entry.getValue().getAsJsonPrimitive().isString()) {
                        controllers.add(new AnimationController(entry.getKey(), entry.getValue().getAsString()));
                    }
                }
            }
            return List.copyOf(controllers);
        }
    }

    public record RenderController(String identifier, String condition) {
        public static List<RenderController> parse(final JsonArray array) {
            if (array == null) {
                return List.of();
            }

            final List<RenderController> list = new ArrayList<>();
            for (JsonElement element : array) {
                if (element.isJsonObject()) {
                    for (final String elementName : element.getAsJsonObject().keySet()) {
                        final JsonElement element1 = element.getAsJsonObject().get(elementName);
                        if (!element1.isJsonPrimitive()) {
                            continue;
                        }

                        list.add(new RenderController(elementName, element1.getAsString()));
                    }
                } else {
                    list.add(new RenderController(element.getAsString(), ""));
                }
            }

            return List.copyOf(list);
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
        }

        public record Animate(String name, String expression) {
            private static List<Animate> parse(final JsonArray array) {
                if (array == null) {
                    return List.of();
                }

                final List<Animate> animates = new ArrayList<>();

                for (final JsonElement element : array) {
                    if (!element.isJsonObject()) {
                        animates.add(new Animate(element.getAsString(), ""));
                        continue;
                    }

                    final JsonObject object = element.getAsJsonObject();
                    for (final String elementName : object.keySet()) {
                        animates.add(new Animate(elementName, object.get(elementName).getAsString()));
                    }
                }

                return animates;
            }
        }

        public static Scripts parse(final JsonObject object) {
            final JsonElement setup = object.get("initialize");
            final List<String> initialize = setup instanceof JsonArray lines ? arrayToList(lines) : expressions(setup);
            final List<String> preAnimation = expressions(object.get("pre_animation"));
            final Scale scale = new Scale(getOrDefault(object.get("scale"), "1"), axis(object, "X"),
                    axis(object, "Y"), axis(object, "Z"));
            final List<Animate> animates = Animate.parse(object.getAsJsonArray("animate"));
            return new Scripts(initialize, preAnimation, scale, animates, expressions(object.get("parent_setup")),
                    BedrockEntityOptions.entries(object.get("variables")), BedrockEntityOptions.value(object, "hide_held_items"),
                    BedrockEntityOptions.value(object, "should_update_bones_and_effects_offscreen"),
                    BedrockEntityOptions.value(object, "should_update_effects_offscreen"));
        }

        private static String axis(JsonObject object, String axis) {
            String key = "scale" + axis;
            return getOrDefault(object.get(object.has(key) ? key : key.toLowerCase(Locale.ROOT)), "1");
        }

        private static List<String> expressions(final JsonElement element) {
            if (element == null) {
                return List.of();
            }
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                return List.of(element.getAsString());
            }
            if (!element.isJsonArray()) {
                return List.of();
            }
            final List<String> expressions = new ArrayList<>();
            for (final JsonElement expression : element.getAsJsonArray()) {
                if (expression.isJsonPrimitive() && expression.getAsJsonPrimitive().isString()) {
                    expressions.add(expression.getAsString());
                }
            }
            return List.copyOf(expressions);
        }
    }
}
