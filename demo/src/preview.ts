import { actorFor, description, resources } from "./actors";
import type { Pack } from "./files";
import { run, runtime, type Model } from "./runtime";
import type { Scene, Frame } from "./scene";

export function textureURL(pack: Pack, path: string) {
  const resource = path.match(/^([^:]+):(.+)$/);
  if (resource) {
    const url = pack.paths?.[`assets/${resource[1]}/textures/${resource[2]}`];
    if (url) return url;
    path = resource[2];
  }
  const key = path.replace(/\.png$/i, "");
  const exact = pack.paths?.[key];
  if (exact) return exact;
  const file = key.split("/").pop() + ".png";
  const matches = pack.textures.filter((t) => t.label.split("/").pop() === file);
  return matches.length === 1 ? matches[0].url : undefined;
}

export function pairedTexture(pack: Pack, index: number) {
  const actor = actorFor(pack, index);
  const data = actor && description(actor);
  const alias = Object.entries(data?.geometry ?? {}).find(
    ([, id]) => id === pack.models[index].label,
  )?.[0];
  const path = alias && data?.textures?.[alias];
  const url = path && textureURL(pack, path);
  return pack.textures.findIndex((t) => t.url === url);
}

async function mask(java: Model, alias: string, url: string) {
  const img = new Image();
  img.src = url;
  await img.decode();
  const { width, height } = img;
  if (width > 512 || height > 512) throw Error("Texture meshes support images up to 512 × 512.");
  const ctx = new OffscreenCanvas(width, height).getContext("2d")!;
  ctx.drawImage(img, 0, 0);
  const pixels = ctx.getImageData(0, 0, width, height).data;
  let mask = "";
  for (let i = 3; i < pixels.length; i += 4) mask += String.fromCharCode(pixels[i]);
  await run(() => java.texture(alias, width, height, mask));
}

export async function prepare(
  pack: Pack,
  index: number,
  texture: number,
  automatic: boolean,
  follow: boolean,
  manual = false,
  composition?: { index: number; parent: string }[],
) {
  const Viewer = await runtime;
  const entry = pack.models[index];
  const java = await run(() => new Viewer(entry.doc, entry.index));
  const actor = actorFor(pack, index);
  const data = actor && description(actor);
  const scenes: Scene[] = [];
  const names = new Set(Object.values(data?.geometry ?? {}));
  const query = data?.queryable_geometry;
  const queryId = query && (data?.geometry?.[query.replace(/^geometry[.]/i, "")] ?? query);
  const variants = pack.models.filter(
    (m) => m !== entry && ((automatic && follow && names.has(m.label)) || m.label === queryId),
  );
  const skeleton = pack.skeletons?.find((m) => m.label === queryId);
  if (skeleton) variants.push(skeleton);
  let fallback: string | undefined = pack.textures[texture]?.url;
  const graph = actor ? await resources(pack, actor, automatic) : undefined;
  if (graph) {
    await run(() => java.actor(graph));
    await run(() => java.follow(follow && automatic));
    if (!manual) {
      const pairs: Record<string, string[]> = JSON.parse(await run(() => java.bindings()));
      const choices = new Set(
        (pairs[entry.label] ?? []).map((path) => textureURL(pack, path)).filter(Boolean),
      );
      if (choices.size === 1) fallback = [...choices][0];
    }
  }
  if (variants.length > 64) throw Error("Too many geometry variants for this actor.");
  for (const item of [entry, ...variants]) {
    if (item !== entry) await run(() => java.variant(item.doc, item.index));
    if (item === entry) {
      for (const { index, parent } of composition ?? []) {
        const part = pack.models[index];
        await run(() => java.compose(part.doc, part.index, parent));
      }
    }
    const aliases: string[] = JSON.parse(await run(() => java.meshAliases()));
    for (const alias of aliases) {
      const path = follow && data?.textures?.[alias];
      const url = manual
        ? fallback
        : (textureURL(pack, path || alias) ?? (path ? undefined : fallback));
      if (url) await mask(java, alias, url);
    }
    scenes.push(JSON.parse(await run(() => java.scene())));
  }
  if (!scenes.some((s) => s.bones.some((b) => b.boxes.length || b.polygons.length)))
    throw Error("No visible geometry in this model.");
  const options: {
    heldItemScale: number;
    heldItemIgnoresLighting?: boolean;
    hideArmor?: boolean;
    soundEffects: Record<string, string>;
    particleEffects: Record<string, string>;
    particleEmitters: Record<string, string>;
  } = JSON.parse(await run(() => java.options()));
  const materials: Record<
    string,
    {
      defines: string[];
      states: string[];
      blendSource?: string;
      blendDestination?: string;
      depthFunction?: string;
    }
  > = JSON.parse(await run(() => java.materials()));
  return { java, scenes, options, data, pack, materials, fallback, follow: follow && automatic };
}

export type Preview = Awaited<ReturnType<typeof prepare>>;

export async function sample(
  java: Model,
  time: number,
  speed: number,
  inputs: string,
): Promise<Frame> {
  return JSON.parse(await run(() => java.draw(time, speed, inputs)));
}
