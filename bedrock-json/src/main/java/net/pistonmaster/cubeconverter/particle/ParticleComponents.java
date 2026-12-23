/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Views of authored components. Expressions stay in the source tree until bound to a MoLang host. */
public record ParticleComponents(JsonObject components) {
    public enum RateKind { INSTANT, STEADY, MANUAL }
    public record Rate(RateKind kind, JsonElement count, JsonElement spawnRate, JsonElement maximum) {}
    public record Initialization(JsonElement creation, JsonElement update, JsonElement render) {}
    public record Spin(JsonElement rotation, JsonElement rotationRate) {}
    public record Dynamic(JsonElement acceleration, JsonElement drag, JsonElement rotationAcceleration,
                          JsonElement rotationDrag) {}
    public record Parametric(JsonElement position, JsonElement direction, JsonElement rotation) {
        public static Parametric read(JsonObject value) { return PARAMETRIC.decoder().decode(value); }
    }
    public record Plane(float a, float b, float c, float d) {}
    public record Trigger(String event, float minimumSpeed) {}
    public record Collision(JsonElement enabled, float drag, float restitution, float radius,
                            boolean expireOnContact, List<Trigger> events) {
        public static Collision read(JsonObject value) { return COLLISION.decoder().decode(value); }
    }

    public record ComponentType<T>(String name, JsonDecoder<T> decoder) {}

    private static final JsonCodec<Trigger> TRIGGER = JsonCodec.object(
            STRING.fieldOf("event", Trigger::event),
            FLOAT.normalized(speed -> Math.max(2F, speed)).fieldOf("min_speed", Trigger::minimumSpeed).defaulted(2F),
            Trigger::new);

    public static final ComponentType<Collision> COLLISION = new ComponentType<>("minecraft:particle_motion_collision",
            JsonCodec.object(
                    JSON.optionalFieldOf("enabled", Collision::enabled),
                    FLOAT.fieldOf("collision_drag", Collision::drag).defaulted(0F),
                    FLOAT.fieldOf("coefficient_of_restitution", Collision::restitution).defaulted(0F),
                    FLOAT.clamped(0F, .5F).fieldOf("collision_radius", Collision::radius).defaulted(0F),
                    BOOLEAN.fieldOf("expire_on_contact", Collision::expireOnContact).defaulted(false),
                    TRIGGER.singleOrList().fieldOf("events", Collision::events).defaulted(List.of()),
                    Collision::new));

    public static final ComponentType<Dynamic> DYNAMIC = new ComponentType<>("minecraft:particle_motion_dynamic",
            JsonCodec.object(
                    JSON.optionalFieldOf("linear_acceleration", Dynamic::acceleration),
                    JSON.optionalFieldOf("linear_drag_coefficient", Dynamic::drag),
                    JSON.optionalFieldOf("rotation_acceleration", Dynamic::rotationAcceleration),
                    JSON.optionalFieldOf("rotation_drag_coefficient", Dynamic::rotationDrag),
                    Dynamic::new));

    public static final ComponentType<Parametric> PARAMETRIC = new ComponentType<>("minecraft:particle_motion_parametric",
            JsonCodec.object(
                    JSON.optionalFieldOf("relative_position", Parametric::position),
                    JSON.optionalFieldOf("direction", Parametric::direction),
                    JSON.optionalFieldOf("rotation", Parametric::rotation),
                    Parametric::new));

    public static final ComponentType<Plane> KILL_PLANE = new ComponentType<>("minecraft:particle_kill_plane",
            JsonCodec.tuple(FLOAT, Plane::a, FLOAT, Plane::b, FLOAT, Plane::c, FLOAT, Plane::d, Plane::new));

    private static final JsonCodec<Initialization> INITIALIZATION = JsonCodec.object(
            JSON.optionalFieldOf("creation_expression", Initialization::creation),
            JSON.optionalFieldOf("per_update_expression", Initialization::update),
            JSON.optionalFieldOf("per_render_expression", Initialization::render),
            Initialization::new);

    public static final ComponentType<Initialization> EMITTER_INITIALIZATION =
            new ComponentType<>("minecraft:emitter_initialization", INITIALIZATION);
    public static final ComponentType<Initialization> PARTICLE_INITIALIZATION =
            new ComponentType<>("minecraft:particle_initialization", INITIALIZATION);
    public static final ComponentType<Spin> SPIN = new ComponentType<>("minecraft:particle_initial_spin",
            JsonCodec.object(JSON.optionalFieldOf("rotation", Spin::rotation),
                    JSON.optionalFieldOf("rotation_rate", Spin::rotationRate), Spin::new));

    private JsonInput input() { return new JsonInput(components, "$.particle_effect.components"); }

    public <T> T get(ComponentType<T> type) { return input().get(type.name(), type.decoder(), null); }

    private static final JsonDecoder<List<Rate>> RATES = JsonDecoder.variants(Map.of(
            "minecraft:emitter_rate_instant", in -> new Rate(RateKind.INSTANT, in.raw("num_particles"), null, null),
            "minecraft:emitter_rate_steady", in -> new Rate(RateKind.STEADY, null, in.raw("spawn_rate"), in.raw("max_particles")),
            "minecraft:emitter_rate_manual", in -> new Rate(RateKind.MANUAL, null, null, in.raw("max_particles"))));

    public List<Rate> rates() { return RATES.decode(input()); }

    public Initialization emitterInitialization() { return initialization(EMITTER_INITIALIZATION); }
    public Initialization particleInitialization() { return initialization(PARTICLE_INITIALIZATION); }

    private Initialization initialization(ComponentType<Initialization> type) {
        var value = get(type);
        return value == null ? new Initialization(null, null, null) : value;
    }

    public JsonElement initialSpeed() { return components.get("minecraft:particle_initial_speed"); }

    public Spin spin() {
        var value = get(SPIN);
        return value == null ? new Spin(null, null) : value;
    }

    public Dynamic dynamic() { return get(DYNAMIC); }
    public Parametric parametric() { return get(PARAMETRIC); }
    public Collision collision() { return get(COLLISION); }
    public Plane killPlane() { return get(KILL_PLANE); }

    public List<String> expireInBlocks() { return blocks("minecraft:particle_expire_if_in_blocks"); }
    public List<String> expireOutsideBlocks() { return blocks("minecraft:particle_expire_if_not_in_blocks"); }

    private List<String> blocks(String key) {
        return input().list(key, STRING);
    }

    public enum ShapeKind { POINT, CUSTOM, BOX, SPHERE, DISC, ENTITY_AABB }
    public enum Direction { CUSTOM, INWARDS, OUTWARDS }
    public enum Duration { ONCE, LOOPING, DEFAULT }

    public record Shape(ShapeKind kind, JsonElement offset, JsonElement halfDimensions, JsonElement radius,
                        JsonElement planeNormal, Direction direction, JsonElement vector, boolean surfaceOnly) {}
    public record EmitterLifetime(Duration kind, boolean hasExpression, JsonElement activeTime, JsonElement sleepTime,
                           JsonElement activation, JsonElement expiration) {}
    public record ParticleLifetime(JsonElement maximum, JsonElement expiration) {}
    public record LocalSpace(boolean position, boolean rotation, boolean velocity) {}
    public record Billboard(JsonElement size, String facing, JsonElement direction, JsonElement uv,
                            JsonElement uvSize, JsonElement textureWidth, JsonElement textureHeight,
                            JsonElement flipbook) {}
    public record Flipbook(JsonElement base, JsonElement size, JsonElement step, JsonElement maxFrame,
                           JsonElement framesPerSecond, JsonElement stretch, JsonElement loop) {
        public static final JsonCodec<Flipbook> CODEC = JsonCodec.object(
                JSON.optionalFieldOf("base_UV", Flipbook::base),
                JSON.optionalFieldOf("size_UV", Flipbook::size),
                JSON.optionalFieldOf("step_UV", Flipbook::step),
                JSON.optionalFieldOf("max_frame", Flipbook::maxFrame),
                JSON.optionalFieldOf("frames_per_second", Flipbook::framesPerSecond),
                JSON.optionalFieldOf("stretch_to_lifetime", Flipbook::stretch),
                JSON.optionalFieldOf("loop", Flipbook::loop), Flipbook::new);

        public static Flipbook read(JsonObject value) { return CODEC.decode(value); }
    }

    public record Stop(float time, JsonElement color) {}
    public record Tint(List<Stop> stops, JsonElement interpolant) {
        private static final JsonDecoder<List<Stop>> GRADIENT = Timeline.ordered(
                BedrockCodecs.FLOAT_KEY, JSON, (key, time, value) -> new Stop(time, value))
                .when(JsonElement::isJsonObject, in -> {
                    int span = Math.max(1, in.array().size() - 1);
                    return JSON.indexedList((i, value) -> new Stop((float) i / span, value)).decode(in);
                }).validate(stops -> !stops.isEmpty(), "Missing tint gradient");

        public static final JsonDecoder<Tint> DECODER = JsonDecoder.recordOf(
                GRADIENT.required("gradient"), JSON.optional("interpolant"), Tint::new)
                .when(JsonElement::isJsonObject, in -> new Tint(List.of(new Stop(0, in.value())), null));

        public static Tint read(JsonElement color) { return DECODER.decode(color); }
    }

    private static final JsonDecoder<Shape> SHAPE = shapes();

    private static JsonDecoder<Shape> shapes() {
        var cases = new LinkedHashMap<String, JsonDecoder<Shape>>();
        for (var kind : ShapeKind.values()) {
            String name = "minecraft:emitter_shape_" + kind.name().toLowerCase(Locale.ROOT);
            cases.put(name, shapeDecoder(kind));
        }
        return JsonDecoder.exclusive(cases, () -> new Shape(ShapeKind.POINT, null, null, null, null, Direction.CUSTOM, null, false));
    }

    public Shape shape() {
        return SHAPE.decode(input());
    }

    private record Emission(Direction mode, JsonElement vector) {}

    private static JsonDecoder<Shape> shapeDecoder(ShapeKind kind) {
        boolean point = kind == ShapeKind.POINT || kind == ShapeKind.CUSTOM;
        var fallback = new Emission(point ? Direction.CUSTOM : Direction.OUTWARDS, null);
        var direction = JSON.map(value -> new Emission(Direction.CUSTOM, value)).when(JsonElement::isJsonArray,
                in -> {
                    if (point) throw in.expected("direction vector");
                    return switch (STRING.decode(in)) {
                        case "inwards" -> new Emission(Direction.INWARDS, null);
                        case "outwards" -> new Emission(Direction.OUTWARDS, null);
                        default -> throw in.expected("inwards or outwards");
                    };
                });
        var dimensions = kind == ShapeKind.BOX ? JSON.required("half_dimensions") : JSON.optional("half_dimensions");
        return JsonDecoder.object(in -> {
            var emission = in.get("direction", direction, fallback);
            return new Shape(kind, in.raw("offset"), dimensions.decode(in), in.raw("radius"),
                    in.raw("plane_normal"), emission.mode, emission.vector, in.flag("surface_only"));
        });
    }

    private record Interval(Duration kind, JsonElement active, JsonElement sleep) {
        static JsonDecoder<Interval> decoder(Duration kind) {
            return in -> new Interval(kind, in.raw("active_time"), in.raw("sleep_time"));
        }
    }

    private static final JsonDecoder<Interval> INTERVAL = JsonDecoder.exclusive(Map.of(
            "minecraft:emitter_lifetime_once", Interval.decoder(Duration.ONCE),
            "minecraft:emitter_lifetime_looping", Interval.decoder(Duration.LOOPING)),
            () -> new Interval(Duration.DEFAULT, null, null));

    private record LifetimeExpressions(JsonElement activation, JsonElement expiration) {}

    private static final JsonDecoder<LifetimeExpressions> EXPRESSIONS = JsonDecoder.recordOf(
            JSON.optional("activation_expression"), JSON.optional("expiration_expression"), LifetimeExpressions::new);
    public static final JsonDecoder<EmitterLifetime> EMITTER_LIFETIME = JsonDecoder.recordOf(INTERVAL,
            EXPRESSIONS.optional("minecraft:emitter_lifetime_expression"), (duration, expressions) ->
                    new EmitterLifetime(duration.kind, expressions != null, duration.active, duration.sleep,
                            expressions == null ? null : expressions.activation, expressions == null ? null : expressions.expiration));
    public static final JsonDecoder<ParticleLifetime> PARTICLE_LIFETIME = JsonDecoder.recordOf(
            JSON.optional("max_lifetime"), JSON.optional("expiration_expression"), ParticleLifetime::new);

    public EmitterLifetime emitterLifetime() { return EMITTER_LIFETIME.decode(input()); }

    public ParticleLifetime particleLifetime() {
        return PARTICLE_LIFETIME.decode(input().objectOrEmpty("minecraft:particle_lifetime_expression"));
    }

    public LocalSpace localSpace() {
        var in = input().objectOrEmpty("minecraft:emitter_local_space");
        return new LocalSpace(in.flag("position"), in.flag("rotation"), in.flag("velocity"));
    }

    public static final JsonDecoder<Billboard> BILLBOARD = JsonDecoder.object(in -> {
        var uv = in.objectOrEmpty("uv");
        return new Billboard(in.raw("size"), in.text("facing_camera_mode"), in.raw("direction"),
                uv.raw("uv"), uv.raw("uv_size"), uv.raw("texture_width"), uv.raw("texture_height"), uv.raw("flipbook"));
    });

    public static Billboard billboard(JsonObject value) { return BILLBOARD.decode(value); }
}
