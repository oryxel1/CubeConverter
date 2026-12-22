import type { Pack } from "./files";
import { parse } from "jsonc-parser";
import { index, revision } from "./vanilla.json";

type Description = {
  queryable_geometry?: string;
  held_item_scale?: number;
  held_item_ignores_lighting?: boolean;
  hide_armor?: boolean;
  enable_attachables?: boolean;
  render_controllers?: (string | Record<string, string>)[];
  textures?: Record<string, string>;
  sound_effects?: Record<string, string>;
  particle_effects?: Record<string, string>;
  geometry?: Record<string, string>;
  animations?: Record<string, string>;
  animation_controllers?: Record<string, string>[];
  scripts?: { animate?: unknown[]; hide_held_items?: string };
  identifier: string;
};
type Actor = { description: Description };
type Document = {
  render_controllers?: Record<string, unknown>;
  materials?: Record<string, unknown>;
  "minecraft:client_entity"?: Actor;
  "minecraft:attachable"?: Actor;
  animation_controllers?: Record<string, unknown>;
  animations?: Record<string, unknown>;
  format_version?: string;
};

export type Library = {
  actors: Document[];
  renders: Record<string, unknown>;
  materials: Document[];
  controllers: Record<string, unknown>;
  versions: Record<string, string>;
};

export function description(doc: Document) {
  return (doc["minecraft:client_entity"] ?? doc["minecraft:attachable"])?.description;
}

export function collect(pack: Pack, doc: Document) {
  const entity = description(doc);
  if (!entity && !doc.animation_controllers && !doc.render_controllers && !doc.materials) return;
  const library = (pack.library ??= {
    actors: [],
    controllers: {},
    versions: {},
    renders: {},
    materials: [],
  } as Library);
  if (entity) library.actors.push(doc);
  if (doc.render_controllers) Object.assign(library.renders, doc.render_controllers);
  if (doc.materials) library.materials.push(doc);
  for (const [id, controller] of Object.entries(doc.animation_controllers ?? {})) {
    library.controllers[id] = controller;
    library.versions[id] = doc.format_version ?? "1.10.0";
  }
}

export function actorFor(pack: Pack, model: number) {
  return pack.library?.actors.find((doc) => {
    const data = description(doc)!;
    return (
      (doc["minecraft:attachable"] ||
        data.queryable_geometry ||
        data.held_item_scale ||
        data.held_item_ignores_lighting ||
        data.hide_armor ||
        data.enable_attachables !== undefined ||
        data.scripts?.hide_held_items ||
        data.render_controllers?.length ||
        data.scripts?.animate?.length ||
        data.animation_controllers?.length) &&
      Object.values(data.geometry ?? {}).includes(pack.models[model].label)
    );
  });
}

// Only fetch known public dependencies. Never put uploaded identifiers or file paths in URLs.
const locations = new Map<string, string>();
for (const [path, ids] of Object.entries(index)) {
  for (const id of ids) locations.set(id, revision + "/resource_pack/" + path);
}
// The 1.8 Biceson sample predates the rename and separate removal of the baby controller.
for (const key of ["move", "baby"])
  locations.set(
    "controller.animation.polarbear." + key,
    "a3b394c507a6b11a3c6f61552e778ff5c4b89fd2/resource_pack/animation_controllers/polar_bear.animation_controllers.json",
  );
const cache = new Map<string, Promise<Document>>();
function vanilla(path: string) {
  const url = "https://raw.githubusercontent.com/Mojang/bedrock-samples/" + path;
  let request = cache.get(url);
  if (!request) {
    request = fetch(url, { signal: AbortSignal.timeout(8000), referrerPolicy: "no-referrer" })
      .then(async (response) => {
        if (!response.ok) throw Error(response.statusText);
        return parse(await response.text(), [], { allowTrailingComma: true }) as Document;
      })
      .catch(() => {
        cache.delete(url);
        return {};
      });
    cache.set(url, request);
  }
  return request;
}

export async function resources(pack: Pack, actor: Document, playback: boolean) {
  const data = description(actor)!;
  const ids = [
    ...Object.values(playback ? (data.animations ?? {}) : {}),
    ...(data.render_controllers ?? []).flatMap((ref) =>
      typeof ref === "string" ? [ref] : Object.keys(ref),
    ),
    ...(playback ? (data.animation_controllers ?? []) : []).flatMap((entry) =>
      Object.values(entry),
    ),
  ];
  const needed = new Set(ids);
  const clips = Object.fromEntries(
    pack.clips.filter((c) => needed.has(c.label)).map((c) => [c.label, JSON.parse(c.body)]),
  );
  const { controllers, versions } = pack.library!;
  const paths = new Set<string>();
  for (const id of needed) {
    if (
      Object.hasOwn(pack.library!.renders, id) ||
      Object.hasOwn(controllers, id) ||
      Object.hasOwn(clips, id)
    )
      continue;
    const path = locations.get(id);
    if (path) paths.add(path);
  }
  if (paths.size > 64) throw Error("Too many inherited resource files for this actor.");
  const base: Pack = { models: [], textures: [], clips: [] };
  const inherited: Record<string, unknown> = {};
  for (const doc of await Promise.all([...paths].map(vanilla))) {
    collect(base, doc);
    for (const [id, body] of Object.entries(doc.animations ?? {}))
      if (needed.has(id)) inherited[id] = body;
  }
  return JSON.stringify({
    actor,
    render_controllers: Object.fromEntries(
      Object.entries({ ...base.library?.renders, ...pack.library!.renders }).filter(([id]) =>
        needed.has(id),
      ),
    ),
    materials: pack.library!.materials,
    clips: { ...inherited, ...clips },
    controllers: Object.fromEntries(
      Object.entries({ ...base.library?.controllers, ...controllers }).filter(([id]) =>
        needed.has(id),
      ),
    ),
    versions: { ...base.library?.versions, ...versions },
  });
}

export const flags = {
  is_enchanted: "Enchanted",
  is_chested: "Chested",
  is_hurt: "Hurt",
  is_on_fire: "On fire",
  is_swimming: "Swimming",
  is_attacking: "Attacking",
  is_sneaking: "Sneaking",
  is_sprinting: "Sprinting",
  is_sitting: "Sitting",
  is_grazing: "Grazing",
  is_baby: "Baby",
};

export function inputs(time: number, values: Record<string, number>, actor?: Document) {
  const data = actor && description(actor);
  const eliza = data?.identifier === "mike_eliz:eliza";
  const using = values.is_using_item ?? Number(!!actor?.["minecraft:attachable"]);
  return JSON.stringify({
    ...values,
    is_using_item: using,
    is_moving: Number(values.ground_speed > 0),
    is_in_water: values.is_swimming ?? 0,
    attack_time: values.is_attacking ? time % 1 : 0,
    main_hand_item_max_duration: 72000,
    main_hand_item_use_duration: using ? 72000 - time * 20 : 0,
    wing_flap_position: time * (values.flap_rate ?? 0),
    wing_flap_speed: values.wing_flap_speed ?? 0,
    // Eliza expects a state variable supplied by its host, not a query.
    ...(eliza
      ? { "v.state": values.is_sneaking ? 0 : values.is_sprinting ? 1 : values.is_sitting ? 2 : 3 }
      : {}),
  });
}
