import { Studio } from "./runtime";
import { description } from "./actors";
import { textureURL } from "./textures";
import type { Asset, Pack } from "./files";
import type { Page } from "./pages";

// Raw documents can include extensions from any pack. Only the fields used for display are projected.
export type Document = Record<string, any>;
export type Entry = { name: string; kind: string; value: Document; source?: string; path?: string };
export type Sample = { name: string; volume: number; pitch: number; weight: number };
type Index = {
  languages: Record<string, Record<string, string>>;
  entities: Record<string, Document>;
  sounds: Record<string, Sample[]>;
  music: Record<string, { event: string }>;
  items: Record<string, Record<string, string>>;
  tiles: Record<string, { variants: { path: string; weight: number }[][] }>;
  flips: Document[];
  biomes: Record<string, Document>;
  problems: string[];
};
export const pretty = (v: unknown) => JSON.stringify(v, null, 2);
function canonical(path: string, doc?: Document) {
  if (path.includes("/")) return path;
  if (/\.lang$/i.test(path)) return "texts/" + path.slice(0, -5) + ".lang";
  if (/^(sound|music)_definitions.json$/.test(path)) return "sounds/" + path;
  if (/^(flipbook_textures|item_texture|terrain_texture).json$/.test(path))
    return "textures/" + path;
  if (doc?.namespace) return "ui/" + path;
  if (doc?.["minecraft:client_biome"]) return "biomes/" + path;
  if (doc?.["minecraft:client_entity"]) return "entity/" + path;
  if (doc?.particle_effect) return "particles/" + path;
  return path;
}
export function catalog(pack: Pack, version: string) {
  const lists = new Map<Page, Entry[]>();
  const problems = [...(pack.stack?.problems ?? [])];
  function add(page: Page, name: string, kind: string, value: Document, asset?: Asset) {
    const entries = lists.get(page) ?? [];
    const entry = { name, kind, value, source: asset?.raw, path: asset?.path };
    entries.push(entry);
    lists.set(page, entries);
    return entry;
  }
  const sources = new Map<string, { layer: string; asset: Asset }[]>();
  const docs = new Map<string, Document>();
  const layers =
    pack.stack?.layers.map((layer) => {
      const files: Record<string, string> = Object.create(null);
      for (const asset of layer.assets) {
        const { path, text } = asset;
        const doc = text && !path.toLowerCase().endsWith(".lang") ? JSON.parse(text) : null;
        if (doc) docs.set(path, doc);
        else docs.delete(path);
        const history = sources.get(path) ?? [];
        history.unshift({ layer: layer.name, asset });
        sources.set(path, history);
        if (text !== undefined || asset.raw === undefined) files[canonical(path, doc)] = text ?? "";
      }
      return { name: layer.name, files };
    }) ?? [];
  const index: Index = JSON.parse(Studio.inspect(JSON.stringify(layers), version));
  problems.push(...index.problems);
  const ui: Document[] = [];
  const origins = new Map<string, Asset>();
  const languageSources = new Map<string, string[]>();
  const audio = new Map<string, Asset>();
  const environments = new Map<string, Document>();
  for (const [path, history] of sources) {
    const { asset, layer } = history[0];
    add(
      "Packs",
      path,
      layer,
      {
        history: history.map(({ layer, asset }) => ({
          layer,
          path: asset.source,
          bytes: asset.size,
        })),
        document: docs.get(path) ?? asset.text,
      },
      asset,
    );
    if (asset.audio) audio.set(path.replace(/\.wav$/i, ""), asset);
    if (/\.lang$/i.test(path) && asset.text)
      for (const line of asset.text.split(/\r?\n/)) {
        const eq = line.indexOf("=");
        if (eq < 1) continue;
        const key = line.slice(0, eq).trim();
        const lines = languageSources.get(key) ?? [];
        lines.push(path + " · " + line);
        languageSources.set(key, lines);
      }
    const doc = docs.get(path);
    if (!doc) continue;
    if (Array.isArray(doc)) {
      if (path.endsWith("flipbook_textures.json"))
        for (const item of doc) origins.set("flip:" + item?.atlas_tile, asset);
      continue;
    }
    if (typeof doc.namespace === "string" || path.startsWith("ui/")) {
      ui.push({ path: canonical(path, doc), value: doc });
      for (const name of Object.keys(doc))
        origins.set("ui:" + doc.namespace + "." + name.split("@")[0], asset);
    }
    for (const field of [
      "animations",
      "animation_controllers",
      "render_controllers",
      "sound_definitions",
    ])
      for (const key of Object.keys(doc[field] ?? {})) origins.set(key, asset);
    for (const field of [
      "minecraft:client_entity",
      "minecraft:attachable",
      "minecraft:client_biome",
      "minecraft:item",
    ]) {
      const id = doc[field]?.description?.identifier;
      if (id) origins.set(id, asset);
    }
    if (doc.texture_data)
      for (const tile of Object.keys(doc.texture_data))
        origins.set((path.endsWith("item_texture.json") ? "Items / " : "Terrain / ") + tile, asset);
    if (path.endsWith("music_definitions.json"))
      for (const name of Object.keys(doc)) origins.set("music:" + name, asset);
    if (doc.particle_effect)
      add(
        "Particles",
        String(doc.particle_effect.description?.identifier ?? path),
        "Emitter",
        doc.particle_effect,
        asset,
      );
    if (doc["minecraft:texture_set"])
      add("Textures", path, "Texture set", doc["minecraft:texture_set"], asset);
    if (path === "skins.json")
      try {
        for (const skin of JSON.parse(
          Studio.skins(asset.text!, JSON.stringify(index.languages.en_US ?? {})),
        )) {
          add("Skins", skin.name, skin.geometry, skin, asset);
          if (!textureURL(pack, skin.texture))
            problems.push(path + " · Missing skin texture " + skin.texture);
        }
      } catch (e) {
        problems.push(path + " · " + String(e));
      }
    for (const [key, value] of Object.entries(doc)) {
      if (
        /^minecraft:(fog_settings|atmosphere_settings|lighting_settings|water_settings|color_grading_settings)$/.test(
          key,
        ) &&
        value?.description?.identifier
      ) {
        environments.set(value.description.identifier, value);
        add("Environment", value.description.identifier, key.slice(10), value, asset);
      }
    }
  }
  for (const [name, biome] of Object.entries(index.biomes)) {
    const settings = Object.fromEntries(
      Object.entries(biome)
        .filter(([, id]) => environments.has(id))
        .map(([k, id]) => [k, environments.get(id)]),
    );
    add("Environment", name, "Biome", { ...biome, settings }, origins.get(name));
  }
  lists.get("Environment")?.reverse();
  for (const flip of index.flips)
    add("Textures", flip.tile, "Flipbook", flip, origins.get("flip:" + flip.tile));
  for (const [name, tile] of Object.entries(index.tiles)) {
    add("Textures", name, "Atlas", tile, origins.get(name));
    for (const v of tile.variants.flat())
      if (!textureURL(pack, v.path)) problems.push(name + " · Missing texture " + v.path);
  }
  for (const [name, icons] of Object.entries(index.items))
    add("Textures", name, "Item", { icons }, origins.get(name));
  for (const t of pack.textures) add("Textures", t.label, "Image", { path: t.label });
  for (const [id, samples] of Object.entries(index.sounds)) {
    add("Sounds", id, "Event", { samples }, origins.get(id));
    for (const s of samples)
      if (!audioURL(pack, s.name)) problems.push(id + " · Missing sample " + s.name);
  }
  for (const [name, m] of Object.entries(index.music))
    add(
      "Sounds",
      name,
      "Music",
      { ...m, samples: index.sounds[m.event] ?? [] },
      origins.get("music:" + name),
    );
  for (const name of Object.keys(pack.sounds ?? {}))
    add("Sounds", name, "Audio", {
      audio: audio.get(name)?.audio,
      samples: [{ name, pitch: 1, volume: 1, weight: 1 }],
    });
  const graph = new Map<string, unknown>();
  for (const file of pack.library?.files ?? [])
    for (const field of ["animations", "animation_controllers", "render_controllers"] as const)
      for (const [id, value] of Object.entries(file[field] ?? {})) graph.set(id, value);
  const geometries = new Set([...pack.models, ...(pack.skeletons ?? [])].map((m) => m.label));
  for (const actor of pack.library?.actors ?? []) {
    const desc = description(actor)!;
    const id = desc.identifier;
    if (!id) continue;
    const data = index.entities[id] ?? desc;
    add(
      "Entities",
      id,
      actor["minecraft:attachable"] ? "Attachable" : "Entity",
      data,
      origins.get(id),
    );
    for (const name of Object.values(data.geometry ?? {}))
      if (!geometries.has(String(name))) problems.push(id + " · Unresolved geometry " + name);
    for (const path of Object.values(data.textures ?? {}))
      if (typeof path === "string" && !textureURL(pack, path))
        problems.push(id + " · Unresolved texture " + path);
    for (const name of Object.values(data.animations ?? {}))
      if (typeof name === "string" && !graph.has(name))
        problems.push(id + " · Unresolved animation " + name);
    for (const ref of Array.isArray(data.render_controllers) ? data.render_controllers : []) {
      const name = typeof ref === "string" ? ref : Object.keys(ref ?? {})[0];
      if (name && !graph.has(name)) problems.push(id + " · Unresolved render controller " + name);
    }
  }
  for (const [id, value] of graph)
    add(
      "Entities",
      id,
      id.startsWith("controller.") ? "Controller" : "Clip",
      value as Document,
      origins.get(id),
    );
  for (const clip of pack.clips)
    if (!graph.has(clip.label)) add("Entities", clip.label, "Clip", JSON.parse(clip.body));
  const input = JSON.stringify(ui);
  if (ui.length)
    try {
      const { keys } = JSON.parse(Studio.ui(input, "", "{}", ""));
      for (const name of keys) add("JSON UI", name, "Control", { name }, origins.get("ui:" + name));
    } catch (e) {
      problems.push("UI · " + String(e));
    }
  const keys = new Set(Object.values(index.languages).flatMap((table) => Object.keys(table)));
  for (const key of keys) {
    const values = Object.fromEntries(
      Object.entries(index.languages).map(([locale, table]) => [
        locale,
        Object.hasOwn(table, key) ? table[key] : null,
      ]),
    );
    const entry = add(
      "Languages",
      key,
      Object.values(values).includes(null) ? "Missing translation" : "Text",
      values,
    );
    entry.source = languageSources.get(key)?.join("\n");
  }
  pack.models.forEach((m, i) =>
    add("Conversion", m.label, pack.javaModels?.has(m.label) ? "Java" : "Bedrock", {
      i,
      source: JSON.parse(m.doc),
    }),
  );
  add("MoLang", "Expression", "Sandbox", {});
  for (const problem of new Set(problems)) add("Validation", problem, "Check", { problem });
  return { lists, index, input, sources, graph };
}
export function audioURL(pack: Pack, name: string) {
  const key = name.replace(/\.(wav|ogg|mp3)$/i, "");
  return pack.sounds?.[key] ?? pack.sounds?.[key.split("/").pop()!];
}
export type Catalog = ReturnType<typeof catalog>;
