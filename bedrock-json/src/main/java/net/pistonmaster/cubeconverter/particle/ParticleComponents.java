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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Views of authored components. Expressions stay in the source tree until bound to a MoLang host. */
public record ParticleComponents(JsonObject components) {
    public enum RateKind { INSTANT, STEADY, MANUAL }
    public record Rate(RateKind kind, JsonElement count, JsonElement spawnRate, JsonElement maximum) {}
    public record Initialization(JsonElement creation, JsonElement update, JsonElement render) {}
    public record Spin(JsonElement rotation, JsonElement rotationRate) {}
    public record Dynamic(JsonElement acceleration, JsonElement drag, JsonElement rotationAcceleration,
                          JsonElement rotationDrag) {}
    public record Parametric(JsonElement position, JsonElement direction, JsonElement rotation) {
        public static Parametric read(JsonObject value) {
            return new Parametric(value.get("relative_position"), value.get("direction"), value.get("rotation"));
        }
    }
    public record Plane(float a, float b, float c, float d) {}
    public record Trigger(String event, float minimumSpeed) {}
    public record Collision(JsonElement enabled, float drag, float restitution, float radius,
                            boolean expireOnContact, List<Trigger> events) {
        public static Collision read(JsonObject value) {
            var events = new ArrayList<Trigger>();
            var declared = value.get("events");
            if (declared instanceof JsonArray array) {
                for (var event : array) events.add(trigger(event.getAsJsonObject()));
            } else if (declared != null) {
                events.add(trigger(declared.getAsJsonObject()));
            }
            var expire = value.get("expire_on_contact");
            if (expire != null && (!expire.isJsonPrimitive() || !expire.getAsJsonPrimitive().isBoolean()))
                throw new IllegalArgumentException("Invalid particle contact expiration");
            return new Collision(value.get("enabled"), number(value, "collision_drag", 0),
                    number(value, "coefficient_of_restitution", 0),
                    Math.max(0, Math.min(.5F, number(value, "collision_radius", 0))),
                    expire != null && expire.getAsBoolean(), List.copyOf(events));
        }

        private static Trigger trigger(JsonObject value) {
            var name = value.get("event");
            if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("Missing collision event name");
            return new Trigger(name.getAsString(), Math.max(2, number(value, "min_speed", 2)));
        }

        private static float number(JsonObject value, String field, float fallback) {
            if (!value.has(field)) return fallback;
            float number = value.get(field).getAsFloat();
            if (!Float.isFinite(number)) throw new IllegalArgumentException("Invalid " + field);
            return number;
        }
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

    public Initialization emitterInitialization() { return initialization("minecraft:emitter_initialization"); }
    public Initialization particleInitialization() { return initialization("minecraft:particle_initialization"); }

    private Initialization initialization(String key) {
        var value = components.getAsJsonObject(key);
        return value == null ? new Initialization(null, null, null) : new Initialization(value.get("creation_expression"),
                value.get("per_update_expression"), value.get("per_render_expression"));
    }

    public JsonElement initialSpeed() { return components.get("minecraft:particle_initial_speed"); }

    public Spin spin() {
        var value = components.getAsJsonObject("minecraft:particle_initial_spin");
        return value == null ? new Spin(null, null) : new Spin(value.get("rotation"), value.get("rotation_rate"));
    }

    public Dynamic dynamic() {
        var value = components.getAsJsonObject("minecraft:particle_motion_dynamic");
        return value == null ? null : new Dynamic(value.get("linear_acceleration"), value.get("linear_drag_coefficient"),
                value.get("rotation_acceleration"), value.get("rotation_drag_coefficient"));
    }

    public Parametric parametric() {
        var value = components.getAsJsonObject("minecraft:particle_motion_parametric");
        return value == null ? null : Parametric.read(value);
    }

    public Collision collision() {
        var value = components.getAsJsonObject("minecraft:particle_motion_collision");
        return value == null ? null : Collision.read(value);
    }

    public Plane killPlane() {
        var plane = components.getAsJsonArray("minecraft:particle_kill_plane");
        if (plane == null) return null;
        if (plane.size() != 4) throw new IllegalArgumentException("Expected four plane coefficients");
        return new Plane(plane.get(0).getAsFloat(), plane.get(1).getAsFloat(), plane.get(2).getAsFloat(), plane.get(3).getAsFloat());
    }

    public List<String> expireInBlocks() { return blocks("minecraft:particle_expire_if_in_blocks"); }
    public List<String> expireOutsideBlocks() { return blocks("minecraft:particle_expire_if_not_in_blocks"); }

    private List<String> blocks(String key) {
        if (!components.has(key)) return List.of();
        var result = new ArrayList<String>();
        for (var block : components.getAsJsonArray(key)) {
            if (!block.isJsonPrimitive() || !block.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("Invalid particle expiration block");
            result.add(block.getAsString());
        }
        return List.copyOf(result);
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
