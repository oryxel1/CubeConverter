import { strFromU8, strToU8, zipSync, unzipSync } from "fflate";
import { expect, test } from "@playwright/test";
import { readFile } from "node:fs/promises";
import { Viewer } from "../src/runtime";
import { textureURL } from "../src/textures";
import { read, release, type Pack } from "../src/files";

test("flat texture fallback honors explicit PNG and TGA references", () => {
  const pack: Pack = {
    models: [],
    clips: [],
    textures: [
      { label: "foo.png", url: "png" },
      { label: "foo.TGA", url: "tga" },
    ],
  };
  expect(textureURL(pack, "textures/foo.png")).toBe("png");
  expect(textureURL(pack, "textures/foo.tga")).toBe("tga");
  expect(textureURL(pack, "textures/foo")).toBeUndefined();
});

test("a broken MCB entry leaves sibling models and layer-aware textures usable", async () => {
  const model = strToU8(JSON.stringify({ elements: [{ from: [0, 0, 0], to: [1, 1, 1], faces: {} }] }));
  const archive = (entries: Record<string, Uint8Array>) => new File([zipSync(entries).slice()], "test.zip");
  const png = { "textures/a.png": new Uint8Array([137]) };
  const jpg = { "textures/a.jpg": new Uint8Array([255]) };
  const files = { "particles/bad.json": new Uint8Array([127, 77, 67, 66]), "model.json": model };
  for (const entries of [{ ...png, ...jpg }, { ...jpg, ...png }]) {
    const pack = await read([archive({ ...files, ...entries })]);
    try {
      expect(pack.models).toHaveLength(1);
      expect(textureURL(pack, "textures/a")).toBe(textureURL(pack, "textures/a.png"));
      expect(textureURL(pack, "textures/a")).not.toBe(textureURL(pack, "textures/a.jpg"));
    } finally {
      release(pack);
    }
  }
  const layered = await read([archive({ ...files, ...png }), archive(jpg)]);
  try {
    expect(textureURL(layered, "textures/a")).toBe(textureURL(layered, "textures/a.jpg"));
  } finally {
    release(layered);
  }
});

test("pack textures resolve JPEG extensions without guessing another directory", async () => {
  const archive = zipSync({
    "test.json": strToU8(JSON.stringify({ elements: [{ from: [0, 0, 0], to: [1, 1, 1], faces: {} }] })),
    "textures/entity/test.JPEG": new Uint8Array([255, 216, 255]),
    "textures/other/stone.jpg": new Uint8Array([255, 216, 255]),
    "loose.png": new Uint8Array([137, 80, 78, 71]),
  });
  const pack = await read([new File([archive.slice()], "test.zip")]);
  try {
    expect(textureURL(pack, "textures/entity/test")).toBeTruthy();
    expect(textureURL(pack, "textures/entity/test.jpeg")).toBe(textureURL(pack, "textures/entity/test"));
    expect(textureURL(pack, "textures/other/stone.jpg")).toBeTruthy();
    expect(textureURL(pack, "textures/blocks/stone")).toBeUndefined();
    expect(textureURL(pack, "textures/blocks/loose")).toBeUndefined();
  } finally {
    release(pack);
  }
});

test("compiled poses retain their matrices across animation samples", () => {
  const viewer = new Viewer(
    JSON.stringify({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.test", texture_width: 16, texture_height: 16 },
          bones: [{ name: "arm", pivot: [2, 0, 0] }],
        },
      ],
    }),
    0,
  );
  viewer.animate(
    JSON.stringify({
      bones: { arm: { position: [0, "q.anim_time * q.ground_speed", 0], scale: 2 } },
    }),
  );
  const pose = (time: number, speed: number) =>
    viewer.sample(time, speed, {}).poses["geometry.test"][0];
  const first = pose(1, 3);
  for (let i = 1; i < 100; i++) pose(1 + i / 100, 4);
  expect(pose(2, 4)[13]).toBe(8);
  expect(first).toBeInstanceOf(Float32Array);
  expect(first[12]).toBe(-2);
  expect(first[13]).toBe(3);
});

test("scrub and inspect a pose while exporting the original model", async ({ page, baseURL }) => {
  const errors: string[] = [];
  // The bundled example must work with only the files served by the site.
  const unexpected: string[] = [];
  await page.route(/^https?:/, (route) => {
    const url = new URL(route.request().url());
    if (url.origin === new URL(baseURL!).origin && !url.pathname.endsWith(".jar"))
      return route.continue();
    unexpected.push(url.href);
    return route.abort();
  });
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto("/?example=pip");
  await expect(page.locator("small")).toContainText("geometry.pip", { timeout: 90000 });
  const slider = page.getByRole("slider", { name: "Time" });
  await expect.poll(async () => Number(await slider.inputValue())).toBeGreaterThan(0);
  await page.getByRole("button", { name: "Pause" }).click();
  await slider.press("Home");
  await expect(page.locator(".time output")).toContainText("0.00 / 4.00");
  const canvas = page.locator("canvas");
  const start = await canvas.screenshot();
  await slider.evaluate((node: HTMLInputElement) => {
    node.value = "1";
    node.dispatchEvent(new Event("input", { bubbles: true }));
  });
  await expect(page.locator(".time output")).toContainText("1.00 / 4.00");
  expect(await canvas.screenshot()).not.toEqual(start);
  await page.getByRole("button", { name: "MoLang" }).click();
  await page.getByRole("button", { name: "Evaluate" }).click();
  await expect(page.locator("aside output")).toHaveText("1");
  await page.getByRole("button", { name: "Play" }).click();
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Export Java" }).click();
  const item = JSON.parse(await readFile(await (await download).path(), "utf8"));
  expect(item.elements).toHaveLength(17);
  await expect(page.getByRole("alert")).toHaveCount(0);
  expect(unexpected).toEqual([]);
  expect(errors).toEqual([]);
});

test("recover from an invalid archive and open a model with a separate clip", async ({ page }) => {
  await page.goto("/");
  const files = page.locator("input[type=file]");
  await files.setInputFiles({
    name: "empty.zip",
    mimeType: "application/zip",
    buffer: Buffer.from(zipSync({})),
  });
  await expect(page.getByRole("alert")).toContainText("geometry JSON");
  const json = (value: unknown) => strToU8(JSON.stringify(value));
  const pack = zipSync({
    "manifest.json": json({
      header: { uuid: "eca21e70-23dd-4e8f-8562-98ef4614733f", version: [1, 0, 0] },
    }),
    "models/test.geo.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.test", texture_width: 16, texture_height: 16 },
          bones: [
            {
              name: "body",
              pivot: [0, 0, 0],
              cubes: [{ origin: [0, 0, 0], size: [2, 2, 2], uv: [0, 0] }],
            },
          ],
        },
      ],
    }),
    "animations/test.json": json({
      animations: {
        "animation.test.move": { animation_length: 3, bones: { body: { position: [0, 1, 0] } } },
      },
    }),
  });
  await files.setInputFiles({
    name: "test.mcpack",
    mimeType: "application/zip",
    buffer: Buffer.from(pack),
  });
  await expect(page.locator("small")).toContainText("geometry.test", { timeout: 90000 });
  await expect(page.locator(".time output")).toContainText("/ 3.00 s");
  await page.getByLabel("Animation", { exact: true }).selectOption({ label: "Bind pose" });
  await expect(page.locator(".time output")).toContainText("/ 0.00 s");
  await expect(page.getByRole("alert")).toHaveCount(0);
});

test("share, export and reopen gallery models", async ({ page }) => {
  await page.goto("/?example=dragon");
  const stats = page.locator("small");
  await expect(stats).toContainText("geometry.dragon", { timeout: 90000 });
  const gallery = page.getByRole("navigation", { name: "Example models" });
  for (const id of ["dragon", "chest", "golem", "crystal", "sword", "chair", "scout", "pip"]) {
    await gallery.locator('a[href="?example=' + id + '"]').click();
    await expect(stats).toContainText("geometry." + id);
    await expect(page).toHaveURL("/?example=" + id);
    await expect(page.getByRole("slider", { name: "Time" })).toBeEnabled();
    const download = page.waitForEvent("download", { timeout: 10000 });
    await page.getByRole("button", { name: "Export Java" }).click();
    const item = JSON.parse(await readFile(await (await download).path(), "utf8"));
    expect(item.elements.length).toBeGreaterThan(0);
    await expect(page.getByRole("alert")).toHaveCount(0);
  }
  await page.goBack();
  await expect(stats).toContainText("geometry.scout");
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Download .mcpack" }).click();
  const file = await download;
  const files = unzipSync(await readFile(await file.path()));
  expect(strFromU8(files["LICENSE.txt"])).toBe(await readFile("../LICENSE", "utf8"));
  expect(strFromU8(files["CREDITS.txt"])).toContain("CubeConverter contributors · MIT");
  await gallery.getByText("Pip").click();
  await page.locator("input[type=file]").setInputFiles({
    name: file.suggestedFilename(),
    mimeType: "application/zip",
    buffer: await readFile(await file.path()),
  });
  await expect(stats).toContainText("geometry.scout");
  await expect(page.getByLabel("Animation", { exact: true }).locator("option:checked")).toHaveText(
    "Entity playback",
  );
  await page
    .getByLabel("Animation", { exact: true })
    .selectOption({ label: "animation.scout.demo" });
  await expect(page.getByLabel("Animation", { exact: true })).toHaveValue("0");
  await expect(page.getByLabel("Texture", { exact: true })).toHaveValue("0");
  await expect(page).toHaveURL("/");
});

test("social previews and search metadata work without JavaScript", async ({ browser }) => {
  const page = await browser.newPage({ javaScriptEnabled: false });
  try {
    await page.goto("/?example=dragon");
    const home = "https://cubeconverter.pistonmaster.net/";
    await expect(page.locator('link[rel="canonical"]')).toHaveAttribute("href", home);
    await expect(page.locator('meta[property="og:url"]')).toHaveAttribute("content", home);
    for (const selector of ['meta[property="og:image"]', 'meta[name="twitter:image"]'])
      await expect(page.locator(selector)).toHaveAttribute("content", home + "social.png");
    const app = JSON.parse(await page.locator('script[type="application/ld+json"]').innerText());
    expect(app.url).toBe(home);
    const discord = JSON.parse(
      await page.locator('script[id="discord:component-embed"]').innerText(),
    );
    expect(discord.component.components[2].components[0].url).toBe(home);
    const image = await page.request.get("/social.png");
    expect(image.headers()["content-type"]).toBe("image/png");
    expect(await (await page.request.get("/robots.txt")).text()).toContain(home + "sitemap.xml");
    expect(await (await page.request.get("/sitemap.xml")).text()).toContain(
      "<loc>" + home + "</loc>",
    );
  } finally {
    await page.close();
  }
});

test("preview and export the seven third-party packs", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/");
  const stats = page.locator("small");
  await expect(stats).toContainText("geometry.frost_moose", { timeout: 90000 });
  const gallery = page.getByRole("navigation", { name: "Example models" });
  for (const id of [
    "frost_moose",
    "biceson",
    "nardolphle",
    "sheepomelon",
    "eliza",
    "dream_turkey",
    "bow",
  ]) {
    if (id === "bow") await page.getByRole("button", { name: "Community" }).click();
    await gallery.locator('a[href="?example=' + id + '"]').click();
    await expect(stats).toContainText(id);
    await expect(
      page.getByLabel("Animation", { exact: true }).locator("option:checked"),
    ).toHaveText("Entity playback");
    const state = page.getByLabel("Controller state");
    if (["frost_moose", "biceson", "sheepomelon"].includes(id))
      await expect(state).toContainText("move / default");
    if (id === "nardolphle") await expect(state).toContainText("general / default");
    if (id === "eliza") await expect(state).toContainText("move / walking");
    await expect(state).not.toContainText("Missing:");
    await expect(page.getByLabel("Texture", { exact: true })).not.toHaveValue("-1");
    const canvas = page.locator("canvas");
    const before = await canvas.screenshot();
    await page.getByRole("slider", { name: "Time" }).evaluate((slider: HTMLInputElement) => {
      slider.value = "1.25";
      slider.dispatchEvent(new Event("input", { bubbles: true }));
    });
    await expect(page.locator(".time output")).toContainText("1.25 /");
    expect((await canvas.screenshot()).equals(before), id).toBe(false);
    const download = page.waitForEvent("download", { timeout: 10000 });
    await page.getByRole("button", { name: "Export Java" }).click();
    const item = JSON.parse(await readFile(await (await download).path(), "utf8"));
    expect(item.elements.length).toBeGreaterThan(0);
    const archive = page.waitForEvent("download");
    await page.getByRole("button", { name: "Download .mcpack" }).click();
    const files = unzipSync(await readFile(await (await archive).path()));
    expect(Object.keys(files).some((path) => /^(entity|attachables)\//.test(path))).toBe(true);
    if (id === "eliza")
      expect(Object.keys(files).some((path) => path.startsWith("animation_controllers/"))).toBe(
        true,
      );
    expect(files["LICENSE.txt"].length).toBeGreaterThan(0);
    if (id === "bow") {
      expect(strFromU8(files["GPL-3.0.txt"])).toContain("GNU GENERAL PUBLIC LICENSE");
    } else {
      expect(strFromU8(files["LICENSE.txt"])).toContain("Microsoft Corporation");
    }
    expect(Object.keys(files)).toEqual(
      expect.arrayContaining([
        expect.stringMatching(/^animations\//),
        expect.stringMatching(/^textures\//),
        expect.stringMatching(/^models\//),
      ]),
    );
    await expect(page.getByRole("alert")).toHaveCount(0);
  }
  await page.getByLabel("Geometry", { exact: true }).selectOption("3");
  await expect(stats).toContainText("geometry.woc_bow_pulling_2");
  await expect(page.getByLabel("Texture", { exact: true })).toHaveValue("3");
});

test("Eliza changes pose while paused and can switch back to a single clip", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=eliza");
  const state = page.getByLabel("Controller state");
  await expect(state).toContainText("move / walking", { timeout: 90000 });
  const canvas = page.locator("canvas");
  const walking = await canvas.screenshot();
  await page.getByRole("button", { name: "Actor inputs" }).click();
  const sneaking = page.getByRole("checkbox", { name: "Sneaking" });
  await sneaking.check();
  await expect(state).toContainText("move / sneaking");
  expect(await canvas.screenshot()).not.toEqual(walking);
  await sneaking.uncheck();
  await expect(state).toContainText("move / walking");
  await page
    .getByLabel("Animation", { exact: true })
    .selectOption({ label: "animation.eliza.walk" });
  await expect(state).toHaveCount(0);
  await expect(page.locator(".time output")).toContainText("/ 4.00 s");
});

test("an uploaded controller overrides vanilla and receives the simulated game queries", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const files = zipSync({
    "test.geo.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.custom", texture_width: 16, texture_height: 16 },
          bones: [
            {
              name: "body",
              pivot: [0, 0, 0],
              cubes: [{ origin: [0, 0, 0], size: [2, 2, 2], uv: [0, 0] }],
            },
          ],
        },
      ],
    }),
    "entity.json": json({
      "minecraft:client_entity": {
        description: {
          identifier: "demo:custom",
          geometry: { default: "geometry.custom" },
          animations: { move: "controller.animation.sheep.move", walk: "animation.walk" },
          scripts: { animate: ["move"] },
        },
      },
    }),
    "animation.json": json({
      animations: {
        "animation.walk": { loop: true, bones: { body: { position: [0, "q.ground_speed", 0] } } },
      },
    }),
    "controller.json": json({
      animation_controllers: {
        "controller.animation.sheep.move": {
          states: {
            default: { transitions: [{ swimming: "q.is_swimming" }] },
            swimming: { animations: ["walk"], transitions: [{ attack: "q.is_attacking" }] },
            attack: {},
          },
        },
      },
    }),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "custom.zip", mimeType: "application/zip", buffer: Buffer.from(files) });
  const state = page.getByLabel("Controller state");
  await expect(state).toContainText("move / default", { timeout: 90000 });
  await page.getByRole("button", { name: "Actor inputs" }).click();
  await page.getByRole("checkbox", { name: "Swimming" }).check();
  await expect(state).toContainText("move / swimming");
  await page.getByRole("checkbox", { name: "Attacking" }).check();
  await expect(state).toContainText("move / attack");
});

test("the bow follows its four authored draw stages, material and manual override", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=bow");
  const layer = page.getByLabel("Rendered layers");
  await expect(layer).toContainText("geometry.woc_bow_standby", { timeout: 90000 });
  const canvas = page.locator("canvas");
  const standby = await canvas.screenshot();
  for (const [stage, time] of ["0.33", "0.67", "1"].entries()) {
    await page.getByRole("slider", { name: "Time" }).evaluate((node: HTMLInputElement, t) => {
      node.value = t;
      node.dispatchEvent(new Event("input", { bubbles: true }));
    }, time);
    await expect(layer).toContainText("geometry.woc_bow_pulling_" + stage);
    await expect(layer).toContainText("mythril_bronze_bow_pulling_" + stage);
    await expect(page.getByLabel("Geometry", { exact: true })).toHaveValue(String(stage + 1));
    await expect(page.getByLabel("Texture", { exact: true })).toHaveValue(String(stage + 1));
  }
  expect(await canvas.screenshot()).not.toEqual(standby);
  await page.getByRole("button", { name: "Actor inputs" }).click();
  await page.getByRole("checkbox", { name: "Enchanted" }).check();
  await expect(layer).toContainText("entity_alphatest_glint");
  await page.getByLabel("Geometry", { exact: true }).selectOption("0");
  await expect(page.getByRole("checkbox", { name: "Follow render controllers" })).not.toBeChecked();
  await expect(page.locator("small")).toContainText("geometry.woc_bow_standby");
});

test("animated locators show axes and accept equipment independently of the model", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=eliza");
  await expect(page.locator("small")).toContainText("geometry.eliza", { timeout: 90000 });
  await page.getByRole("button", { name: "Attachments and effects" }).click();
  await expect(page.getByLabel("Attach to", { exact: true })).toHaveValue("lead");
  const canvas = page.locator("canvas");
  const bare = await canvas.screenshot();
  await page.getByRole("checkbox", { name: "Show locators" }).check();
  const axes = await canvas.screenshot();
  expect(axes).not.toEqual(bare);
  await page.getByLabel("Equipment", { exact: true }).selectOption("0");
  await expect.poll(async () => (await canvas.screenshot()).equals(axes)).toBe(false);
  const equipped = await canvas.screenshot();
  await page.getByRole("slider", { name: "Item rotation" }).press("End");
  expect(await canvas.screenshot()).not.toEqual(equipped);
  await page.getByLabel("Equipment", { exact: true }).selectOption("-1");
  await page.getByRole("checkbox", { name: "Show locators" }).uncheck();
  await expect.poll(async () => (await canvas.screenshot()).equals(bare)).toBe(true);
});

test("uploaded layers, visibility and timeline effects update the preview without a reload", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const pixels = await page.evaluate(() => {
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = 16;
    const ctx = canvas.getContext("2d")!;
    ctx.fillStyle = "white";
    ctx.fillRect(0, 0, 16, 16);
    const base = canvas.toDataURL();
    ctx.clearRect(0, 0, 16, 16);
    ctx.fillStyle = "red";
    ctx.fillRect(0, 0, 16, 8);
    return [base, canvas.toDataURL()].map((url) => url.split(",")[1]);
  });
  const archive = zipSync({
    "textures/base.png": Buffer.from(pixels[0], "base64"),
    "textures/overlay.png": Buffer.from(pixels[1], "base64"),
    "models/test.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.test", texture_width: 16, texture_height: 16 },
          bones: [
            {
              name: "body",
              pivot: [0, 0, 0],
              locators: { spark: [0, 3, -3] },
              cubes: [{ origin: [-2, 0, -2], size: [4, 4, 4], uv: [0, 0] }],
            },
          ],
        },
      ],
    }),
    "entity/test.json": json({
      "minecraft:client_entity": {
        description: {
          identifier: "test:actor",
          geometry: { default: "geometry.test" },
          materials: { default: "custom" },
          textures: { default: "textures/base", overlay: "textures/overlay" },
          render_controllers: ["controller.render.custom"],
          animations: { demo: "animation.test" },
          scripts: { animate: ["demo"] },
        },
      },
    }),
    "materials/test.material": json({ materials: { custom: { defines: ["EMISSIVE"] } } }),
    "render_controllers/test.json": json({
      render_controllers: {
        "controller.render.custom": {
          geometry: "geometry.default",
          textures: ["texture.default", "texture.overlay"],
          materials: [{ "*": "material.default" }],
          part_visibility: [{ body: "!q.is_sneaking" }],
          color: { r: "1-v.change", g: 1, b: 1, a: 1 },
          uv_anim: { offset: [0, "q.life_time"], scale: [1, 1] },
        },
      },
    }),
    "animations/test.json": json({
      animations: {
        "animation.test": {
          animation_length: 2,
          timeline: { "0.25": "v.change = 1;" },
          particle_effects: { "0.5": { effect: "flash", locator: "spark" } },
          sound_effects: { "0.5": { effect: "click" } },
        },
      },
    }),
  });
  await page.locator("input[type=file]").setInputFiles({
    name: "effects.zip",
    mimeType: "application/zip",
    buffer: Buffer.from(archive),
  });
  await expect(page.getByLabel("Rendered layers")).toContainText(
    "textures/base · textures/overlay · custom",
    { timeout: 90000 },
  );
  const canvas = page.locator("canvas");
  const before = await canvas.screenshot();
  await page.getByRole("slider", { name: "Time" }).evaluate((node: HTMLInputElement) => {
    node.value = "0.5";
    node.dispatchEvent(new Event("input", { bubbles: true }));
  });
  await expect(page.getByLabel("Latest effect")).toContainText("particle · flash · spark");
  await expect(page.getByLabel("Latest effect")).toContainText("sound · click");
  const tinted = await canvas.screenshot();
  expect(tinted).not.toEqual(before);
  await page.getByRole("button", { name: "Actor inputs" }).click();
  await page.getByRole("checkbox", { name: "Sneaking" }).check();
  await expect.poll(async () => (await canvas.screenshot()).equals(tinted)).toBe(false);
  await expect(page.getByRole("alert")).toHaveCount(0);
});

test("a dependent pack inherits geometry from its base when opened first", async ({ page }) => {
  await page.goto("/?example=pip");
  const base = { uuid: "00000000-0000-0000-0000-000000000001", version: [1, 0, 0] };
  const child = { ...base, uuid: "00000000-0000-0000-0000-000000000002" };
  const pack = (name: string, manifest: unknown, geometry: unknown) => ({
    name: name + ".mcpack",
    mimeType: "application/zip",
    buffer: Buffer.from(
      zipSync({
        "manifest.json": strToU8(JSON.stringify(manifest)),
        ["models/" + name + ".json"]: strToU8(JSON.stringify(geometry)),
      }),
    ),
  });
  const bone = (name: string, y: number) => ({
    name,
    pivot: [0, y, 0],
    cubes: [{ origin: [0, y, 0], size: [2, 2, 2], uv: [0, 0] }],
  });
  await page
    .locator("input[type=file]")
    .setInputFiles([
      pack(
        "extension",
        { header: child, dependencies: [base] },
        { "geometry.child:geometry.base": { bones: [bone("head", 2)] } },
      ),
      pack(
        "base",
        { header: base },
        { "geometry.base": { texturewidth: 16, textureheight: 16, bones: [bone("body", 0)] } },
      ),
    ]);
  await expect(page.locator("small")).toContainText("geometry.base · 1 bones · 1 cubes", {
    timeout: 90000,
  });
  await page.getByLabel("Geometry", { exact: true }).selectOption({ label: "geometry.child" });
  await expect(page.locator("small")).toContainText("geometry.child · 2 bones · 2 cubes");
  await expect(page.getByRole("alert")).toHaveCount(0);
});

test("polygon-only packs respect depth, custom blending and actor tints", async ({ page }) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const files = zipSync({
    "mesh.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.flag", texture_width: 16, texture_height: 16 },
          bones: [
            {
              name: "flag",
              pivot: [0, 0, 0],
              poly_mesh: {
                positions: [
                  [-4, 0, 0],
                  [-4, 8, 0],
                  [4, 8, 0],
                  [4, 0, 0],
                ],
                normals: [[0, 0, -1]],
                uvs: [
                  [0, 16],
                  [0, 0],
                  [16, 0],
                  [16, 16],
                ],
                polys: [
                  [
                    [0, 0, 0],
                    [1, 0, 1],
                    [2, 0, 2],
                    [3, 0, 3],
                  ],
                ],
              },
            },
          ],
        },
      ],
    }),
    "actor.json": json({
      "minecraft:client_entity": {
        description: {
          identifier: "demo:flag",
          geometry: { default: "geometry.flag" },
          textures: { default: "textures/flag" },
          materials: { base: "flag", hidden: "never", clear: "clear" },
          render_controllers: ["controller.render.flag"],
        },
      },
    }),
    "flag.material": json({
      materials: {
        flag: { defines: ["EMISSIVE"], states: ["DisableCulling"] },
        "never:flag": { depthFunc: "Never" },
        "clear:flag": { blendSrc: "Zero", blendDst: "One" },
      },
    }),
    "render.json": json({
      render_controllers: {
        "controller.render.flag": {
          geometry: "Geometry.default",
          textures: ["Texture.default"],
          arrays: {
            materials: { "Array.look": ["Material.base", "Material.hidden", "Material.clear"] },
          },
          materials: [{ "*": "Array.look[q.is_sneaking + 2*q.is_sprinting]" }],
          is_hurt_color: { r: 1, g: 0, b: 0, a: 1 },
          on_fire_color: { r: 0, g: 1, b: 0, a: 1 },
        },
      },
    }),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "flag.zip", mimeType: "application/zip", buffer: Buffer.from(files) });
  await expect(page.locator("small")).toContainText("0 cubes · 1 polygons", { timeout: 30000 });
  const canvas = page.locator("canvas");
  await page.getByRole("button", { name: "Actor inputs" }).click();
  const check = (name: string) => page.getByRole("checkbox", { name, exact: true });
  const plain = await canvas.screenshot();
  await check("Hurt").check();
  await expect.poll(async () => (await canvas.screenshot()).equals(plain)).toBe(false);
  const hurt = await canvas.screenshot();
  await check("On fire").check();
  await expect.poll(async () => (await canvas.screenshot()).equals(hurt)).toBe(false);
  const fire = await canvas.screenshot();
  await check("Sneaking").check();
  await expect(page.getByLabel("Rendered layers")).toContainText("never");
  const hidden = await canvas.screenshot();
  expect(hidden.equals(fire)).toBe(false);
  await check("Sneaking").uncheck();
  await check("Sprinting").check();
  await expect(page.getByLabel("Rendered layers")).toContainText("clear");
  await expect.poll(async () => (await canvas.screenshot()).equals(hidden)).toBe(true);
});

test("equipped geometry follows the slot binding and shared atlas composition exports both parts", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const bone = (name: string, x: number) => ({
    name,
    pivot: [x, 0, 0],
    cubes: [{ origin: [x, 0, 0], size: [2, 2, 2], uv: [0, 0] }],
  });
  const files = zipSync({
    "models.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": [
        {
          description: { identifier: "geometry.owner", texture_width: 16, texture_height: 16 },
          bones: [bone("leftitem", -3), bone("rightitem", 3)],
        },
        {
          description: { identifier: "geometry.tool", texture_width: 16, texture_height: 16 },
          bones: [
            {
              ...bone("grip", 0),
              binding: "q.item_slot_to_bone_name(c.item_slot)",
              cubes: [{ origin: [0, 0, 0], size: [1, 6, 1], uv: [0, 0] }],
            },
          ],
        },
      ],
    }),
    "tool.json": json({
      "minecraft:attachable": {
        description: {
          identifier: "demo:tool",
          geometry: { default: "geometry.tool" },
          item: { "demo:tool": "1" },
        },
      },
    }),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "tool.zip", mimeType: "application/zip", buffer: Buffer.from(files) });
  await expect(page.locator("small")).toContainText("geometry.owner", { timeout: 30000 });
  await page.getByRole("button", { name: "Attachments and effects" }).click();
  await page.getByLabel("Equipment", { exact: true }).selectOption("2");
  const anchor = page.getByLabel("Attach to", { exact: true });
  await expect(anchor).toHaveValue("Bone · rightitem");
  await expect(page.getByLabel("Bound item")).toHaveText("demo:tool");
  const right = await page.locator("canvas").screenshot();
  await page.getByLabel("Item slot").selectOption("slot.weapon.offhand");
  await expect(anchor).toHaveValue("Bone · leftitem");
  await expect
    .poll(async () => (await page.locator("canvas").screenshot()).equals(right))
    .toBe(false);
  await page.getByRole("checkbox", { name: "Compose with shared atlas" }).check();
  await expect(page.locator("small")).toContainText("3 bones · 3 cubes");
  await page.getByRole("button", { name: "Add shared part" }).click();
  await expect(page.locator("small")).toContainText("4 bones · 4 cubes");
  await page.getByLabel("Parent 2").selectOption("rightitem");
  await expect(page.locator("small")).toContainText("4 bones · 4 cubes");
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Export Java" }).click();
  expect(JSON.parse(await readFile(await (await download).path(), "utf8")).elements).toHaveLength(
    4,
  );
});

test("manual inspection pairs different aliases, honors explicit texture choices and stops one-shot clips", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const png = Buffer.from(
    await page.evaluate(() => document.createElement("canvas").toDataURL().split(",")[1]),
    "base64",
  );
  const files = zipSync({
    "models.json": json({
      format_version: "1.12.0",
      "minecraft:geometry": ["one", "two"].map((id, i) => ({
        description: { identifier: "geometry." + id, texture_width: 16, texture_height: 16 },
        bones: [
          {
            name: "body",
            pivot: [i, 0, 0],
            cubes: [{ origin: [0, 0, 0], size: [2, 2, 2], uv: [0, 0] }],
          },
        ],
      })),
    }),
    "textures/two.png": png,
    "textures/stripe.png": png,
    "actor.json": json({
      "minecraft:client_entity": {
        description: {
          identifier: "demo:layers",
          geometry: { a: "geometry.one", b: "geometry.two" },
          textures: { red: "textures/two", blue: "textures/stripe" },
          render_controllers: ["controller.render.pair"],
        },
      },
    }),
    "render.json": json({
      render_controllers: {
        "controller.render.pair": {
          arrays: {
            geometries: { "Array.models": ["Geometry.a", "Geometry.b"] },
            textures: { "Array.skins": ["Texture.red", "Texture.blue"] },
          },
          geometry: "Array.models[q.variant]",
          textures: ["Array.skins[q.variant]"],
        },
      },
    }),
    "motion.json": json({
      animations: {
        "animation.jump": {
          animation_length: 0.25,
          start_delay: 0.25,
          bones: { body: { position: [0, 1, 0] } },
        },
      },
    }),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "pair.zip", mimeType: "application/zip", buffer: Buffer.from(files) });
  await expect(page.locator("small")).toContainText("geometry.one", { timeout: 30000 });
  await page.getByLabel("Geometry", { exact: true }).selectOption("1");
  await expect(page.locator("small")).toContainText("geometry.two");
  const texture = page.getByLabel("Texture", { exact: true });
  await expect(texture.locator("option:checked")).toHaveText("textures/stripe.png");
  await texture.selectOption("0");
  await page.getByLabel("Animation", { exact: true }).selectOption("0");
  await expect(page.locator(".time output")).toContainText("0.00 / 0.50");
  await expect(texture.locator("option:checked")).toHaveText("textures/two.png");
  await page.getByRole("button", { name: "Play", exact: true }).click();
  await expect(page.locator(".time output")).toContainText("0.50 / 0.50");
  await expect(page.getByRole("button", { name: "Play", exact: true })).toBeVisible();
});

test("authored bounds, display pivots and face materials survive block export", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=frost_moose");
  await expect(page.locator("small")).toContainText("geometry.frost_moose", { timeout: 90000 });
  const canvas = page.locator("canvas");
  const bounds = page.getByRole("checkbox", { name: "Show visible bounds" });
  const original = await canvas.screenshot();
  await bounds.check();
  await expect.poll(async () => (await canvas.screenshot()).equals(original)).toBe(false);
  await bounds.uncheck();
  await expect.poll(async () => (await canvas.screenshot()).equals(original)).toBe(true);
  const [red, green] = await page.evaluate(() => {
    const c = document.createElement("canvas");
    c.width = c.height = 16;
    const ctx = c.getContext("2d")!;
    return ["red", "lime"].map((color) => {
      ctx.fillStyle = color;
      ctx.fillRect(0, 0, 16, 16);
      return c.toDataURL().split(",")[1];
    });
  });
  const archive = zipSync({
    "models/box.json": strToU8(
      JSON.stringify({
        "minecraft:geometry": [
          {
            description: { identifier: "geometry.trim", texture_width: 16, texture_height: 16 },
            item_display_transforms: {
              gui: { rotation: [0, 0, 45], rotation_pivot: [1, 0, 0], scale: [0.6, 0.6, 0.6] },
            },
            bones: [
              {
                name: "box",
                pivot: [0, 0, 0],
                cubes: [
                  {
                    origin: [-2, 0, -1],
                    size: [4, 6, 2],
                    uv: {
                      north: { uv: [0, 0], material_instance: "trim" },
                      east: { uv: [0, 0], material_instance: "side" },
                      up: { uv: [0, 0], material_instance: "side" },
                    },
                  },
                ],
              },
            ],
          },
        ],
      }),
    ),
    "textures/trim.png": Buffer.from(red, "base64"),
    "textures/side.png": Buffer.from(green, "base64"),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "box.zip", mimeType: "application/zip", buffer: Buffer.from(archive) });
  await expect(page.locator("small")).toContainText("geometry.trim");
  await page.getByRole("button", { name: "Face materials" }).click();
  const normal = await canvas.screenshot();
  await page.getByLabel("trim", { exact: true }).selectOption("1");
  await expect.poll(async () => (await canvas.screenshot()).equals(normal)).toBe(false);
  const greenBox = await canvas.screenshot();
  await page.getByLabel("Display context").selectOption("gui");
  await expect.poll(async () => (await canvas.screenshot()).equals(greenBox)).toBe(false);
  const download = page.waitForEvent("download");
  await page.getByRole("button", { name: "Export block" }).click();
  const file = await download;
  expect(file.suggestedFilename()).toBe("block.json");
  const model = JSON.parse(await readFile(await file.path(), "utf8"));
  expect(model.display).toBeUndefined();
  expect(model.elements[0].faces.north.texture).toBe("#material_trim");
  expect(model.textures.material_side).toBe("block/side");
});

test("equipped effects follow the tool locator, use emitter aliases and run parent setup", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const json = (doc: unknown) => strToU8(JSON.stringify(doc));
  const model = (name: string, size: number) => ({
    description: { identifier: "geometry." + name, texture_width: 16, texture_height: 16 },
    bones: [
      {
        name: "rightitem",
        pivot: [0, 0, 0],
        locators: name === "item" ? { spark: [0, 0, -3] } : {},
        cubes: [
          { origin: [-size / 2, -size / 2, -size / 2], size: [size, size, size], uv: [0, 0] },
        ],
      },
    ],
  });
  const files = zipSync({
    "sounds/click.wav": new Uint8Array([0]),
    "sound_definitions.json": json({
      sound_definitions: { "demo.click": { sounds: ["sounds/click"] } },
    }),
    "models.json": json({ "minecraft:geometry": [model("host", 4), model("item", 1)] }),
    "host.json": json({
      "minecraft:client_entity": {
        description: {
          identifier: "demo:host",
          geometry: { default: "geometry.host" },
          animations: { move: "animation.host" },
          scripts: { initialize: ["v.grip=0;"], animate: ["move"] },
        },
      },
    }),
    "item.json": json({
      "minecraft:attachable": {
        description: {
          identifier: "demo:item",
          geometry: { default: "geometry.item" },
          animations: { pulse: "animation.pulse" },
          particle_emitters: { glow: "demo:glow" },
          sound_effects: { click: "demo.click" },
          scripts: { parent_setup: ["v.grip=1;"], animate: ["pulse"] },
        },
      },
    }),
    "particle.json": json({
      particle_effect: {
        description: { identifier: "demo:glow" },
        components: {
          "minecraft:particle_lifetime_expression": { max_lifetime: 1.5 },
          "minecraft:particle_appearance_tinting": { color: [0, 1, 0, 1] },
        },
      },
    }),
    "animations.json": json({
      animations: {
        "animation.host": { loop: true, bones: { rightitem: { position: [0, "v.grip", 0] } } },
        "animation.pulse": {
          animation_length: 3,
          particle_effects: { "0.25": { effect: "glow", locator: "spark" } },
          sound_effects: { "0.25": { effect: "click" } },
        },
      },
    }),
  });
  await page.locator("input[type=file]").setInputFiles({
    name: "effects.zip",
    mimeType: "application/zip",
    buffer: Buffer.from(files),
  });
  await expect(page.locator("small")).toContainText("geometry.host", { timeout: 90000 });
  const canvas = page.locator("canvas");
  // Exclude the fractional border that can move by one pixel when the sidebar scrolls.
  async function capture() {
    await canvas.scrollIntoViewIfNeeded();
    const { x, y, width, height } = (await canvas.boundingBox())!;
    return page.screenshot({
      clip: {
        x: Math.round(x) + 8,
        y: Math.round(y) + 8,
        width: Math.floor(width) - 16,
        height: Math.floor(height) - 16,
      },
    });
  }
  const bare = await capture();
  await page.getByRole("button", { name: "Attachments and effects" }).click();
  await page.evaluate(() => {
    HTMLMediaElement.prototype.play = async function () {
      document.body.dataset.played = this.src;
    };
  });
  await page.getByLabel("Play pack sounds").check();
  const equipment = page.getByLabel("Equipment", { exact: true });
  await equipment.selectOption("2");
  await expect.poll(async () => (await capture()).equals(bare)).toBe(false);
  const equipped = await capture();
  const seek = async (time: string) => {
    await page.getByRole("slider", { name: "Time" }).evaluate((n: HTMLInputElement, t) => {
      n.value = t;
      n.dispatchEvent(new Event("input", { bubbles: true }));
    }, time);
    await expect(page.locator(".time output")).toContainText(time + " /");
  };
  await seek("0.25");
  await expect(page.getByLabel("Latest effect")).toContainText("particle · glow · spark");
  await expect(page.getByLabel("Latest effect")).toContainText("sound · click");
  await expect(page.locator("body")).toHaveAttribute("data-played", /^blob:/);
  await seek("1.00");
  expect((await capture()).equals(equipped)).toBe(false);
  await seek("2.00");
  expect((await capture()).equals(equipped)).toBe(true);
  await equipment.selectOption("-1");
  await expect.poll(async () => (await capture()).equals(bare)).toBe(true);
});

test("uploaded overrides keep the winning geometry and preserve alpha across the Java bridge", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const png = await page.evaluate(() => {
    const c = document.createElement("canvas");
    c.width = 4;
    c.height = 1;
    const ctx = c.getContext("2d")!,
      image = ctx.createImageData(4, 1);
    for (const [x, a] of [0, 1, 2, 255].entries()) image.data.set([255, 0, 0, a], x * 4);
    ctx.putImageData(image, 0, 0);
    return c.toDataURL().split(",")[1];
  });
  const geometry = (bone: object) =>
    strToU8(
      JSON.stringify({
        "minecraft:geometry": [
          {
            description: { identifier: "geometry.sprite", texture_width: 4, texture_height: 1 },
            bones: [{ name: "sprite", ...bone }],
          },
        ],
      }),
    );
  const files = zipSync({
    "a.json": geometry({ cubes: [{ origin: [0, 0, 0], size: [1, 1, 1], uv: [0, 0] }] }),
    "b.json": geometry({ texture_meshes: ["icon"] }),
    "sprite.png": Buffer.from(png, "base64"),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "sprite.zip", mimeType: "application/zip", buffer: Buffer.from(files) });
  await expect(page.locator("small")).toContainText("geometry.sprite · 1 bones · 2 cubes", {
    timeout: 90000,
  });
  await expect(page.getByLabel("Geometry", { exact: true }).locator("option")).toHaveCount(1);
});

test("script-only actors respond to first person and expose inflated bone bounds", async ({
  page,
}) => {
  await page.emulateMedia({ reducedMotion: "reduce" });
  await page.goto("/?example=pip");
  const data = zipSync({
    "geometry.json": strToU8(
      JSON.stringify({
        "minecraft:geometry": [
          {
            description: { identifier: "geometry.gauge", texture_width: 16, texture_height: 16 },
            bones: [
              {
                name: "needle",
                cubes: [{ origin: [-2, -2, -2], size: [4, 4, 4], inflate: 1, uv: [0, 0] }],
              },
            ],
          },
        ],
      }),
    ),
    "entity.json": strToU8(
      JSON.stringify({
        "minecraft:client_entity": {
          description: {
            identifier: "demo:gauge",
            geometry: { default: "geometry.gauge" },
            scripts: {
              initialize: ["v.base=0.5;"],
              pre_animation: ["v.zoom=c.is_first_person ? v.base : 1;"],
              scale: "v.zoom",
            },
          },
        },
      }),
    ),
  });
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "gauge.zip", mimeType: "application/zip", buffer: Buffer.from(data) });
  await expect(page.locator("small")).toContainText("geometry.gauge", { timeout: 90000 });
  const canvas = page.locator("canvas");
  const original = await canvas.screenshot();
  await page.getByLabel("Display context").selectOption("firstperson");
  await expect.poll(async () => (await canvas.screenshot()).equals(original)).toBe(false);
  await page.getByLabel("Display context").selectOption("");
  await expect.poll(async () => (await canvas.screenshot()).equals(original)).toBe(true);
  await page.getByRole("combobox", { name: "Bone bounds", exact: true }).selectOption("needle");
  await expect(page.getByLabel("Authored cube bounds")).toHaveText("-3, -3, -3 to 3, 3, 3 px");
  await expect.poll(async () => (await canvas.screenshot()).equals(original)).toBe(false);
});

test("export options preserve element sources, fitting and separate transforms", async ({
  page,
}) => {
  await page.goto("/?example=pip");
  const model = {
    "minecraft:geometry": [
      {
        description: { identifier: "geometry.panel", texture_width: 16, texture_height: 16 },
        bones: [
          {
            name: "panel",
            texture_meshes: ["icon"],
            cubes: [
              {
                origin: [0, 0, 0],
                size: [2, 64, 3],
                pivot: [0, 0, 0],
                rotation: [20, 30, 0],
                uv: [0, 0],
              },
            ],
          },
        ],
      },
    ],
  };
  await page.locator("input[type=file]").setInputFiles({
    name: "panel.json",
    mimeType: "application/json",
    buffer: Buffer.from(JSON.stringify(model)),
  });
  await expect(page.locator("small")).toContainText("geometry.panel · 1 bones · 2 cubes", {
    timeout: 90000,
  });
  await page.getByRole("button", { name: "Export options" }).click();
  await page.getByRole("button", { name: "Inspect block elements" }).click();
  await page.getByRole("combobox", { name: "Block element", exact: true }).selectOption("1");
  await expect(page.getByLabel("Element source")).toContainText("up · icon");
  const download = async (name: string) => {
    const event = page.waitForEvent("download");
    await page.getByRole("button", { name, exact: true }).click();
    return readFile(await (await event).path());
  };
  await page.getByLabel("Item fitting").selectOption("custom");
  await page.getByLabel("Limit above").fill("12");
  await page.getByLabel("Item rotation format").selectOption("PRE_1_21_6");
  const legacy = JSON.parse((await download("Export Java")).toString());
  expect(legacy.elements[0].to[1]).toBeCloseTo(12);
  expect(legacy.elements[0].rotation.axis).toBeTruthy();
  expect(legacy.elements[1].faces.up.texture).toBe("#material_icon");
  const archive = unzipSync(await download("Export separate items"));
  const entries = JSON.parse(Buffer.from(archive["transforms.json"]).toString());
  expect(entries).toHaveLength(2);
  for (const entry of entries) {
    expect(entry.transform.translation).toBeDefined();
    expect(JSON.parse(Buffer.from(archive[entry.file]).toString()).elements).toHaveLength(1);
  }
});

test("Java model import retains implicit UVs, aliases and display transforms", async ({ page }) => {
  await page.goto("/?example=pip");
  const model = {
    textures: { top: "#all", all: "example:block/birch" },
    elements: [
      { from: [0, 0, 0], to: [16, 16, 16], faces: { north: { texture: "#top", tintindex: 2 } } },
    ],
    display: { gui: { scale: [0.5, 0.5, 0.5] } },
  };
  await page.locator("input[type=file]").setInputFiles({
    name: "birch.json",
    mimeType: "application/json",
    buffer: Buffer.from(JSON.stringify(model)),
  });
  await expect(page.locator("small")).toContainText("birch.json · 1 bones · 1 cubes", {
    timeout: 90000,
  });
  await page.getByLabel("Display context").selectOption("gui");
  const event = page.waitForEvent("download");
  await page.getByRole("button", { name: "Export Java" }).click();
  const item = JSON.parse(await readFile(await (await event).path(), "utf8"));
  expect(item.elements[0].faces.north).toEqual({
    ...model.elements[0].faces.north,
    uv: [0, 0, 16, 16],
  });
  expect(item.textures).toMatchObject(model.textures);
  expect(item.display).toEqual(model.display);
});

test("a wrapped pack replaces geometry and loads TGA textures from a selected subpack", async ({
  page,
}) => {
  const model = (name: string) =>
    strToU8(
      JSON.stringify({
        format_version: "1.12.0",
        "minecraft:geometry": [
          {
            description: { identifier: "geometry." + name, texture_width: 1, texture_height: 1 },
            bones: [{ name: "body", cubes: [{ origin: [0, 0, 0], size: [1, 1, 1], uv: [0, 0] }] }],
          },
        ],
      }),
    );
  const pack = zipSync({
    "wrap/manifest.json": strToU8(
      JSON.stringify({
        header: { uuid: "eca21e70-23dd-4e8f-8562-98ef4614733f", version: [1, 0, 0] },
        subpacks: [{ folder_name: "winter/high", name: "Winter in HD", memory_tier: 2 }],
      }),
    ),
    "wrap/models/body.json": model("base"),
    "wrap/subpacks/winter/high/models/body.json": model("winter"),
    "wrap/subpacks/winter/high/textures/winter.tga": new Uint8Array([
      0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 1, 0, 24, 0, 128, 0, 0, 255,
    ]),
  });
  await page.goto("/?example=pip");
  const second = zipSync({
    "manifest.json": strToU8(
      JSON.stringify({
        header: { uuid: "77cd4842-11ac-4f06-affe-c4d36c501fc9", version: [1, 0, 0] },
        subpacks: [{ folder_name: "night" }],
      }),
    ),
  });
  await page.locator("input[type=file]").setInputFiles([
    { name: "winter.mcpack", mimeType: "application/zip", buffer: Buffer.from(pack) },
    { name: "night.mcpack", mimeType: "application/zip", buffer: Buffer.from(second) },
  ]);
  await expect(page.locator("small")).toContainText("geometry.base");
  await expect(page.getByLabel("Subpack 1").locator("option").last()).toHaveText("Winter in HD");
  // Select both variants in the same turn, before the first image finishes decoding.
  await page.getByLabel(/^Subpack [12]/).evaluateAll((fields) => {
    for (const field of fields) {
      (field as HTMLSelectElement).selectedIndex = 1;
      field.dispatchEvent(new Event("change", { bubbles: true }));
    }
  });
  await expect(page.getByLabel("Subpack 2")).toHaveValue("night");
  await expect(page.locator("small")).toContainText("geometry.winter");
  await expect(page.getByLabel("Texture", { exact: true }).locator("option:checked")).toContainText(
    "winter.tga",
  );
  await page.getByLabel("Subpack 1").selectOption("");
  await expect(page.locator("small")).toContainText("geometry.base");
});

test("the viewer resolves atlas aliases and skips zero-weight sound samples", () => {
  const tiles = JSON.parse(
    Viewer.atlas(
      JSON.stringify({
        texture_data: { flag: { textures: [{ path: "textures/blue" }, "textures/red"] } },
      }),
    ),
  );
  const pack: Pack = {
    models: [],
    clips: [],
    tiles,
    textures: [{ label: "blue.png", url: "blue" }],
  };
  expect(textureURL(pack, "flag")).toBe("blue");
  const sounds = JSON.parse(
    Viewer.sounds(
      JSON.stringify({
        missing: { sounds: [] },
        bell: {
          sounds: [
            { name: "disabled", weight: 0 },
            { name: "ding", volume: 0.5, pitch: 1.25 },
          ],
        },
      }),
    ),
  );
  expect(sounds).toEqual({ bell: ["ding", 0.5, 1.25] });
});
