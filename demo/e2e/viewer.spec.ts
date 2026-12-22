import { strToU8, zipSync } from "fflate";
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
  await page.goto("/");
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
