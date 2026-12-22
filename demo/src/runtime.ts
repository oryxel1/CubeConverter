export interface Model {
  texture(width: number, height: number, mask: string): Promise<void>;
  scene(): Promise<string>;
  actor(resources: string): Promise<void>;
  status(): Promise<string>;
  frame(time: number, speed: number, inputs: string): Promise<string>;
  select(pattern: string): Promise<string>;
  animate(body: string): Promise<number>;
  evaluate(source: string, time: number): Promise<number>;
  exportItem(): Promise<string>;
}
declare function cheerpOSAddStringFile(path: string, data: Uint8Array): void;
declare function cheerpjInit(options: { version: number; javaProperties: string[] }): Promise<void>;
declare function cheerpjRunLibrary(path: string): Promise<{
  org: {
    cube: {
      converter: {
        demo: {
          Viewer: {
            new (doc: string, index: number): Promise<Model>;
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
  return await lib.org.cube.converter.demo.Viewer;
}

// CheerpJ can only enter Java once at a time. UI events share the VM with the animation loop.
let idle: Promise<unknown> = Promise.resolve();
export function run<T>(call: () => Promise<T>) {
  const task = idle.then(call);
  idle = task.catch(() => {});
  return task;
}

export const runtime = boot();
