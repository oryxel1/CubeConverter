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

import static net.pistonmaster.cubeconverter.particle.ParticleDefinition.*;

import static java.util.Map.entry;

import java.util.Map;

/** Binary field layouts verified against the Bedrock 1.26.51.1 particle library. */
final class ParticleLayouts {
    private ParticleLayouts() {}

    static Map<String, Layout> definitions() {
        return Map.ofEntries(
                entry(
                        "Color Proxy",
                        object(
                                field("gradient", ref("particle_appearance_tinting gradient")),
                                field("interpolant", ref("Expression Node")))),
                entry(
                        "DirectionSettings Proxy",
                        object(
                                field(
                                        "mode",
                                        ref(
                                                "particle_appearance_billboard"
                                                    + " direction_settings_mode")),
                                optional("custom_direction", array(ref("Expression Node"), 3)),
                                field("min_speed_threshold", FLOAT))),
                entry(
                        "Expression Node",
                        variant(choice(0, ref("Molang string")), choice(1, FLOAT))),
                entry("FileReference 21", TEXT),
                entry("Molang string", TEXT),
                entry(
                        "Particle Effect Data",
                        object(
                                field("description", ref("particle_effect description")),
                                field("components", ref("particle_effect component")),
                                optional("curves", map(ref("particle_curve"))),
                                optional("events", map(ref("particle_event_node"))))),
                entry(
                        "ParticleLifetimeEvents Proxy",
                        object(
                                field("creation_event", ref("VectorEvents")),
                                field("expiration_event", ref("VectorEvents")),
                                optional("timeline", map(ref("VectorEvents"))))),
                entry("Reference 0", TEXT),
                entry(
                        "UV Proxy",
                        object(
                                field("texture_width", INT),
                                field("texture_height", INT),
                                optional("uv", array(ref("Expression Node"), 2)),
                                optional("uv_size", array(ref("Expression Node"), 2)),
                                optional(
                                        "flipbook",
                                        ref("particle_appearance_billboard flipbook_data")))),
                entry("VectorEvents", array(ref("hashed_string"), -1)),
                entry("color_expr", array(ref("Expression Node"), 4)),
                entry("direction_type", text("inwards", "outwards")),
                entry(
                        "emitter_initialization",
                        object(
                                field("creation_expression", ref("Expression Node")),
                                field("per_update_expression", ref("Expression Node")))),
                entry("emitter_lifetime_events", ref("emitter_lifetime_events proxy")),
                entry(
                        "emitter_lifetime_events proxy",
                        object(
                                field("creation_event", ref("VectorEvents")),
                                field("expiration_event", ref("VectorEvents")),
                                field("timeline", map(ref("VectorEvents"))),
                                field("travel_distance_events", map(ref("VectorEvents"))),
                                field(
                                        "looping_travel_distance_events",
                                        array(
                                                ref(
                                                        "emitter_lifetime_events"
                                                            + " travel_distance_events"),
                                                -1)))),
                entry(
                        "emitter_lifetime_events travel_distance_events",
                        object(field("distance", FLOAT), field("effects", ref("VectorEvents")))),
                entry(
                        "emitter_lifetime_expression",
                        object(
                                field("activation_expression", ref("Expression Node")),
                                field("expiration_expression", ref("Expression Node")))),
                entry(
                        "emitter_lifetime_looping",
                        object(
                                field("active_time", ref("Expression Node")),
                                field("sleep_time", ref("Expression Node")))),
                entry(
                        "emitter_lifetime_once",
                        object(field("active_time", ref("Expression Node")))),
                entry("emitter_local_space", ref("emitter_local_space proxy")),
                entry(
                        "emitter_local_space proxy",
                        object(
                                field("position", BOOL),
                                field("rotation", BOOL),
                                field("velocity", BOOL))),
                entry(
                        "emitter_rate_instant",
                        object(field("num_particles", ref("Expression Node")))),
                entry(
                        "emitter_rate_manual",
                        object(field("max_particles", ref("Expression Node")))),
                entry(
                        "emitter_rate_steady",
                        object(
                                field("spawn_rate", ref("Expression Node")),
                                field("max_particles", ref("Expression Node")))),
                entry(
                        "emitter_shape_box",
                        object(
                                field("offset", array(ref("Expression Node"), 3)),
                                field("half_dimensions", array(ref("Expression Node"), 3)),
                                field("surface_only", BOOL),
                                optional("direction", ref("particle_emitter_direction")))),
                entry(
                        "emitter_shape_custom",
                        object(
                                field("offset", array(ref("Expression Node"), 3)),
                                field("direction", array(ref("Expression Node"), 3)))),
                entry(
                        "emitter_shape_disc",
                        object(
                                field("offset", array(ref("Expression Node"), 3)),
                                field("radius", ref("Expression Node")),
                                field("surface_only", BOOL),
                                optional("direction", ref("particle_emitter_direction")),
                                field("plane_normal", ref("particle_plane_normal")))),
                entry(
                        "emitter_shape_entity_aabb",
                        object(
                                field("surface_only", BOOL),
                                optional("direction", ref("particle_emitter_direction")))),
                entry(
                        "emitter_shape_point",
                        object(
                                field("offset", array(ref("Expression Node"), 3)),
                                optional("direction", array(ref("Expression Node"), 3)))),
                entry(
                        "emitter_shape_sphere",
                        object(
                                field("offset", array(ref("Expression Node"), 3)),
                                field("radius", ref("Expression Node")),
                                field("surface_only", BOOL),
                                optional("direction", ref("particle_emitter_direction")))),
                entry("hashed_string", TEXT),
                entry(
                        "particle_appearance_billboard",
                        object(
                                field("size", array(ref("Expression Node"), 2)),
                                optional("facing_camera_mode", ref("hashed_string")),
                                optional(
                                        "direction",
                                        ref("particle_appearance_billboard direction_settings")),
                                optional("uv", ref("particle_appearance_billboard uv_data")))),
                entry(
                        "particle_appearance_billboard direction_settings",
                        ref("DirectionSettings Proxy")),
                entry(
                        "particle_appearance_billboard direction_settings_mode",
                        text("derive_from_velocity", "custom")),
                entry(
                        "particle_appearance_billboard flipbook_data",
                        object(
                                field("base_UV", array(ref("Expression Node"), 2)),
                                field("size_UV", array(FLOAT, 2)),
                                field("step_UV", array(FLOAT, 2)),
                                field("frames_per_second", FLOAT),
                                field("max_frame", ref("Expression Node")),
                                field("stretch_to_lifetime", BOOL),
                                field("loop", BOOL))),
                entry("particle_appearance_billboard uv_data", ref("UV Proxy")),
                entry("particle_appearance_lighting", object()),
                entry(
                        "particle_appearance_tinting",
                        object(field("color", ref("particle_appearance_tinting color_data")))),
                entry(
                        "particle_appearance_tinting color_data",
                        variant(choice(0, ref("color_expr")), choice(1, ref("Color Proxy")))),
                entry(
                        "particle_appearance_tinting gradient",
                        variant(
                                choice(0, array(ref("color_expr"), -1)),
                                choice(1, map(ref("color_expr"))))),
                entry(
                        "particle_curve",
                        variant(
                                choice(0, ref("particle_curve_linear")),
                                choice(1, ref("particle_curve_bezier_chain")))),
                entry(
                        "particle_curve_bezier_chain",
                        object(
                                field("type", TEXT),
                                field("nodes", ref("particle_curve_bezier_chain node_map")),
                                field("input", ref("Expression Node")))),
                entry(
                        "particle_curve_bezier_chain node",
                        ref("particle_curve_bezier_chain node_proxy")),
                entry(
                        "particle_curve_bezier_chain node_map",
                        map(ref("particle_curve_bezier_chain node"))),
                entry(
                        "particle_curve_bezier_chain node_proxy",
                        object(
                                optional("value", FLOAT),
                                optional("left_value", FLOAT),
                                optional("right_value", FLOAT),
                                optional("slope", FLOAT),
                                optional("left_slope", FLOAT),
                                optional("right_slope", FLOAT))),
                entry(
                        "particle_curve_linear",
                        object(
                                field("type", ref("hashed_string")),
                                field("nodes", array(ref("Expression Node"), -1)),
                                field("input", ref("Expression Node")),
                                field("horizontal_range", ref("Expression Node")))),
                entry(
                        "particle_effect basic_render_parameters",
                        object(
                                field("material", ref("hashed_string")),
                                field("texture", ref("FileReference 21")))),
                entry(
                        "particle_effect component",
                        components(
                                field(
                                        "minecraft:emitter_initialization",
                                        ref("emitter_initialization")),
                                field(
                                        "minecraft:emitter_lifetime_events",
                                        ref("emitter_lifetime_events")),
                                field(
                                        "minecraft:emitter_lifetime_expression",
                                        ref("emitter_lifetime_expression")),
                                field(
                                        "minecraft:emitter_lifetime_looping",
                                        ref("emitter_lifetime_looping")),
                                field(
                                        "minecraft:emitter_lifetime_once",
                                        ref("emitter_lifetime_once")),
                                field("minecraft:emitter_local_space", ref("emitter_local_space")),
                                field(
                                        "minecraft:emitter_rate_instant",
                                        ref("emitter_rate_instant")),
                                field("minecraft:emitter_rate_manual", ref("emitter_rate_manual")),
                                field("minecraft:emitter_rate_steady", ref("emitter_rate_steady")),
                                field("minecraft:emitter_shape_box", ref("emitter_shape_box")),
                                field(
                                        "minecraft:emitter_shape_custom",
                                        ref("emitter_shape_custom")),
                                field("minecraft:emitter_shape_disc", ref("emitter_shape_disc")),
                                field(
                                        "minecraft:emitter_shape_entity_aabb",
                                        ref("emitter_shape_entity_aabb")),
                                field("minecraft:emitter_shape_point", ref("emitter_shape_point")),
                                field(
                                        "minecraft:emitter_shape_sphere",
                                        ref("emitter_shape_sphere")),
                                field(
                                        "minecraft:particle_appearance_billboard",
                                        ref("particle_appearance_billboard")),
                                field(
                                        "minecraft:particle_appearance_lighting",
                                        ref("particle_appearance_lighting")),
                                field(
                                        "minecraft:particle_appearance_tinting",
                                        ref("particle_appearance_tinting")),
                                field(
                                        "minecraft:particle_expire_if_in_blocks",
                                        ref("particle_expire_if_in_blocks")),
                                field(
                                        "minecraft:particle_expire_if_not_in_blocks",
                                        ref("particle_expire_if_not_in_blocks")),
                                field(
                                        "minecraft:particle_initial_speed",
                                        ref("particle_initial_speed")),
                                field(
                                        "minecraft:particle_initial_spin",
                                        ref("particle_initial_spin")),
                                field(
                                        "minecraft:particle_initialization",
                                        ref("particle_initialization")),
                                field("minecraft:particle_kill_plane", ref("particle_kill_plane")),
                                field(
                                        "minecraft:particle_lifetime_events",
                                        ref("particle_lifetime_events")),
                                field(
                                        "minecraft:particle_lifetime_expression",
                                        ref("particle_lifetime_expression")),
                                field(
                                        "minecraft:particle_motion_collision",
                                        ref("particle_motion_collision")),
                                field(
                                        "minecraft:particle_motion_dynamic",
                                        ref("particle_motion_dynamic")),
                                field(
                                        "minecraft:particle_motion_parametric",
                                        ref("particle_motion_parametric")))),
                entry(
                        "particle_effect description",
                        object(
                                field("identifier", TEXT),
                                field(
                                        "basic_render_parameters",
                                        ref("particle_effect basic_render_parameters")))),
                entry(
                        "particle_emitter_direction",
                        variant(
                                choice(0, ref("direction_type")),
                                choice(1, array(ref("Expression Node"), 3)))),
                entry(
                        "particle_event_node",
                        object(
                                field("expression", ref("Expression Node")),
                                field("particle_effect", ref("particle_visual_effect_event")),
                                optional("sound_effect", ref("particle_sound_effect_event")),
                                field("log", TEXT),
                                optional("sequence", array(ref("particle_event_node"), -1)),
                                optional(
                                        "randomize",
                                        array(ref("particle_event_random_node"), -1)))),
                entry(
                        "particle_event_random_node",
                        object(
                                field("weight", FLOAT),
                                optional("sequence", array(ref("particle_event_node"), -1)),
                                optional("randomize", array(ref("particle_event_random_node"), -1)),
                                field("expression", ref("Expression Node")),
                                field("particle_effect", ref("particle_visual_effect_event")),
                                optional("sound_effect", ref("particle_sound_effect_event")),
                                field("log", TEXT))),
                entry("particle_expire_if_in_blocks", array(ref("Reference 0"), -1)),
                entry("particle_expire_if_not_in_blocks", array(ref("Reference 0"), -1)),
                entry(
                        "particle_initial_speed",
                        variant(
                                choice(0, array(ref("Expression Node"), 3)),
                                choice(1, ref("Expression Node")))),
                entry(
                        "particle_initial_spin",
                        object(
                                field("rotation", ref("Expression Node")),
                                field("rotation_rate", ref("Expression Node")))),
                entry(
                        "particle_initialization",
                        object(
                                field("per_update_expression", ref("Expression Node")),
                                field("per_render_expression", ref("Expression Node")))),
                entry("particle_kill_plane", array(FLOAT, 4)),
                entry("particle_lifetime_events", ref("ParticleLifetimeEvents Proxy")),
                entry(
                        "particle_lifetime_expression",
                        object(
                                optional("max_lifetime", ref("Expression Node")),
                                field("expiration_expression", ref("Expression Node")))),
                entry(
                        "particle_motion_collision",
                        object(
                                field("enabled", ref("Expression Node")),
                                field("collision_drag", FLOAT),
                                field("coefficient_of_restitution", FLOAT),
                                field("collision_radius", FLOAT),
                                field("expire_on_contact", BOOL),
                                optional("events", ref("particle_motion_collision_event_vector")))),
                entry(
                        "particle_motion_collision_event",
                        object(field("min_speed", FLOAT), field("event", ref("hashed_string")))),
                entry(
                        "particle_motion_collision_event_vector",
                        array(ref("particle_motion_collision_event"), -1)),
                entry(
                        "particle_motion_dynamic",
                        object(
                                field("linear_acceleration", array(ref("Expression Node"), 3)),
                                field("linear_drag_coefficient", ref("Expression Node")),
                                field("rotation_acceleration", ref("Expression Node")),
                                field("rotation_drag_coefficient", ref("Expression Node")))),
                entry(
                        "particle_motion_parametric",
                        object(
                                optional("relative_position", array(ref("Expression Node"), 3)),
                                optional("direction", array(ref("Expression Node"), 3)),
                                optional("rotation", ref("Expression Node")))),
                entry(
                        "particle_plane_normal",
                        variant(
                                choice(0, ref("plane_normal_type")),
                                choice(1, array(ref("Expression Node"), 3)))),
                entry("particle_sound_effect_event", object(field("event_name", TEXT))),
                entry(
                        "particle_visual_effect_event",
                        object(
                                field("effect", ref("hashed_string")),
                                field("type", ref("particle_visual_effect_event effect_type")),
                                field("pre_effect_expression", ref("Expression Node")))),
                entry(
                        "particle_visual_effect_event effect_type",
                        text("particle", "particle_with_velocity", "emitter", "emitter_bound")),
                entry("plane_normal_type", text("x", "y", "z")));
    }
}
