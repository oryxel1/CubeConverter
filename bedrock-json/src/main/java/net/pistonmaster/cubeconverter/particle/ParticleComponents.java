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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;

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
            field("event", STRING, Trigger::event),
            field("min_speed", FLOAT.normalized(speed -> Math.max(2F, speed)), Trigger::minimumSpeed).defaulted(2F),
            Trigger::new);

    public static final ComponentType<Collision> COLLISION = new ComponentType<>("minecraft:particle_motion_collision",
            JsonCodec.object(
                    field("enabled", JSON, Collision::enabled).optional(),
                    field("collision_drag", FLOAT, Collision::drag).defaulted(0F),
                    field("coefficient_of_restitution", FLOAT, Collision::restitution).defaulted(0F),
                    field("collision_radius", clamped(0, .5F), Collision::radius).defaulted(0F),
                    field("expire_on_contact", BOOLEAN, Collision::expireOnContact).defaulted(false),
                    field("events", TRIGGER.singleOrList(), Collision::events).defaulted(List.of()),
                    Collision::new));

    public static final ComponentType<Dynamic> DYNAMIC = new ComponentType<>("minecraft:particle_motion_dynamic",
            JsonCodec.object(
                    field("linear_acceleration", JSON, Dynamic::acceleration).optional(),
                    field("linear_drag_coefficient", JSON, Dynamic::drag).optional(),
                    field("rotation_acceleration", JSON, Dynamic::rotationAcceleration).optional(),
                    field("rotation_drag_coefficient", JSON, Dynamic::rotationDrag).optional(),
                    Dynamic::new));

    public static final ComponentType<Parametric> PARAMETRIC = new ComponentType<>("minecraft:particle_motion_parametric",
            JsonCodec.object(
                    field("relative_position", JSON, Parametric::position).optional(),
                    field("direction", JSON, Parametric::direction).optional(),
                    field("rotation", JSON, Parametric::rotation).optional(),
                    Parametric::new));

    public static final ComponentType<Plane> KILL_PLANE = new ComponentType<>("minecraft:particle_kill_plane",
            JsonCodec.tuple(FLOAT, Plane::a, FLOAT, Plane::b, FLOAT, Plane::c, FLOAT, Plane::d, Plane::new));

    private static final JsonCodec<Initialization> INITIALIZATION = JsonCodec.object(
            field("creation_expression", JSON, Initialization::creation).optional(),
            field("per_update_expression", JSON, Initialization::update).optional(),
            field("per_render_expression", JSON, Initialization::render).optional(),
            Initialization::new);

    public static final ComponentType<Initialization> EMITTER_INITIALIZATION =
            new ComponentType<>("minecraft:emitter_initialization", INITIALIZATION);
    public static final ComponentType<Initialization> PARTICLE_INITIALIZATION =
            new ComponentType<>("minecraft:particle_initialization", INITIALIZATION);
    public static final ComponentType<Spin> SPIN = new ComponentType<>("minecraft:particle_initial_spin",
            JsonCodec.object(field("rotation", JSON, Spin::rotation).optional(),
                    field("rotation_rate", JSON, Spin::rotationRate).optional(), Spin::new));

    public <T> T get(ComponentType<T> type) {
        return new JsonInput(components, "$.particle_effect.components").get(type.name(), type.decoder(), null);
    }

    /** Preserve declaration order when an effect supplies multiple rate components. */
    public List<Rate> rates() {
        var result = new ArrayList<Rate>();
        for (var entry : components.entrySet()) {
            switch (entry.getKey()) {
                case "minecraft:emitter_rate_instant" ->
                        result.add(new Rate(RateKind.INSTANT, entry.getValue().getAsJsonObject().get("num_particles"), null, null));
                case "minecraft:emitter_rate_steady" -> {
                    var value = entry.getValue().getAsJsonObject();
                    result.add(new Rate(RateKind.STEADY, null, value.get("spawn_rate"), value.get("max_particles")));
                }
                case "minecraft:emitter_rate_manual" ->
                        result.add(new Rate(RateKind.MANUAL, null, null, entry.getValue().getAsJsonObject().get("max_particles")));
            }
        }
        return List.copyOf(result);
    }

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
        return new JsonInput(components, "$.particle_effect.components").get(key, STRING.list(), List.of());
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
        public static Flipbook read(JsonObject value) {
            return new Flipbook(value.get("base_UV"), value.get("size_UV"), value.get("step_UV"),
                    value.get("max_frame"), value.get("frames_per_second"), value.get("stretch_to_lifetime"), value.get("loop"));
        }
    }

    public record Stop(float time, JsonElement color) {}
    public record Tint(List<Stop> stops, JsonElement interpolant) {
        public static Tint read(JsonElement color) {
            if (!(color instanceof JsonObject object)) return new Tint(List.of(new Stop(0, color)), null);
            var stops = new ArrayList<Stop>();
            var gradient = object.get("gradient");
            if (gradient instanceof JsonArray values) {
                for (int i = 0; i < values.size(); i++)
                    stops.add(new Stop((float) i / Math.max(1, values.size() - 1), values.get(i)));
            } else if (gradient instanceof JsonObject values) {
                for (var entry : values.entrySet()) {
                    float time = Float.parseFloat(entry.getKey());
                    if (!Float.isFinite(time)) throw new IllegalArgumentException("Invalid tint stop");
                    stops.add(new Stop(time, entry.getValue()));
                }
                stops.sort(Comparator.comparingDouble(Stop::time));
            }
            if (stops.isEmpty()) throw new IllegalArgumentException("Missing tint gradient");
            return new Tint(List.copyOf(stops), object.get("interpolant"));
        }
    }

    public Shape shape() {
        ShapeKind kind = null;
        JsonObject value = new JsonObject();
        for (var candidate : ShapeKind.values()) {
            String name = "minecraft:emitter_shape_" + candidate.name().toLowerCase(Locale.ROOT);
            if (!components.has(name)) continue;
            if (kind != null) throw new IllegalArgumentException("Ambiguous emitter shape");
            kind = candidate;
            value = components.getAsJsonObject(name);
        }
        if (kind == null) kind = ShapeKind.POINT;
        var direction = value.get("direction");
        boolean point = kind == ShapeKind.POINT || kind == ShapeKind.CUSTOM;
        Direction mode;
        if (direction == null) mode = point ? Direction.CUSTOM : Direction.OUTWARDS;
        else if (direction.isJsonArray()) mode = Direction.CUSTOM;
        else if (!point && direction.isJsonPrimitive()) mode = switch (direction.getAsString()) {
            case "inwards" -> Direction.INWARDS;
            case "outwards" -> Direction.OUTWARDS;
            default -> throw new IllegalArgumentException("Invalid emitter direction");
        };
        else throw new IllegalArgumentException("Invalid emitter direction");
        if (kind == ShapeKind.BOX && !value.has("half_dimensions"))
            throw new IllegalArgumentException("Missing box half dimensions");
        return new Shape(kind, value.get("offset"), value.get("half_dimensions"), value.get("radius"),
                value.get("plane_normal"), mode, mode == Direction.CUSTOM ? direction : null, flag(value, "surface_only"));
    }

    public EmitterLifetime emitterLifetime() {
        var once = components.getAsJsonObject("minecraft:emitter_lifetime_once");
        var looping = components.getAsJsonObject("minecraft:emitter_lifetime_looping");
        if (once != null && looping != null) throw new IllegalArgumentException("Ambiguous emitter duration");
        var duration = once != null ? once : looping;
        var expression = components.getAsJsonObject("minecraft:emitter_lifetime_expression");
        return new EmitterLifetime(once != null ? Duration.ONCE : looping != null ? Duration.LOOPING : Duration.DEFAULT, expression != null,
                duration == null ? null : duration.get("active_time"), duration == null ? null : duration.get("sleep_time"),
                expression == null ? null : expression.get("activation_expression"),
                expression == null ? null : expression.get("expiration_expression"));
    }

    public ParticleLifetime particleLifetime() {
        var value = components.getAsJsonObject("minecraft:particle_lifetime_expression");
        return value == null ? new ParticleLifetime(null, null)
                : new ParticleLifetime(value.get("max_lifetime"), value.get("expiration_expression"));
    }

    public LocalSpace localSpace() {
        var value = components.getAsJsonObject("minecraft:emitter_local_space");
        return new LocalSpace(flag(value, "position"), flag(value, "rotation"), flag(value, "velocity"));
    }

    public static Billboard billboard(JsonObject value) {
        var uv = value.getAsJsonObject("uv");
        if (uv == null) uv = new JsonObject();
        return new Billboard(value.get("size"), value.has("facing_camera_mode") ? value.get("facing_camera_mode").getAsString() : null,
                value.get("direction"), uv.get("uv"), uv.get("uv_size"), uv.get("texture_width"),
                uv.get("texture_height"), uv.get("flipbook"));
    }

    private static boolean flag(JsonObject value, String key) {
        return value != null && value.has(key) && value.get(key).getAsBoolean();
    }
}
