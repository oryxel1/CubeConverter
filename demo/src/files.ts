import { collect, type Library } from "./actors";
import { parse, type ParseError } from "jsonc-parser";
import { unzipSync } from "fflate";
import { Studio, Viewer } from "./runtime";
import type { example } from "./example";

export type Asset = {
  path: string;
  source: string;
  size: number;
  text?: string;
  raw?: string;
  audio?: { rate: number; bits: number; channels: number; frames: number };
};
export type Layer = {
  name: string;
  file: File;
  archive?: number;
  assets: Asset[];
};
export type Pack = typeof example & {
  stack?: { files: File[]; layers: Layer[]; problems: string[] };
  variants?: { files: File[]; selected: string[]; folders: [string, string][][] };
  library?: Library;
  javaModels?: Set<string>;
  skeletons?: typeof example.models;
  paths?: Record<string, string>;
  looseTextures?: Set<string>;
  sounds?: Record<string, string>;
  samples?: Record<string, [string, number, number]>;
  tiles?: Record<string, string>;
  particles?: Record<string, unknown>;
};

export async function read(files: File[], selected: string[] = []) {
  const pack: Pack = { models: [], textures: [], clips: [] };
  const stack: NonNullable<Pack["stack"]> = { files, layers: [], problems: [] };
  pack.stack = stack;
  const decoder = new TextDecoder();
  let budget = 64 * 1024 * 1024;
  function include(path: string, size: number) {
    if (!/\.(png|jpe?g|tga|json|lang|material|mcb|ogg|wav|mp3)$/i.test(path)) return false;
    budget -= size;
    if (budget < 0) throw Error("Choose a smaller pack (64 MiB expanded limit).");
    return true;
  }
  const layers = new Map<number, unknown[]>();
  const geometry: unknown[] = [];
  const preferred = new Map<string, { group: number; rank: number }>();
  let archiveGroup = -2;
  function describe(layer: Layer, path: string, bytes: Uint8Array, source = path) {
    const asset: Asset = { path, source, size: bytes.length };
    layer.assets.push(asset);
    if (/\.(json|material|lang|mcb)$/i.test(path)) {
      try {
        const compiled = bytes[0] === 127 && bytes[1] === 77 && bytes[2] === 67 && bytes[3] === 66;
        const text = compiled
          ? Viewer.compiledParticle(new Int8Array(bytes.buffer, bytes.byteOffset, bytes.length))
          : decoder.decode(bytes);
        asset.raw = text;
        if (/\.lang$/i.test(path)) asset.text = text;
        else {
          const errors: ParseError[] = [];
          const doc = parse(text, errors, { allowTrailingComma: true });
          if (errors.length || doc == null) {
            const offset = errors[0]?.offset ?? 0;
            throw Error("Invalid JSON at line " + text.slice(0, offset).split("\n").length);
          }
          asset.text = JSON.stringify(doc);
        }
      } catch (error) {
        stack.problems.push(layer.name + " / " + source + " · " + String(error));
      }
    }
    return asset;
  }
  async function add(asset: Asset, bytes: Uint8Array, group = -1) {
    try {
      await decode(asset, bytes, group);
    } catch (error) {
      if (budget < 0) throw error;
      stack.problems.push(asset.path + " · " + String(error));
    }
  }
  async function decode(asset: Asset, bytes: Uint8Array, group: number) {
    const label = asset.path;
    if (/\.(ogg|wav|mp3)$/i.test(label)) {
      if (/\.wav$/i.test(label)) {
        try {
          asset.audio = JSON.parse(
            Studio.wave(new Int8Array(bytes.buffer, bytes.byteOffset, bytes.length)),
          );
        } catch (error) {
          stack.problems.push(label + " · " + String(error));
        }
      }
      const sounds = (pack.sounds ??= Object.create(null));
      const key = label.replace(/\.\w+$/, "");
      if (sounds[key]) URL.revokeObjectURL(sounds[key]);
      sounds[key] = URL.createObjectURL(new Blob([bytes.slice()]));
      return;
    }
    if (/\.(png|jpe?g|tga)$/i.test(label)) {
      let image: Blob;
      if (/\.tga$/i.test(label)) {
        const { width, height, argb } = Viewer.tga(
          new Int8Array(bytes.buffer, bytes.byteOffset, bytes.length),
          Math.floor(budget / 4),
        );
        budget -= argb.byteLength;
        const canvas = new OffscreenCanvas(width, height);
        const context = canvas.getContext("2d")!;
        const pixels = context.createImageData(width, height);
        argb.forEach((value, i) => {
          pixels.data[i * 4] = (value >>> 16) & 255;
          pixels.data[i * 4 + 1] = (value >>> 8) & 255;
          pixels.data[i * 4 + 2] = value & 255;
          pixels.data[i * 4 + 3] = value >>> 24;
        });
        context.putImageData(pixels, 0, 0);
        image = await canvas.convertToBlob();
      } else {
        const type = /\.jpe?g$/i.test(label) ? "image/jpeg" : "image/png";
        image = new Blob([bytes.slice()], { type });
      }
      const url = URL.createObjectURL(image);
      const paths = (pack.paths ??= Object.create(null));
      const dot = label.lastIndexOf(".");
      const base = label.slice(0, dot);
      const extension = label.slice(dot).toLowerCase();
      paths[base + extension] = url;
      // Layers arrive bottom to top. Format priority only breaks ties within a layer.
      const rank = [".tga", ".png", ".jpg", ".jpeg"].indexOf(extension);
      const current = preferred.get(base);
      if (!current || current.group !== group || rank <= current.rank) {
        paths[base] = url;
        preferred.set(base, { group, rank });
      }
      if (group === -1) (pack.looseTextures ??= new Set()).add(url);
      pack.textures.push({
        label,
        url,
      });
      return;
    }
    if (!asset.text || /\.lang$/i.test(label)) return;
    const json = JSON.parse(asset.text);
    if (!json || typeof json !== "object") return;
    if (
      Array.isArray(json.elements) &&
      json.elements.some(
        (e: { from?: unknown; to?: unknown; faces?: unknown }) => e?.from && e.to && e.faces,
      )
    ) {
      const name = "Java · " + label;
      (pack.javaModels ??= new Set()).add(name);
      pack.models.push({
        label: name,
        index: 0,
        doc: JSON.stringify({ name, "studio:java": json }),
      });
      return;
    }
    if (json["minecraft:client_entity"] || json["minecraft:attachable"]) {
      if (!layers.has(group)) layers.set(group, []);
      layers.get(group)!.push(json);
      return;
    }
    if (json.sound_definitions)
      pack.samples = {
        ...pack.samples,
        ...JSON.parse(Viewer.sounds(JSON.stringify(json.sound_definitions))),
      };
    if (json.texture_data && /(^|\/)(terrain|item)_texture\.json$/i.test(label))
      pack.tiles = { ...pack.tiles, ...JSON.parse(Viewer.atlas(JSON.stringify(json))) };
    const particle = json.particle_effect;
    if (particle?.description?.identifier)
      (pack.particles ??= Object.create(null))[particle.description.identifier] =
        particle.components;
    collect(pack, json);
    if (json["minecraft:geometry"] || Object.keys(json).some((k) => k.startsWith("geometry.")))
      geometry.push(json);
  }
  const archives: {
    file: File;
    entries: Record<string, Uint8Array>;
    manifest: object;
    folders: [string, string][];
  }[] = [];
  try {
    for (const file of files) {
      if (file.size > 64 * 1024 * 1024) throw Error("Choose a file under 64 MiB.");
      const bytes = new Uint8Array(await file.arrayBuffer());
      if (/\.(zip|mcpack|mcskinpack)$/i.test(file.name)) {
        const entries = unzipSync(bytes, { filter: (f) => include(f.name, f.originalSize) });
        const paths = Object.keys(entries).map((name) => name.replace(/[\\/]+/g, "/"));
        const manifest = Viewer.manifest(JSON.stringify(paths));
        const prefix = manifest?.slice(0, manifest.lastIndexOf("/") + 1) ?? "";
        const root: Record<string, Uint8Array> = Object.create(null);
        Object.values(entries).forEach((bytes, i) => {
          if (paths[i].startsWith(prefix)) root[paths[i].slice(prefix.length)] = bytes;
        });
        if (manifest) {
          const doc = parse(decoder.decode(root[manifest.slice(prefix.length)]), [], {
            allowTrailingComma: true,
          });
          try {
            const folders = Object.entries<string>(
              JSON.parse(Viewer.subpacks(JSON.stringify(doc))),
            );
            archives.push({ file, entries: root, manifest: doc, folders });
            continue;
          } catch (error) {
            stack.problems.push(
              file.name + " · Invalid manifest, showing raw files · " + String(error),
            );
          }
        }
        const group = archiveGroup--;
        const layer: Layer = { name: file.name, file, assets: [] };
        stack.layers.push(layer);
        for (const [name, data] of Object.entries(root))
          await add(describe(layer, name, data), data, group);
      } else if (include(file.name, file.size)) {
        const layer: Layer = { name: file.name, file, assets: [] };
        stack.layers.push(layer);
        await add(describe(layer, file.name, bytes), bytes);
      }
    }
    if (archives.length) {
      const folders = archives.map((archive) => archive.folders);
      if (folders.some((options) => options.length)) pack.variants = { files, selected, folders };
      const input = archives.map(({ entries, manifest }, i) => ({
        manifest,
        paths: Object.keys(entries),
        subpack: selected[i] ?? "",
      }));
      let result: {
        views: { index: number; paths: Record<string, string> }[];
        visible: [number, string, string][];
      };
      try {
        result = JSON.parse(Viewer.stack(JSON.stringify(input)));
      } catch (error) {
        stack.problems.push("Cannot resolve the pack stack · " + String(error));
        for (const { file, entries } of archives) {
          const layer: Layer = { name: file.name, file, assets: [] };
          stack.layers.push(layer);
          for (const [name, bytes] of Object.entries(entries)) describe(layer, name, bytes);
        }
        return pack;
      }
      const { views, visible } = result;
      const assets = archives.map(() => new Map<string, Asset>());
      for (const { index, paths } of views) {
        const { file, entries } = archives[index];
        const layer: Layer = { name: file.name, file, archive: index, assets: [] };
        stack.layers.push(layer);
        for (const name of Object.keys(paths).sort()) {
          const source = paths[name];
          assets[index].set(name, describe(layer, name, entries[source], source));
        }
      }
      for (const [index, name, source] of visible)
        await add(assets[index].get(name)!, archives[index].entries[source], index);
    }
    if (geometry.length || layers.size) {
      const input = JSON.stringify({
        actors: [...layers.values()],
        files: [...geometry, ...(pack.library?.files ?? [])],
      });
      let result;
      try {
        result = JSON.parse(Viewer.resolve(input));
      } catch (error) {
        stack.problems.push("Model library · " + String(error));
        return pack;
      }
      for (const doc of result.actors) collect(pack, doc);
      for (const [label, body] of Object.entries(result.clips)) {
        if (label.startsWith("animation.") || (body && typeof body === "object" && "bones" in body))
          pack.clips.push({ label, body: JSON.stringify(body) });
      }
      for (const label of Object.keys(result.geometry)) {
        const doc = result.geometry[label];
        const g = doc["minecraft:geometry"]?.[0] ?? doc[label];
        if (!Array.isArray(g?.bones)) continue;
        const drawable = g.bones.some(
          (b: { cubes?: unknown[]; texture_meshes?: unknown[]; poly_mesh?: unknown }) =>
            b?.cubes?.length || b?.texture_meshes?.length || b?.poly_mesh,
        );
        const list = drawable ? pack.models : (pack.skeletons ??= []);
        list.push({ label, index: 0, doc: JSON.stringify(doc) });
      }
    }
    if (!stack.layers.some((layer) => layer.assets.length))
      throw Error(
        "Select Bedrock geometry JSON or a Java model with elements, along with any textures and clips.",
      );
    return pack;
  } catch (error) {
    release(pack);
    throw error;
  }
}

export function release(pack: Pack) {
  for (const url of Object.values(pack.sounds ?? {})) URL.revokeObjectURL(url);
  for (const texture of pack.textures)
    if (texture.url.startsWith("blob:")) URL.revokeObjectURL(texture.url);
}
