import { defineConfig, devices } from '@playwright/test';

/**
 * End-to-end tests against a real backend and PostgreSQL. Playwright starts its own backend (port 8082) on the
 * disposable test database `finpilot_test` and its own Vite (port 5174), so the development servers and `finpilot_dev`
 * are never touched. Do not run this while the backend integration tests run: they wipe `finpilot_test`.
 */
const BACKEND_PORT = 8082;
const FRONTEND_PORT = 5174;

export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: true,
  workers: 2,
  retries: 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: `http://localhost:${FRONTEND_PORT}`,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] }, testIgnore: /phone\.spec/ },
    { name: 'phone', use: { ...devices['Pixel 7'] }, testMatch: /phone\.spec/ },
  ],
  webServer: [
    {
      command:
        process.platform === 'win32'
          ? '.\\mvnw.cmd -q spring-boot:run'
          : './mvnw -q spring-boot:run',
      cwd: '../backend',
      // Kept in the output: if a server stops during a run, its last lines say why (an intermittent stop of the
      // test servers on Windows was never explained; it did not happen while their output was captured).
      stdout: 'pipe',
      url: `http://localhost:${BACKEND_PORT}/actuator/health`,
      timeout: 240_000,
      reuseExistingServer: false,
      env: {
        SERVER_PORT: String(BACKEND_PORT),
        DB_NAME: 'finpilot_test',
        // Every test starts its own demo from the same address.
        FINPILOT_DEMO_SESSION_CREATION_LIMIT_PER_HOUR: '10000',
        FINPILOT_DEMO_MUTATION_LIMIT_PER_MINUTE: '10000',
        // finpilot_test keeps the workspaces of earlier test runs; the cap of 300 is for the real demo only.
        FINPILOT_DEMO_MAX_ACTIVE_WORKSPACES: '100000',
      },
    },
    {
      // The built app, served as it will be in production: the dev server transforms modules on request, and under
      // two test browsers on Windows it stopped without any message now and then. Its own output folder, so the
      // developer's `dist` is untouched; `vite preview` uses the same /api proxy as the dev server.
      command: `npx vite build --outDir dist-e2e --emptyOutDir --logLevel warn && npx vite preview --outDir dist-e2e --port ${FRONTEND_PORT} --strictPort`,
      stdout: 'pipe',
      url: `http://localhost:${FRONTEND_PORT}`,
      timeout: 120_000,
      reuseExistingServer: false,
      env: {
        FINPILOT_API_ORIGIN: `http://localhost:${BACKEND_PORT}`,
        // Own dependency cache, so a dev server running at the same time cannot disturb this one.
        FINPILOT_VITE_CACHE_DIR: 'node_modules/.vite-e2e',
      },
    },
  ],
});
