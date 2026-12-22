import { defineConfig } from "@playwright/test";

export default defineConfig({
  testDir: "e2e",
  timeout: 120000,
  expect: { timeout: 20000 },
  use: {
    baseURL: "http://127.0.0.1:4174",
    launchOptions: { executablePath: process.env.CHROME, args: ["--enable-unsafe-swiftshader"] },
  },
  webServer: {
    command: "bunx --no-install vite preview --host 127.0.0.1 --port 4174 --strictPort",
    url: "http://127.0.0.1:4174",
  },
});
