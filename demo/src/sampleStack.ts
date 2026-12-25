import { strToU8, zipSync } from "fflate";
import { example } from "./example";

function bitmap(size: number, frames: number, paint: (ctx: CanvasRenderingContext2D) => void) {
  const canvas = document.createElement("canvas");
  canvas.width = size;
  canvas.height = size * frames;
  paint(canvas.getContext("2d")!);
  return pixels(canvas.toDataURL());
}
function pixels(url: string) {
  return Uint8Array.from(atob(url.split(",")[1]), (c) => c.charCodeAt(0));
}

// A short mechanical click, generated locally.
function click() {
  const wav = new Uint8Array(44 + 1600),
    view = new DataView(wav.buffer);
  wav.set(strToU8("RIFF....WAVEfmt "));
  wav.set(strToU8("data"), 36);
  for (const [offset, value] of [
    [4, wav.length - 8],
    [16, 16],
    [24, 16000],
    [28, 16000],
    [40, 1600],
  ])
    view.setUint32(offset, value, true);
  for (const offset of [20, 22, 32]) view.setUint16(offset, 1, true);
  wav[34] = 8;
  for (let i = 0; i < 1600; i++)
    wav[44 + i] = 128 + 90 * Math.exp(-i / 240) * Math.sin(i * (0.36 - i * 0.00014));
  return wav;
}
function archive(name: string, id: number, files: Record<string, unknown>) {
  const manifest = {
    format_version: 2,
    header: {
      name,
      description: name,
      uuid: "53a6ba0a-24af-4e31-a081-37321420407" + id,
      version: [1, 0, 0],
      min_engine_version: [1, 21, 0],
    },
    modules: [
      { type: "resources", uuid: "719eeafd-875f-455a-bd76-77134507691" + id, version: [1, 0, 0] },
    ],
    subpacks: id === 1 ? [{ folder_name: "dusk", name: "Dusk", memory_tier: 1 }] : [],
  };
  const data = Object.entries({ "manifest.json": manifest, ...files }).map(([path, value]) => [
    path,
    value instanceof Uint8Array
      ? value
      : strToU8(typeof value === "string" ? value : JSON.stringify(value)),
  ]);
  return new File([zipSync(Object.fromEntries(data)).slice()], name + ".mcpack");
}
export function sampleStack() {
  const strip = bitmap(16, 4, (c) =>
    ["#ffac53", "#ff7648", "#ffdb69", "#FFF2CC"].forEach((color, i) => {
      c.fillStyle = "#293250";
      c.fillRect(0, i * 16, 16, 16);
      c.fillStyle = color;
      c.fillRect(4 - i, i * 16 + 4 - i, 8 + i * 2, 8 + i * 2);
    }),
  );
  return [
    archive("Pip workshop", 1, {
      "texts/en_US.lang":
        "studio.welcome=Welcome, %s!\nskin.pip.pilot=Workshop pilot\nstudio.power=Power",
      "texts/de_DE.lang": "studio.welcome=Hallo, %s!\nstudio.power=Energie",
      "models/entity/pip.geo.json": example.models[0].doc,
      "textures/entity/pip.png": pixels(example.textures[0].url),
      "entity/pip.entity.json": {
        format_version: "1.10.0",
        "minecraft:client_entity": {
          description: {
            identifier: "studio:pip",
            geometry: { default: "geometry.pip" },
            textures: { default: "textures/entity/pip" },
            materials: { default: "entity_alphatest" },
            animations: { hover: "animation.pip.hover", motion: "controller.animation.pip" },
            scripts: { animate: ["motion"] },
            render_controllers: ["controller.render.pip"],
          },
        },
      },
      "animations/pip.json": {
        format_version: "1.8.0",
        animations: { "animation.pip.hover": JSON.parse(example.clips[0].body) },
      },
      "animation_controllers/pip.json": {
        format_version: "1.10.0",
        animation_controllers: {
          "controller.animation.pip": {
            states: {
              default: { animations: ["hover"], transitions: [{ moving: "q.ground_speed > 0.1" }] },
              moving: { transitions: [{ default: "q.ground_speed <= 0.1" }] },
            },
          },
        },
      },
      "render_controllers/pip.json": {
        format_version: "1.8.0",
        render_controllers: {
          "controller.render.pip": {
            geometry: "Geometry.default",
            materials: [{ "*": "Material.default" }],
            textures: ["Texture.default"],
          },
        },
      },
      "items/core.json": {
        format_version: "1.20.10",
        "minecraft:item": {
          description: { identifier: "studio:core" },
          components: { "minecraft:icon": "core" },
        },
      },
      "textures/item_texture.json": {
        resource_pack_name: "studio",
        texture_name: "atlas.items",
        texture_data: { core: { textures: "textures/blocks/core" } },
      },
      "textures/blocks/core.png": strip,
      "textures/terrain_texture.json": {
        texture_name: "atlas.terrain",
        resource_pack_name: "studio",
        texture_data: { core: { textures: "textures/blocks/core" } },
      },
      "textures/blocks/core.texture_set.json": {
        format_version: "1.16.100",
        "minecraft:texture_set": { color: "core", metalness_emissive_roughness: [48, 180, 90] },
      },
      "textures/flipbook_textures.json": [
        {
          atlas_tile: "core",
          flipbook_texture: "textures/blocks/core",
          ticks_per_frame: 5,
          frames: [0, 1, 2, 3, 2, 1],
        },
      ],
      "sounds/click.wav": click(),
      "sounds/sound_definitions.json": {
        format_version: "1.14.0",
        sound_definitions: {
          "studio.click": {
            category: "ui",
            sounds: [
              { name: "sounds/click", pitch: 1, weight: 3 },
              { name: "sounds/click", pitch: 0.6, weight: 1 },
            ],
          },
        },
      },
      "sounds/music_definitions.json": {
        workshop: { event_name: "studio.click", min_delay: 5, max_delay: 12 },
      },
      "ui/workshop.json": {
        namespace: "studio",
        base: { type: "label", text: "#title" },
        "welcome@studio.base": { color: [1, 0.7, 0.4], visible: "(#power > 0)" },
      },
      "skins.json": {
        localization_name: "pip",
        serialize_name: "pip",
        skins: [
          {
            localization_name: "pilot",
            geometry: "geometry.humanoid.customSlim",
            texture: "pilot.png",
            type: "free",
          },
        ],
      },
      "pilot.png": bitmap(64, 1, (c) => {
        c.fillStyle = "#ffad54";
        c.fillRect(0, 0, 64, 32);
        c.clearRect(32, 0, 32, 16);
        c.fillRect(16, 48, 32, 16);
        c.fillStyle = "#273450";
        c.fillRect(8, 10, 8, 4);
        c.fillRect(0, 20, 16, 12);
        c.fillRect(16, 52, 16, 12);
        c.fillStyle = "#77f5e1";
        c.fillRect(9, 11, 2, 2);
        c.fillRect(13, 11, 2, 2);
        c.fillRect(22, 22, 4, 4);
      }),
      "biomes/workshop.client_biome.json": {
        format_version: "1.21.90",
        "minecraft:client_biome": {
          description: { identifier: "studio:workshop" },
          components: {
            "minecraft:lighting_identifier": { lighting_identifier: "studio:sun" },
            "minecraft:sky_color": { sky_color: "#669adb" },
            "minecraft:water_appearance": { surface_color: "#176a86" },
            "minecraft:fog_appearance": { fog_identifier: "studio:haze" },
          },
        },
      },
      "lighting/sun.json": {
        format_version: "1.21.90",
        "minecraft:lighting_settings": {
          description: { identifier: "studio:sun" },
          directional_lights: {
            orbital: {
              sun: { color: "#fff5dd", illuminance: { "0.0": 500, "0.5": 90000, "1.0": 500 } },
            },
          },
        },
      },
      "fogs/haze.json": {
        format_version: "1.16.100",
        "minecraft:fog_settings": {
          description: { identifier: "studio:haze" },
          distance: {
            air: { fog_start: 0, fog_end: 1, fog_color: "#ffc798", render_distance_type: "render" },
          },
        },
      },
      "particles/sparks.json": {
        format_version: "1.10.0",
        particle_effect: {
          description: {
            identifier: "studio:sparks",
            basic_render_parameters: {
              material: "particles_alpha",
              texture: "textures/blocks/core",
            },
          },
          curves: {
            "variable.glow": {
              type: "linear",
              input: "v.particle_age",
              horizontal_range: 2,
              nodes: [0, 1, 0],
            },
          },
          components: {
            "minecraft:emitter_rate_steady": { spawn_rate: 26, max_particles: 80 },
            "minecraft:particle_lifetime_expression": { max_lifetime: 2 },
            "minecraft:particle_initial_speed": 2,
            "minecraft:particle_motion_dynamic": { linear_acceleration: [0, -1.2, 0] },
            "minecraft:particle_appearance_billboard": {
              size: [0.1, 0.1],
              facing_camera_mode: "rotate_xyz",
              uv: { texture_width: 16, texture_height: 64, uv: [0, 0], uv_size: [16, 16] },
            },
            "minecraft:particle_appearance_tinting": {
              color: {
                gradient: ["#fff688", "#ed5e37"],
                interpolant: "v.particle_age / v.particle_lifetime",
              },
            },
          },
        },
      },
      "subpacks/dusk/texts/de_DE.lang": "studio.welcome=Guten Abend, %s!\nstudio.power=Energie",
    }),
    archive("Night shift", 2, { "texts/en_US.lang": "studio.welcome=Good evening, %s!" }),
  ];
}
