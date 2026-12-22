// Run with the resource_pack directory and revision of a Mojang/bedrock-samples checkout.
// Store only the lookup table. Browsers fetch the referenced documents from Mojang.
import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { parse } from "jsonc-parser";

const [, , directory, revision] = process.argv;
if (!directory || !/^[0-9a-f]{40}$/.test(revision))
  throw Error("Expected resource_pack path and commit SHA");
const index = {};
for (const section of ["animations", "animation_controllers", "render_controllers"]) {
  for (const file of readdirSync(directory + "/" + section).sort()) {
    if (!file.endsWith(".json")) continue;
    const path = section + "/" + file;
    const errors = [];
    const doc = parse(readFileSync(directory + "/" + path, "utf8"), errors, {
      allowTrailingComma: true,
    });
    if (errors.length || !doc[section]) throw Error("Invalid animation file " + path);
    index[path] = Object.keys(doc[section]);
  }
}
writeFileSync(
  new URL("./src/vanilla.json", import.meta.url),
  JSON.stringify({ revision, index }, null, 2) + "\n",
);
