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
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;
import org.joml.Vector3fc;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static net.pistonmaster.cubeconverter.animation.ExpressionCodec.SCALAR;
import static net.pistonmaster.cubeconverter.animation.ExpressionCodec.VEC3;
import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Views of authored components. The host compiles scripts and supplies evaluation defaults. */
public record ParticleComponents(JsonObject components) {
    public enum RateKind { INSTANT, STEADY, MANUAL }
    public record Rate(RateKind kind, Expression count, Expression spawnRate, Expression maximum) {}
    public record Initialization(Expression creation, Expression update, Expression render) {}
    public record Spin(Expression rotation, Expression rotationRate) {}
    public record Dynamic(List<Expression> acceleration, Expression drag, Expression rotationAcceleration,
                          Expression rotationDrag) {}
    public record Parametric(List<Expression> position, List<Expression> direction, Expression rotation) {
        public static Parametric read(JsonObject value) { return PARAMETRIC.decoder().decode(value); }
    }
    public record Plane(float a, float b, float c, float d) {
        /** Bedrock assigns points on the plane to the nonpositive side. */
        public boolean crossed(Vector3fc previous, Vector3fc current) {
            float before = evaluate(previous);
            float after = evaluate(current);
            return before <= 0 && after > 0 || before > 0 && after <= 0;
        }

        private float evaluate(Vector3fc point) {
            return a * point.x() + b * point.y() + c * point.z() + d;
        }
    }
    public record Trigger(String event, float minimumSpeed) {}
    public record Collision(Expression enabled, float drag, float restitution, float radius,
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
                    ExpressionCodec.FLAG.optionalFieldOf("enabled", Collision::enabled),
                    FLOAT.fieldOf("collision_drag", Collision::drag).defaulted(0F),
                    FLOAT.fieldOf("coefficient_of_restitution", Collision::restitution).defaulted(0F),
                    FLOAT.clamped(0F, .5F).fieldOf("collision_radius", Collision::radius).defaulted(0F),
                    BOOLEAN.fieldOf("expire_on_contact", Collision::expireOnContact).defaulted(false),
                    TRIGGER.singleOrList().fieldOf("events", Collision::events).defaulted(List.of()),
                    Collision::new));

    public static final ComponentType<Dynamic> DYNAMIC = new ComponentType<>("minecraft:particle_motion_dynamic",
            JsonCodec.object(
                    VEC3.optionalFieldOf("linear_acceleration", Dynamic::acceleration),
                    SCALAR.optionalFieldOf("linear_drag_coefficient", Dynamic::drag),
                    SCALAR.optionalFieldOf("rotation_acceleration", Dynamic::rotationAcceleration),
                    SCALAR.optionalFieldOf("rotation_drag_coefficient", Dynamic::rotationDrag),
                    Dynamic::new));

    public static final ComponentType<Parametric> PARAMETRIC = new ComponentType<>("minecraft:particle_motion_parametric",
            JsonCodec.object(
                    VEC3.optionalFieldOf("relative_position", Parametric::position),
                    VEC3.optionalFieldOf("direction", Parametric::direction),
                    SCALAR.optionalFieldOf("rotation", Parametric::rotation),
                    Parametric::new));

    public static final ComponentType<Plane> KILL_PLANE = new ComponentType<>("minecraft:particle_kill_plane",
            JsonCodec.tuple(FLOAT, Plane::a, FLOAT, Plane::b, FLOAT, Plane::c, FLOAT, Plane::d, Plane::new));

    private static final JsonCodec<Initialization> INITIALIZATION = JsonCodec.object(
            SCALAR.optionalFieldOf("creation_expression", Initialization::creation),
            SCALAR.optionalFieldOf("per_update_expression", Initialization::update),
            SCALAR.optionalFieldOf("per_render_expression", Initialization::render),
            Initialization::new);

    public static final ComponentType<Initialization> EMITTER_INITIALIZATION =
            new ComponentType<>("minecraft:emitter_initialization", INITIALIZATION);
    public static final ComponentType<Initialization> PARTICLE_INITIALIZATION =
            new ComponentType<>("minecraft:particle_initialization", INITIALIZATION);
    public static final ComponentType<Spin> SPIN = new ComponentType<>("minecraft:particle_initial_spin",
            JsonCodec.object(SCALAR.optionalFieldOf("rotation", Spin::rotation),
                    SCALAR.optionalFieldOf("rotation_rate", Spin::rotationRate), Spin::new));

    private JsonInput input() { return new JsonInput(components, "$.particle_effect.components"); }

    public <T> T get(ComponentType<T> type) { return input().get(type.name(), type.decoder(), null); }

    private static final JsonDecoder<List<Rate>> RATES = JsonDecoder.variants(Map.of(
            "minecraft:emitter_rate_instant", in -> new Rate(RateKind.INSTANT, in.get("num_particles", SCALAR, null), null, null),
            "minecraft:emitter_rate_steady", in -> new Rate(RateKind.STEADY, null, in.get("spawn_rate", SCALAR, null), in.get("max_particles", SCALAR, null)),
            "minecraft:emitter_rate_manual", in -> new Rate(RateKind.MANUAL, null, null, in.get("max_particles", SCALAR, null))));

    public List<Rate> rates() { return RATES.decode(input()); }

    public Initialization emitterInitialization() { return initialization(EMITTER_INITIALIZATION); }
    public Initialization particleInitialization() { return initialization(PARTICLE_INITIALIZATION); }

    private Initialization initialization(ComponentType<Initialization> type) {
        var value = get(type);
        return value == null ? new Initialization(null, null, null) : value;
    }

    public record Speed(List<Expression> values, boolean vector) {}
    private static final JsonDecoder<Speed> SPEED = VEC3.map(values -> new Speed(values, true))
            .when(JsonElement::isJsonArray, SCALAR.map(value -> new Speed(List.of(value), false)));

    public Speed initialSpeed() { return input().get("minecraft:particle_initial_speed", SPEED, null); }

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

    public record Shape(ShapeKind kind, List<Expression> offset, List<Expression> halfDimensions, Expression radius,
                        List<Expression> planeNormal, Direction direction, List<Expression> vector, boolean surfaceOnly) {}
    public record EmitterLifetime(Duration kind, boolean hasExpression, Expression activeTime, Expression sleepTime,
                           Expression activation, Expression expiration) {}
    public record ParticleLifetime(Expression maximum, Expression expiration) {}
    public record LocalSpace(boolean position, boolean rotation, boolean velocity) {}
    public record Stop(float time, List<Expression> color) {}
    public record Tint(List<Stop> stops, Expression interpolant) {
        private static final JsonDecoder<List<Stop>> GRADIENT = Timeline.ordered(
                BedrockCodecs.FLOAT_KEY, ExpressionCodec.COLOR, (key, time, value) -> new Stop(time, value))
                .when(JsonElement::isJsonObject, in -> {
                    int span = Math.max(1, in.array().size() - 1);
                    return ExpressionCodec.COLOR.indexedList((i, value) -> new Stop((float) i / span, value)).decode(in);
                }).validate(stops -> !stops.isEmpty(), "Missing tint gradient");

        public static final JsonDecoder<Tint> DECODER = JsonDecoder.recordOf(
                GRADIENT.required("gradient"), SCALAR.optional("interpolant"), Tint::new)
                .when(JsonElement::isJsonObject, in -> new Tint(List.of(new Stop(0, ExpressionCodec.COLOR.decode(in))), null));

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

    private record Emission(Direction mode, List<Expression> vector) {}

    private static JsonDecoder<Shape> shapeDecoder(ShapeKind kind) {
        boolean point = kind == ShapeKind.POINT || kind == ShapeKind.CUSTOM;
        var fallback = new Emission(point ? Direction.CUSTOM : Direction.OUTWARDS, null);
        var direction = VEC3.map(value -> new Emission(Direction.CUSTOM, value)).when(JsonElement::isJsonArray,
                in -> {
                    if (point) throw in.expected("direction vector");
                    return switch (STRING.decode(in)) {
                        case "inwards" -> new Emission(Direction.INWARDS, null);
                        case "outwards" -> new Emission(Direction.OUTWARDS, null);
                        default -> throw in.expected("inwards or outwards");
                    };
                });
        var dimensions = kind == ShapeKind.BOX ? VEC3.required("half_dimensions") : VEC3.optional("half_dimensions");
        return JsonDecoder.object(in -> {
            var emission = in.get("direction", direction, fallback);
            return new Shape(kind, in.get("offset", VEC3, null), dimensions.decode(in), in.get("radius", SCALAR, null),
                    in.get("plane_normal", ExpressionCodec.NORMAL, null), emission.mode, emission.vector, in.flag("surface_only"));
        });
    }

    private record Interval(Duration kind, Expression active, Expression sleep) {
        static JsonDecoder<Interval> decoder(Duration kind) {
            return in -> new Interval(kind, in.get("active_time", SCALAR, null), in.get("sleep_time", SCALAR, null));
        }
    }

    private static final JsonDecoder<Interval> INTERVAL = JsonDecoder.exclusive(Map.of(
            "minecraft:emitter_lifetime_once", Interval.decoder(Duration.ONCE),
            "minecraft:emitter_lifetime_looping", Interval.decoder(Duration.LOOPING)),
            () -> new Interval(Duration.DEFAULT, null, null));

    private record LifetimeExpressions(Expression activation, Expression expiration) {}

    private static final JsonDecoder<LifetimeExpressions> EXPRESSIONS = JsonDecoder.recordOf(
            SCALAR.optional("activation_expression"), SCALAR.optional("expiration_expression"), LifetimeExpressions::new);
    public static final JsonDecoder<EmitterLifetime> EMITTER_LIFETIME = JsonDecoder.recordOf(INTERVAL,
            EXPRESSIONS.optional("minecraft:emitter_lifetime_expression"), (duration, expressions) ->
                    new EmitterLifetime(duration.kind, expressions != null, duration.active, duration.sleep,
                            expressions == null ? null : expressions.activation, expressions == null ? null : expressions.expiration));
    public static final JsonDecoder<ParticleLifetime> PARTICLE_LIFETIME = JsonDecoder.recordOf(
            SCALAR.optional("max_lifetime"), SCALAR.optional("expiration_expression"), ParticleLifetime::new);

    public EmitterLifetime emitterLifetime() { return EMITTER_LIFETIME.decode(input()); }

    public ParticleLifetime particleLifetime() {
        return PARTICLE_LIFETIME.decode(input().objectOrEmpty("minecraft:particle_lifetime_expression"));
    }

    public LocalSpace localSpace() {
        var in = input().objectOrEmpty("minecraft:emitter_local_space");
        return new LocalSpace(in.flag("position"), in.flag("rotation"), in.flag("velocity"));
    }

    public ParticleBillboard billboard() {
        return ParticleBillboard.DECODER.decode(input().objectOrEmpty("minecraft:particle_appearance_billboard"));
    }
}
