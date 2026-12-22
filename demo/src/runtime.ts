export interface Model {
  variant(doc: string, index: number): Promise<void>;
  follow(enabled: boolean): Promise<void>;
  options(): Promise<string>;
  meshAliases(): Promise<string>;
  itemBone(slot: string, firstPerson: boolean): Promise<string>;
  bindings(): Promise<string>;
  compose(doc: string, index: number, parent: string): Promise<void>;
  materials(): Promise<string>;
  texture(alias: string, width: number, height: number, mask: string): Promise<void>;
  scene(): Promise<string>;
  actor(resources: string): Promise<void>;
  draw(time: number, speed: number, inputs: string): Promise<string>;
  select(geometry: string, pattern: string): Promise<string>;
  animate(body: string): Promise<number>;
  evaluate(source: string, time: number): Promise<number>;
  setup(): Promise<string>;
  equip(scripts: string): Promise<void>;
  exportBlock(geometry: string): Promise<string>;
  exportItem(geometry: string, rotation: string, fitting: string): Promise<string>;
  exportParts(geometry: string): Promise<string>;
  blockSources(geometry: string): Promise<string>;
}
declare function cheerpOSAddStringFile(path: string, data: Uint8Array): void;
declare function cheerpjInit(options: { version: number; javaProperties: string[] }): Promise<void>;
declare function cheerpjRunLibrary(path: string): Promise<{
  net: {
    pistonmaster: {
      cubeconverter: {
        demo: {
          Viewer: {
            new (doc: string, index: number): Promise<Model>;
            resolve(input: string): Promise<string>;
            visible(packs: string): Promise<string>;
          };
        };
      };
    };
  };
}>;
async function boot() {
  if (document.readyState !== "complete")
    await new Promise((resolve) => window.addEventListener("load", resolve, { once: true }));
  if (typeof cheerpjInit !== "function")
    throw Error("CheerpJ could not load. Check the connection to its CDN and reload.");
  const folder = new URL("./java/", location.href);
  async function asset(file: string) {
    const response = await fetch(new URL(file, folder));
    if (!response.ok) throw Error("Could not load " + file + " (HTTP " + response.status + ")");
    return response;
  }
  // Workers and some browser caches return full JARs for range requests.
  // Mount complete archives so CheerpJ can seek locally even on a cold cache.
  const files: string[] = await (await asset("classpath.json")).json();
  await cheerpjInit({ version: 25, javaProperties: ["joml.nounsafe=true"] });
  const paths = await Promise.all(
    files.map(async (file) => {
      const path = "/str/" + file;
      cheerpOSAddStringFile(path, new Uint8Array(await (await asset(file)).arrayBuffer()));
      return path;
    }),
  );
  const lib = await cheerpjRunLibrary(paths.join(":"));
  return await lib.net.pistonmaster.cubeconverter.demo.Viewer;
}

// CheerpJ can only enter Java once at a time. UI events share the VM with the animation loop.
let idle: Promise<unknown> = Promise.resolve();
export function run<T>(call: () => Promise<T>) {
  const task = idle.then(call);
  idle = task.catch(() => {});
  return task;
}

export const runtime = boot();
