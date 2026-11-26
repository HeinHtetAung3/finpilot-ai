import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// Backend origin used by the dev-server proxy. Override with FINPILOT_API_ORIGIN if the API runs elsewhere.
const apiOrigin = process.env.FINPILOT_API_ORIGIN ?? 'http://localhost:8081';

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss()],
  // A second Vite (the end-to-end run) must not share the dependency cache with the dev server: when one
  // re-optimises dependencies it rewrites the cache under the other.
  cacheDir: process.env.FINPILOT_VITE_CACHE_DIR ?? 'node_modules/.vite',
  server: {
    port: 5173,
    strictPort: true,
    // Same-origin in development: the browser only talks to Vite, which forwards API calls.
    // This avoids CORS entirely locally and mirrors a production reverse-proxy setup.
    proxy: {
      '/api': { target: apiOrigin, changeOrigin: false },
      '/actuator/health': { target: apiOrigin, changeOrigin: false },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    restoreMocks: true,
    css: false,
    // Playwright end-to-end specs run with `npm run e2e`, not with Vitest.
    exclude: ['**/node_modules/**', 'e2e/**'],
  },
});
