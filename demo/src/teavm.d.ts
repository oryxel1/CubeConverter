declare module "*/build/browser/viewer.js" {
  export const Viewer: {
    new (doc: string, index: number): import("./runtime").Model;
    resolve(input: string): string;
    visible(packs: string): string;
  };
}
