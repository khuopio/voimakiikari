# server

Cache server hosted under voimakiikari.net. It polls Fingrid (and, once a key exists, ENTSO-E) in tiers, keeps 48 h of samples at full resolution and 30 days at 15 minutes, and serves `/snapshot` and `/history` to the app. It is the only component that holds the API keys.

Kotlin 2.5, Ktor 3, SQLite. The dataset registry is in `../shared/registry` so the Android app can use the same module.

## Run locally

```sh
export FINGRID_API_KEY=...        # required unless POLLING_ENABLED=false
export ENTSOE_API_KEY=...         # optional; without it prices stay null
./gradlew run                     # or: ./gradlew installDist && build/install/voimakiikari-server/bin/voimakiikari-server
curl localhost:8080/snapshot
```

Tests use hand-written responses in the real formats (`src/test/resources`) and a fake Fingrid; they never call the live APIs: `./gradlew test`.

## Settings (environment variables only)

| Variable | Default | Meaning |
| --- | --- | --- |
| `FINGRID_API_KEY` | – | Fingrid key, sent in the `x-api-key` header |
| `ENTSOE_API_KEY` | – | ENTSO-E security token for day-ahead prices |
| `PRICE_SOURCE` | `auto` | `auto` (ENTSO-E when its key is set), `entsoe` or `none` |
| `PORT` | `8080` | HTTP port |
| `DB_PATH` | `data/voimakiikari.db` | SQLite file (`/data/voimakiikari.db` in Docker) |
| `FINGRID_SPACING_MS` | `2100` | Minimum gap between Fingrid calls (Fingrid allows one per 2 s) |
| `FINGRID_DAILY_BUDGET` | `9500` | Fingrid calls allowed in any rolling 24 h (Fingrid allows 10,000) |
| `POLLING_ENABLED` | `true` | `false` serves stored data without polling |
| `FINGRID_BASE_URL`, `ENTSOE_BASE_URL` | the public APIs | For tests against a fake |

## Polling

| Tier | Interval | Datasets | Calls a day |
| --- | --- | --- | --- |
| 1 | 3 min | 6 border flows, total production, consumption, net import (9) | 4,320 |
| 2 | 6 min | 7 production types, grid state, frequency, 2 emission factors, boilers, battery charging (399) and discharging (398), surplus (15) | 3,600 |
| 3 | 15 min | wind, solar (248) and production forecasts, imbalance prices 420/421, kinetic energy, 2 temperatures (8) | 768 |
| 4 | 60 min | intraday capacities 44/38, 45/39, 114/111, consumption forecast, installed battery (424) and wind (268) capacity (9) | 216 |

About 8,900 calls a day. Calls are strictly sequential, and each starts at least 2.1 s after the previous response arrived, so a slow request cannot land closer than that to the next one on Fingrid's side; every page of a paginated answer counts. A 429 pauses polling (Retry-After, else 30 s doubling to 10 min), and the rolling-24 h budget stops polling before Fingrid's quota. On start every dataset is due at once: measured series ask from their newest stored sample (or 48 h back on an empty database), so a restart fills its own gap; forecasts and capacities ask 48 h ahead.

## API

### `GET /snapshot`

The spec's snapshot, plus the fields the screens need. Missing values are `null`; every value has its own timestamp so the app can grey out stale ones.

```json
{
  "time": "2026-12-05T10:45:00Z",
  "generatedAt": "2026-12-05T10:46:10Z",
  "gridState": "normal",
  "consumptionMw": 11084.0, "productionMw": 10311.0, "netImportMw": -768.0,
  "frequencyHz": 50.01, "surplusMw": ..., "co2Consumed": ..., "co2Produced": ...,
  "boilersMw": ..., "batteryMw": ..., "batteryDischargeMw": ..., "batteryCapacityMw": ..., "windCapacityMw": ..., "kineticEnergyGws": ..., "temperatureOulu": ..., "temperatureRovaniemi": ...,
  "timestamps": {"gridState": "...", "consumptionMw": "...", ...},
  "production": {"nuclear": {"mw": 2591.0, "t": "..."}, ..., "solar": {"mw": 35.0, "t": "...", "estimate": true}},
  "borders": {
    "SE1": {"link": "AC", "mw": -812.0, "t": "...", "exportCapMw": 1500.0, "importCapMw": 1200.0, "capT": "..."},
    "NO": {"link": "AC", "mw": 12.0, "t": "..."}
  },
  "prices": {"dayAheadEurMwh": 48.2, "dayAheadT": "...", "imbalance420": {"eurMwh": ..., "t": "..."}, "imbalance421": {...}},
  "source": "Fingrid (CC BY 4.0), ENTSO-E"
}
```

Border flows are positive = export from Finland (the registry's sign is applied). Capacities are the intraday series for the 15-minute period containing now. `gridState` is `normal`, `endangered`, `disturbance`, `blackout` or `restoring` (dataset 209 codes 1–5). Cached for 10 s and sent with `Cache-Control: max-age=15`.

### `GET /history`

| Parameter | Example | Meaning |
| --- | --- | --- |
| `series` | `flow.SE1,flow.SE3` or `87,89` | Registry keys or Fingrid IDs, at most 40. `price.dayAhead` is the ENTSO-E price. |
| `range` | `6h`, `24h` (default), `48h`, `7d`, `30d` | Back from now; forecasts also include the next 48 h |
| `from`, `to` | ISO-8601 instants | Instead of `range`, at most 32 days |
| `resolution` | `auto` (default), `full`, `15m` | `auto` is full within 48 h and 15-minute averages beyond |

```json
{"from": "...", "to": "...", "resolution": "full",
 "series": {"flow.SE1": {"id": 87, "key": "flow.SE1", "unit": "MW", "kind": "measured", "t": [1796467500, ...], "v": [-812.0, ...]}}}
```

`t` holds epoch seconds of period starts, `v` the values.

### `GET /health`

Fingrid calls in the last 24 h, and per dataset the last success, next poll and last error. Never contains keys.

## Deploy (Hetzner)

```sh
cd ~/voimakiikari/server
docker compose up -d --build
```

`docker-compose.yml` runs two services: the app, reachable only inside the compose network, and Caddy (`Caddyfile`), which is the only public entry point on ports 80 and 443. Caddy gets and renews a Let's Encrypt certificate for `api.voimakiikari.net` by itself (set `DOMAIN` in `.env` to use another name), redirects HTTP to HTTPS, adds security headers, compresses JSON with gzip or zstd and answers 405 to anything but GET and HEAD. Certificates live in the `caddy-data` volume. DNS for the domain must point at the host and ports 80 and 443 must be open before the first start.

Check it with `curl -sS https://api.voimakiikari.net/health`. Logs: `docker compose logs -f caddy` or `docker compose logs -f server`. Keep the `.env` file on the host only.
