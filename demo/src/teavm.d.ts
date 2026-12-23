declare module "*/build/browser/viewer.js" {
  export const Viewer: {
    new (doc: string, index: number): import("./runtime").Model;
    resolve(input: string): string;
    atlas(document: string): string;
    sounds(definitions: string): string;
    compiledParticle(bytes: Int8Array): string;
    tga(bytes: Int8Array, maxPixels: number): { width: number; height: number; argb: Int32Array };
    manifest(paths: string): string | null;
    subpacks(manifest: string): string;
    visible(packs: string): string;
  };
}
