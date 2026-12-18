import { defineConfig } from 'vitest/config';
import { svelte } from '@sveltejs/vite-plugin-svelte';

// The site is served from voimakiikari.fi, with the cache server behind /api on the same
// origin (see server/Caddyfile). In development, /api is proxied to a local or remote
// server: VOIMAKIIKARI_API=https://api.voimakiikari.net npm run dev
const api = process.env.VOIMAKIIKARI_API ?? 'http://localhost:8080';

// Shown in the footer. server/deploy.sh passes the package version and the last commit that
// changed web/; other builds (dev server, CI) say dev.
const version = process.env.VOIMAKIIKARI_VERSION?.trim() || 'dev';

export default defineConfig({
  plugins: [svelte()],
  define: { __WEB_VERSION__: JSON.stringify(version) },
  // Relative asset paths, so a build also works from a sub-path or a file preview.
  base: './',
  server: {
    // The outline map is read from the Android app's assets, one level up.
    fs: { allow: ['..'] },
    proxy: {
      '/api': { target: api, changeOrigin: true, rewrite: (p) => p.replace(/^\/api/, '') },
    },
  },
  test: { include: ['src/**/*.test.ts'] },
});
