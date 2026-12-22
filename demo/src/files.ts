import { collect, type Library } from "./actors";
import { parse, type ParseError } from "jsonc-parser";
import { unzipSync } from "fflate";
import { runtime, run } from "./runtime";
import type { example } from "./example";

export type Pack = typeof example & { library?: Library };

export async function read(files: FileList) {
  const pack: Pack = { models: [], textures: [], clips: [] };
  const decoder = new TextDecoder();
  let budget = 64 * 1024 * 1024;
  function include(path: string, size: number) {
    if (!/\.(png|json)$/i.test(path)) return false;
    budget -= size;
    if (budget < 0) throw Error("Choose a smaller pack (64 MiB expanded limit).");
    return true;
  }
  function add(label: string, bytes: Uint8Array) {
    if (/\.png$/i.test(label)) {
      pack.textures.push({
        label,
        url: URL.createObjectURL(new Blob([bytes.slice()], { type: "image/png" })),
      });
      return;
    }
    const source = decoder.decode(bytes);
    const errors: ParseError[] = [];
    const json = parse(source, errors, { allowTrailingComma: true });
    if (errors.length) return;
    if (!json || typeof json !== "object") return;
    collect(pack, json);
    const doc = JSON.stringify(json);
    const models = json["minecraft:geometry"];
    if (Array.isArray(models))
      models.forEach((g, index) => {
        if (
          typeof g?.description?.identifier === "string" &&
          Array.isArray(g.bones) &&
          g.bones.some(
            (b: { cubes?: unknown[]; texture_meshes?: unknown[] }) =>
              b?.cubes?.length || b?.texture_meshes?.length,
          )
        )
          pack.models.push({ label: g.description.identifier, index, doc });
      });
    for (const key of Object.keys(json)) {
      if (key.startsWith("geometry.") && Array.isArray(json[key]?.bones))
        pack.models.push({
          label: key,
          index: Object.keys(json)
            .filter((k) => k.startsWith("geometry."))
            .indexOf(key),
          doc,
        });
    }
    for (const [name, body] of Object.entries(json.animations ?? {}))
      if (body && typeof body === "object" && ("bones" in body || name.startsWith("animation.")))
        pack.clips.push({ label: name, body: JSON.stringify(body) });
  }
  const archives: Record<string, Uint8Array>[] = [];
  try {
    for (const file of files) {
      if (file.size > 64 * 1024 * 1024) throw Error("Choose a file under 64 MiB.");
      const bytes = new Uint8Array(await file.arrayBuffer());
      if (/\.(zip|mcpack)$/i.test(file.name)) {
        const entries = unzipSync(bytes, { filter: (f) => include(f.name, f.originalSize) });
        if (entries["manifest.json"]) archives.push(entries);
        else for (const [name, data] of Object.entries(entries)) add(name, data);
      } else if (include(file.name, file.size)) add(file.name, bytes);
    }
    if (archives.length) {
      const Viewer = await runtime;
      const input = archives.map((entries) => ({
        manifest: JSON.parse(decoder.decode(entries["manifest.json"])),
        paths: Object.keys(entries),
      }));
      const visible: [number, string][] = JSON.parse(
        await run(() => Viewer.visible(JSON.stringify(input))),
      );
      for (const [index, name] of visible) add(name, archives[index][name]);
    }
    if (!pack.models.length)
      throw Error("Select a Bedrock geometry JSON with cubes, along with any textures and clips.");
    return pack;
  } catch (error) {
    release(pack);
    throw error;
  }
}

export function release(pack: Pack) {
  for (const texture of pack.textures)
    if (texture.url.startsWith("blob:")) URL.revokeObjectURL(texture.url);
}
