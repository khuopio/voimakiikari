# web

The Voimakiikari web app for voimakiikari.fi: the same views as the Android app, in the browser. TypeScript, Svelte 5 and Vite, with [uPlot](https://github.com/leeoniya/uPlot) for charts. It reads only the cache server's `/snapshot` and `/history` (see `../server/README.md`) and never holds an API key.

Status: all five views are done: Transfers, Status, Production, System (frequency, inertia, mFRR regulation, emissions, consumption and wind with forecasts, boilers and batteries, temperatures) and Market (day-ahead prices once the server has an ENTSO-E key, FCR-N balancing energy prices, intraday border capacities). Charts show values under the pointer.

Control room view (`#/control`, "Valvomonäkymä" link in the header): the whole system on one screen with no scrolling, for a wall display or wide monitor. Laid out for 1920 × 1080 and scaled with the screen (4K shows the same page twice as big). Dark by default with a light option, a ticking clock, full screen button, and the screen kept awake where the browser allows it; the buttons and pointer fade out after a few seconds without mouse movement. Clicking the outage line or a reactor's outage note opens a window with every production and interconnector outage, in force and coming. A production type with an outage in force is marked with ›, which opens the same window filtered to that type; the thermal rows share one list, since messages name only the fuel. The consumption and wind charts show how far the latest measurement is from Fingrid's forecast. Clicking a production type's row opens its chart. Clicking a chart or its title opens it in a window that starts at the last 24 hours, with buttons for 6 hours, 24 hours and 7 days (every stored reading, not averages; frequency readings outside 49.9–50.1 Hz get a red dot); the charts are defined in `src/lib/wallCharts.ts`. The count of deviations in the frequency tile opens the log of frequency deviations with their likely causes (`/events`), which the System view also lists. Prices follow the unit chosen on the Market view. Below 1000 px wide the panels stack and scroll.

## Run locally

Node 22 or newer.

```sh
npm install
npm run dev:mock                                         # generated demo data, no server needed
VOIMAKIIKARI_API=http://localhost:8080 npm run dev       # against a local cache server (the default)
VOIMAKIIKARI_API=https://api.voimakiikari.net npm run dev
```

The dev server proxies `/api/*` to `VOIMAKIIKARI_API`, the same way Caddy does in production.

```sh
npm run check    # svelte-check and TypeScript
npm test         # Vitest unit tests (src/**/*.test.ts)
npm run build    # production files in dist/
```

## How it fits together

- **Same origin.** The page and the API are both served from voimakiikari.fi: Caddy serves the files and passes `/api/*` to the cache server with the prefix removed (`server/Caddyfile`). So the browser needs no CORS, and the Content-Security-Policy can allow `'self'` only.
- **Deploy.** `web/Dockerfile` builds the site and copies it into the Caddy image, so `server/deploy.sh` deploys both. DNS for voimakiikari.fi and www.voimakiikari.fi must point at the host before the first start; `WEB_DOMAIN` in `server/.env` changes the name.
- **Demo build.** `VITE_DATA=mock` builds a version with generated data that makes no requests. The Web workflow uploads one as the `voimakiikari-web-demo` artifact on every pull request.
- **Shared with the app.** The map outline is the Android app's `android/app/src/main/assets/map_base.txt`. Border names, colours and the stale and dead-band rules mirror `shared/registry` and the app's `domain/Transfers.kt`; keep them in step when those change.
- **Languages.** Finnish and English strings are in `src/lib/i18n.svelte.ts`. The first visit follows the browser language; the choice is kept in local storage. Times are shown in Finnish time (Europe/Helsinki).
- **Refresh.** One snapshot poll every 60 seconds shared by all views, and each view's history every 3 minutes, only while the tab is visible.
