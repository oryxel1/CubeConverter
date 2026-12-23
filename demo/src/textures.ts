import type { Pack } from "./files";

export function textureURL(pack: Pack, path: string) {
  if (pack.tiles && Object.hasOwn(pack.tiles, path)) path = pack.tiles[path];
  path = path.replace(/\.(png|jpe?g|tga)$/i, (suffix) => suffix.toLowerCase());
  const resource = path.match(/^([^:]+):(.+)$/);
  if (resource) {
    const url = pack.paths?.[`assets/${resource[1]}/textures/${resource[2]}`];
    if (url) return url;
    path = resource[2];
  }
  const exact = pack.paths?.[path];
  if (exact) return exact;
  const file = path.split("/").pop();
  const explicit = /\.(png|jpe?g|tga)$/.test(path);
  const matches = pack.textures.filter(({ label, url }) => {
    // A loose file selected alongside a model has no pack directory to match.
    if (label.includes("/") || (pack.paths && !pack.looseTextures?.has(url))) return false;
    const name = label;
    return (
      name.replace(/\.(png|jpe?g|tga)$/i, (suffix) => (explicit ? suffix.toLowerCase() : "")) === file
    );
  });
  return matches.length === 1 ? matches[0].url : undefined;
}
