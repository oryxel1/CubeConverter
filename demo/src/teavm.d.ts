declare module "*/build/browser/viewer.js" {
  export const Studio: {
    wave(bytes: Int8Array): string;
    inspect(input: string, version: string): string;
    translate(table: string, key: string, args: string): string;
    skins(document: string, translations: string): string;
    ui(input: string, name: string, bindings: string, expression: string): string;
    molang(expression: string, version: string, values: string): string;
  };
  export const Viewer: {
    new (doc: string, index: number): import("./runtime").Model;
    resolve(input: string): string;
    atlas(document: string): string;
    sounds(definitions: string): string;
    compiledParticle(bytes: Int8Array): string;
    tga(bytes: Int8Array, maxPixels: number): { width: number; height: number; argb: Int32Array };
    manifest(paths: string): string | null;
    subpacks(manifest: string): string;
    stack(packs: string): string;
    visible(packs: string): string;
  };
}
