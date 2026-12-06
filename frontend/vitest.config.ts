import { defineConfig } from "vitest/config";

/**
 * Vitest is configured separately from vite.config.ts so that the build config
 * stays a plain Vite config (Vite 8 removed the `test` field typing).
 */
export default defineConfig({
  test: {
    environment: "jsdom",
    globals: true,
    include: ["tests/**/*.test.ts", "tests/**/*.test.tsx"],
    setupFiles: ["tests/setup.ts"],
  },
});
