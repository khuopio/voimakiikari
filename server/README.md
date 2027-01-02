# server

Cache server hosted under voimakiikari.net. It polls Fingrid (and, once a key exists, ENTSO-E) in tiers, keeps 7 days of samples at full resolution and 30 days at 15 minutes, and serves `/snapshot` and `/history` to the app. It is the only component that holds the API keys.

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
| `BACKUP_DIR` | `backup/` next to the database | Daily database snapshots; `off` turns them off |
| `BACKUP_KEEP` | `2` | Snapshots to keep |
| `HISTORY_PER_MINUTE` | `120` | `/history` requests allowed per client IP per minute (then 429) |
| `FINGRID_BASE_URL`, `ENTSOE_BASE_URL` | the public APIs | For tests against a fake |
| `TVO_ENABLED` | `true` | Poll Olkiluoto unit output from tvo.fi (see below); `false` turns it off |
| `TVO_POLL_MINUTES` | `5` | Minutes between tvo.fi requests, at least 2 |
| `USAGE_STATS` | `true` | Count API use for the usage page (see below); `false` turns it off |
| `STATS_PATH` | – | Where the usage page is, on the web domain, for example `/my-secret-path`. Unset: no page (counting still runs) |
| `STATS_PASSWORD` | – | If set, the usage page asks for it (any user name) |
| `GITHUB_REPO` | `khuopio/voimakiikari` | Release APK downloads shown on the usage page; empty turns it off |

## Usage statistics

No cookies, no third parties. The server counts `/snapshot` and `/history` requests per day
(Helsinki time) and per client: the Android app sends `Voimakiikari/<version> (Android <n>)` as its
User-Agent, the web app sends `X-Voimakiikari-Client: web` (counted as web mobile or desktop) and
names its tab in `X-Voimakiikari-View` on chart loads. Daily visitors are estimated from a hash of
a random daily salt, the IP address and the User-Agent; only the hash is stored, and when the day
ends the hashes and the salt are deleted and only the count stays. The page is
`https://voimakiikari.fi<STATS_PATH>` when `STATS_PATH` is set in `.env` (noindex, never cached); the API domain answers 404 for it.
Code: `Usage.kt`, `StatsPage.kt`, `GitHubReleases.kt`.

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
  "nuclearUnits": {"OL1": {"mw": 893.8, "t": "..."}, "OL2": {...}, "OL3": {...}, "LO1": {"mw": 507.0, "t": "..."}, "LO2": {...}},
  "borders": {
    "SE1": {"link": "AC", "mw": -812.0, "t": "...", "exportCapMw": 1500.0, "importCapMw": 1200.0, "capT": "..."},
    "NO": {"link": "AC", "mw": 12.0, "t": "..."}
  },
  "prices": {"dayAheadEurMwh": 48.2, "dayAheadT": "...", "imbalance420": {"eurMwh": ..., "t": "..."}, "imbalance421": {...}},
  "source": "Fingrid (CC BY 4.0), ENTSO-E",
  "serverStatus": {"status": "ok", "fingrid": {"state": "ok", "staleDatasets": 0, "pausedUntil": null}, "entsoe": {"state": "not_configured", "lastSuccess": null}}
}
```

`serverStatus` is the short public view of the data feeds that the app shows as a note: `fingrid.state` is `ok`, `degraded` (some series have not updated for three of their intervals), `paused` (after a 429 or 403, until `pausedUntil`) or `off` (polling disabled); `entsoe.state` is `ok`, `failing` (no successful fetch for 90 minutes) or `not_configured`. `/health` has the details.

Border flows are positive = export from Finland (the registry's sign is applied). Capacities are the intraday series for the 15-minute period containing now. `gridState` is `normal`, `endangered`, `disturbance`, `blackout` or `restoring` (dataset 209 codes 1–5). Cached for 10 s and sent with `Cache-Control: max-age=15`.

### Olkiluoto units (tvo.fi)

Besides Fingrid, the server reads the output of Olkiluoto units 1–3 from the endpoint behind the production figures on tvo.fi (`POST https://www.tvo.fi/api/jaettu/blocks/haesahkontuotanto.srv`). It is undocumented and not an open-data service, so it is polled once every 5 minutes (288 requests a day), with a `Voimakiikari cache server` User-Agent, and can be turned off with `TVO_ENABLED=false`. The answer's `ol1`, `ol2` and `ol3` values (MW) are stored at the fetch minute as `nuclear.OL1`, `nuclear.OL2` and `nuclear.OL3` (internal ids 900001–900003, which Fingrid does not use), with the same retention as Fingrid samples. They are served by `/history`, and their latest values by `/snapshot` under `nuclearUnits`. `/health` shows `tvo.lastSuccess`, `tvo.lastError` and the last values; a TVO failure never makes the server `degraded`.

### Loviisa units (ENTSO-E)

Fortum publishes no machine-readable live output for Loviisa, so the units come from the ENTSO-E Transparency Platform's "Actual generation per generation unit" (16.1.A: `documentType=A73`, `processType=A16`, `psrType=B14` nuclear, Finland). When `ENTSOE_API_KEY` is set, the server asks once an hour for yesterday and today (two requests, one UTC day each, as ENTSO-E allows) and stores the units whose name matches Loviisa 1 or 2 as `nuclear.LO1` and `nuclear.LO2` (ids 900011–900012) at each period start. ENTSO-E publishes these up to about an hour after the period, so they lag the tvo.fi values. `/health` shows `entsoeUnits.lastSuccess`, `lastError` and `unitsSeen` (the unit names in the last answer, to spot a rename); a failure never makes the server `degraded`.

### Production outages (ENTSO-E)

With `ENTSOE_API_KEY` set, the server fetches every 15 minutes the REMIT unavailability messages of Finnish production units (ENTSO-E document type A77) and generation units (A80), from a day ago to 30 days ahead. ENTSO-E answers with a ZIP of XML documents, at most 200 a call, so it pages with `offset`. Only the newest revision of each message is kept, and cancelled or withdrawn ones are dropped. They are held in memory only and fetched again right after a restart. Nord Pool's own UMM service is not used: its terms allow no republishing without written consent, while ENTSO-E publishes these messages as open data.

Transmission outages on Finland's borders come from the same source (document type A78, asked for SE1, SE3, EE and NO4 in both directions, eight calls). Each direction is its own item. Its quantity is the capacity still available in that direction while the outage lasts, not the MW lost.

`/snapshot` gets an `outages` block: `unavailableMw` and `unplannedMw` out of service now, `count`, `updated`, the `active` outages and `transmission`, the border outages in force now. `/health` shows `outages.lastSuccess`, `lastError`, `note` (what ENTSO-E answered) and counts; a failure never makes the server `degraded`.

### `GET /outages?days=7`

Outages in force now and those starting within `days` days (1–30, default 7), active ones first by MW out, then by start time. Each has `id`, `unit`, `plant`, `fuel` (nuclear, hydro, wind, solar, biomass, coal, gas, oil, peat, storage or other), `installedMw`, `unavailableMw` (now; null before the start), `maxUnavailableMw`, `planned` (false for an unplanned outage), `active`, `start`, `end`, `reason` and `revision`. `transmission` lists the border outages in the same window. Each has `id`, `border` (SE1, SE3, EE or NO), `direction` (export = from Finland, import = into Finland), `assets` (line, cable or substation names), `assetType` (ac, dc, substation or transformer), `availableMw` (now), `minAvailableMw`, `planned`, `active`, `start`, `end`, `reason` and `revision`. `alertMw` (300) is the size of an unplanned outage that the apps raise an alert for (yellow for wind or solar, whose output depends on the weather anyway, red for the rest).

### `GET /events?days=7`

The log of frequency deviations, newest first, for the last `days` days (1–400, default 7). An event is a run of one-minute readings outside 49.9–50.1 Hz (gaps of up to 10 minutes joined), or a change of 0.08 Hz or more between two readings. Events are saved in the database with the changes around them, so they stay for 400 days although the readings themselves are kept for 7. The first start goes through every stored reading.

Each event has `start`, `end`, `settled` (false until the data after it is in), `readingsOutside`, `direction` (`over` or `under`), `extremeHz`, `extremeAt`, `sudden`, `change` (the two readings the figures explain: the biggest one-minute step, or for a slow drift the last near-normal reading and the extreme), `marketBoundary` (`day`, `hour`, `quarter` or null: a sudden change within 90 s of a market period change, `day` being midnight Central European time), `kineticEnergyGws`, `changes` (`key`, `beforeMw`, `afterMw`: the average of the two values before and after), and:

- `finlandMw`: the change in production − consumption − export to Estonia, which is how much more Finland fed the Nordic synchronous area, positive when it pushed frequency the way it went.
- `neededMw`: the imbalance it takes to move the frequency that much, from the 6,000 MW/Hz that FCR-N gives. The real figure is higher, since loads and FCR-D also react.
- `cause`: `finland` when the first is at least half of the second, `partly` from a fifth, `elsewhere` below that, `unknown` without data. It is an estimate: Fingrid's series come every 3 minutes, and schedules and reserves move at the same time.
- `nordic`: null until ENTSO-E has been asked (needs `ENTSOE_API_KEY`), then the unplanned outages that began within 10 minutes of the change: production units of 100 MW or more in the zones of the Nordic synchronous area (A77, A80; only for low frequency) and the DC links out of it plus Fenno-Skan (A78). Asked 30 minutes, 6 hours and 24 hours after the event, since messages come late; up to 35 calls each time, and a failed one is made once more. `failed` of `queries` tells how many calls failed both times.
- `schedule`: null until asked, and for an event away from a market period change. Otherwise how the total commercial schedules (12.1.F: A09, contract type A05) of the links out of the Nordic synchronous area changed at that moment: `netChangeMw` (net export, positive = more out of the Nordics), `links` (`name`, `beforeMw`, `afterMw`, biggest change first), `missing` (links without a schedule in both directions' answers, left out of the sum), and `rank` of `of`: the place of this change by size among the quarter-hour changes of the 24 hours around it. Asked 30 minutes and 24 hours after the event, 22 calls each time. A schedule change is matched by a planned change in production or consumption; frequency moves when the two don't happen in step, so a big change is a likely cause, not proof.

`/health` shows `events.lastRun`, `lastError`, `nordicLastSuccess`, `nordicNote`, `schedulesLastSuccess` and `schedulesNote`; a failure never makes the server `degraded`.

### `GET /history`

| Parameter | Example | Meaning |
| --- | --- | --- |
| `series` | `flow.SE1,flow.SE3` or `87,89` | Registry keys or Fingrid IDs, at most 40. `price.dayAhead` is the ENTSO-E price; `nuclear.OL1`…`nuclear.OL3` are the Olkiluoto units (tvo.fi), `nuclear.LO1`, `nuclear.LO2` the Loviisa units (ENTSO-E). |
| `range` | `6h`, `24h` (default), `48h`, `7d`, `30d` | Back from now; forecasts also include the next 48 h |
| `from`, `to` | ISO-8601 instants | Instead of `range`, at most 32 days |
| `resolution` | `auto` (default), `full`, `15m` | `auto` is full within 48 h and 15-minute averages beyond. `full` gives every stored reading for the last 7 days and 15-minute averages before that; beyond 48 h it takes at most 10 series |

```json
{"from": "...", "to": "...", "resolution": "full",
 "series": {"flow.SE1": {"id": 87, "key": "flow.SE1", "unit": "MW", "kind": "measured", "t": [1796467500, ...], "v": [-812.0, ...]}}}
```

`t` holds epoch seconds of period starts, `v` the values.

### `GET /health`

Always HTTP 200 while the server runs. `status` is `ok`, or `degraded` when Fingrid polling is paused (429, 403 or own budget), a dataset has had no successful fetch for three of its intervals (`fingrid.staleDatasets`), a dataset's newest data is too old even though fetches work (`fingrid.staleData`), or the ENTSO-E day-ahead prices do not reach far enough (`entsoe.pricesStale`); an outside monitor should alert on `degraded`. `staleDataCount` counts the last two kinds.

Data age: a measured series is stale when its newest period ended more than two polling intervals plus one period plus 30 min ago (39 min for 3-minute series, 75 min for 15-minute ones, longer for the exceptions in `DataFreshness.kt`). A forecast is stale when its newest period no longer reaches ahead of now (36 h ahead for the wind, solar and production forecasts). Day-ahead prices must cover the current hour, and from 16:00 Finnish time the whole of tomorrow. Russia flow (195) is not checked. The public `serverStatus` in `/snapshot` does not use data age.

Also: `startedAt`, `uptimeSeconds`, `dbSizeBytes`, under `entsoe` the last success, last error and `pricesThrough`, and under `fingrid` the calls in the last 24 h, success and failure counts since start (429s and 403s separately), the last 429 and 403, `pausedUntil`. Per dataset: last success, next poll, last error, `newestData`, `dataAgeMinutes` and `maxAgeMinutes` (forecasts: `dataAheadMinutes` and `minAheadMinutes`) and `dataStale`. Never contains keys.

## Logging

Logs go to stdout; Docker keeps them with the `local` driver, rotated at 5 × 10 MB per container. The server logs failures as they happen, a dataset's recovery once, and one summary line an hour (`Fingrid last hour: … ok, … failed, … x 429, … x 403 …; stale datasets: …; old data: …`), at WARN when anything went wrong. A Fingrid 403 means the daily quota is spent or the key was refused: it is logged at ERROR and all Fingrid polling pauses for 30 minutes instead of retrying every dataset. Caddy writes one JSON line per request.

```sh
docker compose logs --since 2h server | grep -E "WARN|ERROR"
docker compose logs server | grep "last hour"
```

## Deploy (Hetzner)

```sh
~/voimakiikari/server/deploy.sh
```

`deploy.sh` pulls the code, builds the new images while the old containers keep serving, and then restarts only what changed (Caddy only when the web app or the Caddyfile changed). The API is away for the few seconds the server takes to restart, and Caddy holds requests for up to 10 s meanwhile, so most users see nothing. `docker compose up -d --build` still works, but it does not notice a change to the Caddyfile alone.

### Updating the server: what users see

If the server is down for longer than Caddy waits (10 s), or crashed, Caddy answers API requests with HTTP 503 and `{"maintenance":true,"retryAfterSeconds":30}` instead of an error page. The web app keeps the last data on screen with a "the server is being updated" banner and tries again every 15 seconds; the Android app does the same over its cached data. Both go back to normal on the first good answer.

For a longer planned break (a database repair, moving hosts, anything where the server is stopped on purpose), turn the notice on yourself first. It takes effect at once, without restarting anything:

```sh
touch ~/voimakiikari/server/maintenance/on     # on: API answers "being updated"
rm ~/voimakiikari/server/maintenance/on        # off
```

The website itself stays up in both cases, because Caddy keeps running. Only a restart of the whole host (or of Caddy) takes the site away, for as long as the restart lasts.

`docker-compose.yml` runs two services: the app, reachable only inside the compose network, and Caddy (`Caddyfile`), which is the only public entry point on ports 80 and 443. The Caddy image is built by `web/Dockerfile` and also serves the web app on `voimakiikari.fi` (set `WEB_DOMAIN` in `.env` to change it), with the same API under `voimakiikari.fi/api/`; `www.` redirects there. Point DNS for both names at the host before deploying; until then Caddy keeps retrying their certificates and the API carries on as before. Caddy gets and renews a Let's Encrypt certificate for `api.voimakiikari.net` by itself (set `DOMAIN` in `.env` to use another name), redirects HTTP to HTTPS, adds security headers, compresses JSON with gzip or zstd and answers 405 to anything but GET and HEAD. Certificates live in the `caddy-data` volume. DNS for the domain must point at the host and ports 80 and 443 must be open before the first start.

Check it with `curl -sS https://api.voimakiikari.net/health`. Logs: `docker compose logs -f caddy` or `docker compose logs -f server`. Keep the `.env` file on the host only.

### Behind Cloudflare Tunnel

Caddy can sit behind a Cloudflare Tunnel, so the host needs no open web ports. Two lines in `.env` switch it, and `deploy.sh` picks them up:

```sh
SITE_SCHEME=http://
TRUSTED_PROXIES=private_ranges
```

With `SITE_SCHEME=http://` Caddy serves the same sites as plain HTTP on port 80 to the tunnel. Cloudflare holds the certificates, and Caddy stops requesting them from Let's Encrypt. `TRUSTED_PROXIES` lets Caddy take the visitor's address from Cloudflare's `CF-Connecting-IP`, so the `/history` rate limit and the usage counts see real visitors and not the tunnel. Caddy always passes the server exactly one address in `X-Forwarded-For`, so a made-up header can't get around the rate limit. Leave both lines out for direct HTTPS, which is the default.

### Container hardening (in `docker-compose.yml`)

Both containers run with a read-only root filesystem (writable: the volumes and a small `/tmp`), all Linux capabilities dropped (Caddy keeps only `NET_BIND_SERVICE`), `no-new-privileges`, and memory, CPU and process limits (server 768 MB, Caddy 256 MB). The server runs as a non-root user and its JVM heap is 70 % of the memory limit; an out-of-memory error exits and Docker restarts it. Caddy limits request headers and bodies and times out slow clients. `/history` is rate limited per client IP inside the server, because stock Caddy has no rate-limit module. `deploy.sh` builds with `--pull`, so every deploy also picks up the newest Caddy and Java base images and their security fixes.

The server writes a `VACUUM INTO` snapshot of the database to `/data/backup` once a day and keeps two. They protect against a corrupted file, not against losing the disk. To copy one off the host: `docker compose cp server:/data/backup ./db-backup`.

After a deploy, check memory with `docker stats --no-stream`. Base images are refreshed on every deploy; if there has been no deploy for a month, run `server/deploy.sh` anyway to pick up their fixes.

### Host hardening (run once on the server)

1. SSH keys only, no root login. First check that you can log in as `kauto` with your key in a second terminal, and keep it open until the reload works.

   ```sh
   sudo tee /etc/ssh/sshd_config.d/10-hardening.conf >/dev/null <<'EOF'
   PermitRootLogin no
   PasswordAuthentication no
   KbdInteractiveAuthentication no
   EOF
   sudo sshd -t && sudo systemctl reload ssh
   ```

2. Firewall. Use a Hetzner Cloud Firewall (Cloud Console, Firewalls) attached to the server with inbound TCP 22, 80, 443 and UDP 443. It sits outside the host, so Docker cannot bypass it the way it bypasses ufw for published ports. ufw on the host is optional on top:

   ```sh
   sudo ufw allow OpenSSH && sudo ufw allow 80,443/tcp && sudo ufw allow 443/udp && sudo ufw enable
   ```

3. Automatic security updates, with a reboot at 04:30 when one is needed (the containers come back by themselves):

   ```sh
   sudo apt install -y unattended-upgrades
   sudo dpkg-reconfigure -plow unattended-upgrades
   printf 'Unattended-Upgrade::Automatic-Reboot "true";\nUnattended-Upgrade::Automatic-Reboot-Time "04:30";\n' | sudo tee /etc/apt/apt.conf.d/52voimakiikari
   ```

4. Keys readable only by you: `chmod 600 ~/voimakiikari/server/.env`.

5. Backups of the whole disk: enable Backups for the server in the Hetzner Cloud Console.

6. Optional: `sudo apt install -y fail2ban` (its `sshd` jail is on by default; check with `sudo fail2ban-client status sshd`). With key-only SSH it mostly cuts log noise.

7. Optional: an outside uptime monitor that fetches `/health` and alerts when the body does not contain `"status":"ok"`.
