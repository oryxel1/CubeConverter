import { strToU8, zipSync, unzipSync } from "fflate";
import { expect, test } from "@playwright/test";
import { readFile } from "node:fs/promises";

test("scrub and inspect a pose while exporting the original model", async ({ page }) => {
  const errors: string[] = [];
  // Some static hosts always return 200. CheerpJ must seek in local JARs.
  const ranges: string[] = [];
  page.on("request", (request) => {
    if (new URL(request.url()).pathname.startsWith("/java/") && request.headers().range)
      ranges.push(request.url());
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
  expect(ranges).toEqual([]);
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
  await gallery.getByText("Pip").click();
  await page.locator("input[type=file]").setInputFiles({
    name: file.suggestedFilename(),
    mimeType: "application/zip",
    buffer: await readFile(await file.path()),
  });
  await expect(stats).toContainText("geometry.scout");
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
    expect(files["LICENSE.txt"].length).toBeGreaterThan(0);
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
