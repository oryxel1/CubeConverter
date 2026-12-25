import { collect } from "./actors";
import mit from "../samples/Microsoft-LICENSE.txt?raw";
import shareAlike from "../samples/bow/LICENSE?raw";
import gpl from "../../LICENSES/GPL-3.0.txt?raw";
import { strToU8 } from "fflate";
import type { Pack } from "./files";

const docs = import.meta.glob<string>("../samples/**/*.json", {
  eager: true,
  query: "?raw",
  import: "default",
});
const images = import.meta.glob<string>("../samples/**/*.png", {
  eager: true,
  query: "?inline",
  import: "default",
});
const microsoft =
  "https://github.com/microsoft/minecraft-samples/tree/5e04b6f719c316b0611f569af0cab7d6e9a2fb26/";
const starter = "addon_starter/complete/resource_packs/aop_mobs";

function sample(id: string, name: string, preferred: string, path = starter) {
  const prefix = "../samples/" + id + "/";
  const bow = id === "bow";
  const author = bow ? "HormigaDev · Wheel of Creation" : "Microsoft · Minecraft Samples";
  const source = bow
    ? "https://github.com/HormigaDev/woc-combat-update/tree/f2b8729818449cde9159bdb36aa0fcd377ecc42e/Resource"
    : microsoft + path;
  const license = bow ? "CC BY-SA 4.0 (art) · GPL-3.0 (configuration)" : "MIT";
  const files: Record<string, Uint8Array> = {
    "CREDITS.txt": strToU8(
      [
        name,
        author,
        source,
        license,
        "Selected original files repackaged for CubeConverter Model Studio. This excerpt does not add a spawnable entity.",
      ].join("\n"),
    ),
    "LICENSE.txt": strToU8(bow ? shareAlike : mit),
  };
  if (bow) files["GPL-3.0.txt"] = strToU8(gpl);
  const pack: Pack = { models: [], textures: [], clips: [] };
  for (const [key, doc] of Object.entries(docs)) {
    if (!key.startsWith(prefix)) continue;
    files[key.slice(prefix.length)] = strToU8(doc);
    const json = JSON.parse(doc);
    collect(pack, json);
    if (key.includes("/models/")) {
      const identifiers: string[] =
        json["minecraft:geometry"]?.map(
          (g: { description: { identifier: string } }) => g.description.identifier,
        ) ?? Object.keys(json).filter((k) => k.startsWith("geometry."));
      pack.models = identifiers.map((label, index) => ({ label, index, doc }));
    }
    for (const [label, body] of Object.entries(json.animations ?? {}))
      pack.clips.push({ label, body: JSON.stringify(body) });
  }
  for (const [key, url] of Object.entries(images)) {
    if (!key.startsWith(prefix)) continue;
    files[key.slice(prefix.length)] = Uint8Array.from(atob(url.split(",")[1]), (c) =>
      c.charCodeAt(0),
    );
    (pack.paths ??= {})[key.slice(prefix.length, -4)] = url;
    pack.textures.push({ label: key.split("/").pop()!, url });
  }
  pack.clips.sort(
    (a, b) => Number(b.label.endsWith("." + preferred)) - Number(a.label.endsWith("." + preferred)),
  );
  const first = bow ? "mythril_bronze_bow_standby.png" : "frost1.png";
  pack.textures.sort((a, b) => Number(b.label === first) - Number(a.label === first));
  return { pack, name, files, license, author, source };
}

export const samples = {
  frost_moose: sample("frost_moose", "Frost Moose", "walk"),
  biceson: sample("biceson", "Biceson", "walk"),
  nardolphle: sample("nardolphle", "Nardolphle", "move"),
  sheepomelon: sample("sheepomelon", "Sheepomelon", "grazing"),
  eliza: sample(
    "eliza",
    "Eliza",
    "walk",
    "casual_creator/custom_cat_eliza/resource_packs/mike_eliz",
  ),
  dream_turkey: sample(
    "dream_turkey",
    "Dream Turkey",
    "move",
    "casual_creator/chill_dreams/complete/resource_packs/mamm_cds",
  ),
  bow: sample("bow", "Mythril Bronze Bow", "pull"),
};
