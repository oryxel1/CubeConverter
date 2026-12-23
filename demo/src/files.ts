import { collect, type Library } from "./actors";
import { parse, type ParseError } from "jsonc-parser";
import { unzipSync } from "fflate";
import { Viewer } from "./runtime";
import type { example } from "./example";

export type Pack = typeof example & {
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
  const decoder = new TextDecoder();
  let budget = 64 * 1024 * 1024;
  function include(path: string, size: number) {
    if (!/\.(png|jpe?g|tga|json|material|ogg|wav|mp3)$/i.test(path)) return false;
    budget -= size;
    if (budget < 0) throw Error("Choose a smaller pack (64 MiB expanded limit).");
    return true;
  }
  const layers = new Map<number, unknown[]>();
  const geometry: unknown[] = [];
  const preferred = new Map<string, { group: number; rank: number }>();
  let archiveGroup = -2;
  async function add(label: string, bytes: Uint8Array, group = -1) {
    if (/\.(ogg|wav|mp3)$/i.test(label)) {
      (pack.sounds ??= {})[label.replace(/\.\w+$/, "")] = URL.createObjectURL(
        new Blob([bytes.slice()]),
      );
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
      const paths = (pack.paths ??= {});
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
    const compiled = bytes[0] === 0x7f && bytes[1] === 77 && bytes[2] === 67 && bytes[3] === 66;
    let source: string;
    if (compiled) {
      try {
        source = Viewer.compiledParticle(new Int8Array(bytes.buffer, bytes.byteOffset, bytes.length));
      } catch {
        // Ignore an invalid particle just as we ignore a malformed JSON document.
        return;
      }
    } else source = decoder.decode(bytes);
    const errors: ParseError[] = [];
    const json = parse(source, errors, { allowTrailingComma: true });
    if (errors.length) return;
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
      (pack.particles ??= {})[particle.description.identifier] = particle.components;
    collect(pack, json);
    if (json["minecraft:geometry"] || Object.keys(json).some((k) => k.startsWith("geometry.")))
      geometry.push(json);
  }
  const archives: { entries: Record<string, Uint8Array>; manifest: string }[] = [];
  try {
    for (const file of files) {
      if (file.size > 64 * 1024 * 1024) throw Error("Choose a file under 64 MiB.");
      const bytes = new Uint8Array(await file.arrayBuffer());
      if (/\.(zip|mcpack)$/i.test(file.name)) {
        const entries = unzipSync(bytes, { filter: (f) => include(f.name, f.originalSize) });
        const paths = Object.keys(entries).map((name) => name.replace(/[\\/]+/g, "/"));
        const manifest = Viewer.manifest(JSON.stringify(paths));
        const prefix = manifest?.slice(0, manifest.lastIndexOf("/") + 1) ?? "";
        const root: Record<string, Uint8Array> = Object.create(null);
        Object.values(entries).forEach((bytes, i) => {
          if (paths[i].startsWith(prefix)) root[paths[i].slice(prefix.length)] = bytes;
        });
        if (manifest)
          archives.push({
            entries: root,
            manifest: decoder.decode(root[manifest.slice(prefix.length)]),
          });
        else {
          const group = archiveGroup--;
          for (const [name, data] of Object.entries(root)) await add(name, data, group);
        }
      } else if (include(file.name, file.size)) await add(file.name, bytes);
    }
    if (archives.length) {
      const folders: [string, string][][] = archives.map(({ manifest }) =>
        Object.entries<string>(JSON.parse(Viewer.subpacks(manifest))),
      );
      if (folders.some((options) => options.length)) pack.variants = { files, selected, folders };
      const input = archives.map(({ entries, manifest }, i) => ({
        manifest: JSON.parse(manifest),
        paths: Object.keys(entries),
        subpack: selected[i] ?? "",
      }));
      const visible: [number, string, string][] = JSON.parse(Viewer.visible(JSON.stringify(input)));
      for (const [index, name, source] of visible)
        await add(name, archives[index].entries[source], index);
    }
    if (geometry.length) {
      const input = JSON.stringify({
        actors: [...layers.values()],
        files: [...geometry, ...(pack.library?.files ?? [])],
      });
      const result = JSON.parse(Viewer.resolve(input));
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
    if (!pack.models.length)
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
