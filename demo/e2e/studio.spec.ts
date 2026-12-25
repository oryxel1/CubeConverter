import { expect, test } from "@playwright/test";

test("inspect the sample stack across workspaces", async ({ page }) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(String(error)));
  await page.goto("/?example=pip");
  await page.getByRole("button", { name: "Load sample stack" }).click();
  const tab = (name: string) => page.getByRole("tab", { name, exact: true }).click();
  await expect(page.locator(".layers")).toContainText("Pip workshop");
  for (const name of [
    "Packs",
    "Textures",
    "Entities",
    "MoLang",
    "Particles",
    "Sounds",
    "Environment",
    "JSON UI",
    "Languages",
    "Skins",
    "Conversion",
    "Validation",
  ]) {
    await tab(name);
    const panel = page.locator(".inspector");
    await expect(panel).toBeVisible({ timeout: 5000 });

    await expect(panel).not.toContainText("No matching resources");
    await expect(page.getByRole("alert")).toHaveCount(0, { timeout: 1500 });
    if (name === "Environment") await expect(panel).toContainText("90000 lux");
    if (name === "JSON UI") {
      await page.locator(".list").getByText("studio.welcome").click();
      await expect(panel.locator(".control")).toHaveText("Workshop");
    }
    if (name === "MoLang") {
      await expect(panel.locator("output")).toHaveText(["2.0", "2.0", "2.0"]);
      await panel.getByText("Compare operator precedence").click();
      await expect(panel.locator("output")).toHaveText(["0.0", "0.0", "1.0"]);
    }
    if (name === "Sounds") {
      await panel.getByText("Play weighted sample").click();
      await expect
        .poll(() => panel.locator("audio").evaluate((a: HTMLAudioElement) => a.readyState))
        .toBeGreaterThan(1);
    }
    if (name === "Languages") await expect(panel).toContainText("Good evening, Alex!");
    if (name === "Skins") await expect(panel.locator("canvas")).toBeVisible();
  }
  await page.getByLabel("Pack index target").selectOption("1.17.0");
  await expect(page.locator(".list")).toContainText("requires a newer engine");
  await page.getByLabel("Pack index target").selectOption("1.26.70");
  await tab("Packs");
  await page.getByLabel("Raise Pip workshop.mcpack").click();
  await expect(page.locator(".layers")).toContainText("1 · Night shift");
  await tab("Languages");
  await expect(page.locator(".inspector")).toContainText("Welcome, Alex!");
  await tab("Models");
  await expect(page.getByLabel("Interactive model")).toBeVisible();
  expect(errors).toEqual([]);
});
test("open language and invalid JSON files without geometry", async ({ page }) => {
  await page.goto("/?example=pip");
  await page.locator("input[type=file]").setInputFiles([
    { name: "en_US.lang", mimeType: "text/plain", buffer: Buffer.from("hello=Hi %s") },
    { name: "broken.json", mimeType: "application/json", buffer: Buffer.from("{\n invalid") },
  ]);
  await expect(page.locator(".layers")).toBeVisible();
  await page.getByRole("tab", { name: "Languages" }).click();
  await expect(page.locator(".inspector")).toContainText("Hi Alex");
  await page.getByRole("tab", { name: "Validation" }).click();
  await expect(page.locator(".list")).toContainText("broken.json");
});

test("inspect subpack provenance and language fallback on a phone", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/?example=pip");
  await page.getByRole("button", { name: "Load sample stack" }).click();
  await page.getByLabel("Subpack for Pip workshop.mcpack").selectOption("dusk");
  await page.getByLabel("Filter resources").fill("de_DE");
  await expect(page.locator(".inspector")).toContainText("subpacks/dusk/texts/de_DE.lang");
  await page.getByRole("tab", { name: "Languages" }).click();
  await expect(page.locator(".inspector")).toContainText("Guten Abend, Alex!");
  await page.getByLabel("Filter resources").fill("skin.pip");
  await expect(page.locator(".inspector")).toContainText("Workshop pilot (en_US)");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});
