export interface Model {
  scene(): Promise<string>;
  pose(time: number, speed: number): Promise<string>;
  select(pattern: string): Promise<string>;
  animate(body: string): Promise<number>;
  evaluate(source: string, time: number): Promise<number>;
  exportItem(): Promise<string>;
}
declare function cheerpjInit(options: { version: number }): Promise<void>;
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
  const files: string[] = await (await fetch(new URL("classpath.json", folder))).json();
  await cheerpjInit({ version: 25 });
  const lib = await cheerpjRunLibrary(
    files.map((file) => "/app" + folder.pathname + file).join(":"),
  );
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
