# Voimakiikari – Specification

Snapshot of the living spec doc as of 13 November 2026 (doc revision 24), with the dataset registry verified against Fingrid on 5 December 2026 (see Registry verification). The editable original is at https://claude.ai/artifact/HfkWrQUiZfDfimotptb9Wa. When the spec changes, update both.

## Overview

Voimakiikari shows the live state of the Finnish power system on Android, with cross-border transfers as its main screen. It is a modern successor to the older TaSähkötilanne-style app.

- **Screens:** Status, Transfers, Production, System and Market. A home-screen widget follows after the beta.
- **Data:** Fingrid open data for the power system, and the ENTSO-E Transparency Platform for day-ahead prices.
- **Refresh:** every 3 minutes, matching Fingrid's real-time series.
- **Languages:** Finnish and English.
- **Not in version 1:** iOS, user accounts, and push notifications.

## Decisions

Seven decisions were settled on 11 November 2026.

| Question | Decision |
| --- | --- |
| App name | Voimakiikari ("power binoculars"); voimakiikari.fi and voimakiikari.net registered on 12 November 2026; trademark and store checks still to do |
| Architecture | Cache server between Fingrid and the app |
| Market data | Included in the beta |
| Distribution | Sideloaded APK for the beta, Play Store afterwards; open source |
| Android version | Minimum API 26 (Android 8.0), targeting the latest SDK |
| Widget | After the beta |
| Languages | Finnish and English from the start |

## Constraints

Fingrid's rate limits rule out calling the API from every phone with a shared key, so a small cache server sits in between.

| Constraint | Detail | Consequence |
| --- | --- | --- |
| API key | Every call needs a personal key in the `x-api-key` header, sent to `https://data.fingrid.fi/api` | The key stays on the server, never in the app package |
| Call rate | 1 call per 2 seconds per key by default | A poll round is sequential and takes most of a minute |
| Daily quota | 10,000 calls per day per key | Series are polled in tiers (see Polling and caching) |
| Prices | Fingrid does not publish day-ahead prices, because it does not own them | Prices come from ENTSO-E, fetched by the server |
| Licence | Creative Commons Attribution 4.0 | The app shows "Source: Fingrid" on every data screen and in About |
| Timestamps | All series are in UTC | The app converts to Europe/Helsinki for display only |

## Architecture

The server polls Fingrid and ENTSO-E and serves one compact snapshot; the app only ever talks to the server unless the user enters a personal key.

Diagram (in the original doc), described in text:

- Sources: Fingrid open data (about 30 series, 3 min to 1 h; API key, 10,000 calls a day) and ENTSO-E Transparency (day-ahead prices, XML). Both feed the cache server.
- Cache server: polls the sources in tiers, stores 7 days of samples, serves snapshot and history, holds both API keys. It feeds the Android app.
- Android app layers, top to bottom: Retrofit client, Room cache, Repository, ViewModels, Compose UI (widget later).
- Fallback path: with a personal API key, the app calls Fingrid directly, bypassing the server.

Details:

- **Cache server:** a single small service, hosted under voimakiikari.net, with a scheduler, a time-series store and read endpoints, mainly `/snapshot` and `/history`. Built in Kotlin with Ktor and SQLite; the endpoint formats are documented in `server/README.md`. The dataset registry is a shared Kotlin module in `shared/registry`, used by the server and later the app.
- **App:** Kotlin, Jetpack Compose, Retrofit, Room and WorkManager. Data flows one way, from the repository to ViewModels as `StateFlow`.
- **Own-key fallback:** a setting where the user pastes a Fingrid key. The app then polls a reduced set of series directly and hides the Market price chart.

## Dataset registry

The app and server share one static registry of about 35 Fingrid series. The IDs that came from a third-party list were checked against their pages on the [dataset list](https://data.fingrid.fi/en/datasets) on 5 December 2026; the rest come from Fingrid's own pages.

### Cross-border transfers

| Border | Link type | Real-time flow ID | Sign as published | Capacity IDs (export, import) |
| --- | --- | --- | --- | --- |
| Finland – Northern Sweden (SE1) | 400 kV AC lines | 87 | Positive = Finland exports | 44, 38 (intraday) |
| Finland – Central Sweden (SE3) | HVDC cables (Fenno-Skan 1 and 2) | 89 | Positive = Finland exports | 45, 39 (intraday) |
| Finland – Estonia | HVDC cables (EstLink 1 and 2) | 180 | Positive = Finland exports | 114, 111 (intraday, real time) |
| Finland – Norway | 220 kV AC line | 187 | Positive = Finland exports | None found |
| Åland – Sweden | Cable from Åland to SE3 | 90 | Positive = Åland to Sweden | None found |

All five flows update every 3 minutes. Fingrid publishes one summed series per border, so the two Fenno-Skan cables and the two EstLink cables each appear as a single value.

The registry stores a sign multiplier per border, so every flow reaches the app as positive = export from Finland. All five published series already use that convention, so every multiplier is currently +1 (for Åland, "export" means Åland to Sweden).

**Capacities:** Fingrid stopped publishing official day-ahead capacities when the Nordic flow-based market started on 29 October 2024 (Sweden), and for Estonia after 29 September 2026. The only active Fingrid capacity series are the intraday ones: 44 and 38 (SE1) and 45 and 39 (SE3) are published once a day as 15-minute values and give the capacity left after the day-ahead market; 114 and 111 (EE) are updated after each intraday trade. Decided 5 December 2026: the app uses these intraday capacities wherever it shows border capacity. The ended day-ahead series (26/24, 27/25, 115/112) are not polled.

### Production

| Type | ID | Note |
| --- | --- | --- |
| Nuclear | 188 | 3 min |
| Wind | 181 | 3 min; about 2% of capacity is estimated |
| Hydro | 191 | 3 min |
| District heating CHP | 201 | 3 min |
| Industrial CHP | 202 | 3 min |
| Reserve plants and small-scale | 205 | 3 min; small-scale part is estimated |
| Peak load power | 183 | 3 min |
| Solar | 248 | Forecast only, updated every 15 min; shown as an estimate |
| Total production | 192 | 3 min |

### System

| Series | ID | Interval |
| --- | --- | --- |
| Consumption | 193 | 3 min |
| Net import/export | 194 | 3 min |
| Surplus/deficit | 198 | 3 min |
| Power system state | 209 | 3 min |
| Frequency | 177 | 3 min |
| Emission factor, consumed electricity | 265 | 3 min |
| Emission factor, produced electricity | 266 | 3 min |
| Electric boiler consumption | 371 | 1 min |
| Battery storage charging power | 399 | 3 min |
| Battery storage discharging power | 398 | 3 min |
| Installed battery storage capacity | 424 | 1 h |
| Wind capacity used in Fingrid's wind forecast | 268 | 1 h |
| Nordic kinetic energy | 260 | 15 min |
| Activated mFRR balancing regulation, up (scheduled / direct) | 385 / 390 | 15 min, max power of the quarter hour |
| Activated mFRR balancing regulation, down (scheduled / direct) | 386 / 389 | 15 min, negative values |
| Temperature, Oulu | 196 | 3 min |
| Temperature, Rovaniemi | 185 | 3 min |

### Forecasts and market

| Series | Source and ID | Interval |
| --- | --- | --- |
| Wind forecast | Fingrid 245 | 15 min |
| Solar forecast | Fingrid 248 | 15 min, updated every 15 min (replaces 247, updated daily) |
| Consumption forecast | Fingrid 165 | 15 min, updated daily |
| Production prediction | Fingrid 241 | 15 min |
| Imbalance price | Fingrid 420 and 421 | 15 min, €/MWh |
| Day-ahead price, Finland | ENTSO-E Transparency Platform | Per market time unit |

## Data model

One time-series table holds every measured value; everything else is a registry or a view built from it.

| Entity | Fields | Purpose |
| --- | --- | --- |
| `Dataset` | `id`, `key`, `unit`, `periodMin`, `category`, `tier` | Static registry of Fingrid series |
| `Sample` | `datasetId`, `startUtc`, `value` | Measured values; primary key is the first two fields |
| `Forecast` | `datasetId`, `startUtc`, `value`, `fetchedAt` | Forecast values, kept apart from measurements |
| `Border` | `code`, `nameFi`, `nameEn`, `linkType`, `flowDatasetId`, `sign`, `exportCapId`, `importCapId`, `color` | One row per interconnector |
| `ProductionType` | `key`, `nameFi`, `nameEn`, `datasetId`, `color`, `isForecast`, `isFossilFree` | One row per generation type |
| `PricePoint` | `startUtc`, `eurMwh`, `type` | `type` is day-ahead or imbalance |
| `Snapshot` | `time`, `gridState`, `consumptionMw`, `productionMw`, `netImportMw`, `frequencyHz`, `production{}`, `borders{}`, `co2Consumed`, `co2Produced`, `boilersMw`, `batteryMw`, `surplusMw` | Latest value of everything, served as one JSON document |

Rules:

- **Derived values** (shares, 3-minute deltas, "other" production, fossil-free share) are computed in the app, never stored.
- **Staleness:** each snapshot field carries its own timestamp. The app greys out any value older than three polling intervals.
- **Retention:** the server keeps 7 days at full resolution and 30 days at 15-minute resolution. The app keeps 48 hours in Room.

Snapshot shape, with values from the reference screenshot:

```json
{
  "time": "2026-11-10T10:45:00Z",
  "gridState": "normal",
  "consumptionMw": 11084,
  "productionMw": 10311,
  "netImportMw": -768,
  "production": {
    "nuclear": {"mw": 2591, "t": "2026-11-10T10:45:00Z"},
    "wind": {"mw": 4233, "t": "2026-11-10T10:45:00Z"},
    "hydro": {"mw": 1912, "t": "2026-11-10T10:45:00Z"}
  },
  "borders": {
    "SE1": {"link": "AC", "mw": null, "t": null, "exportCapMw": null, "importCapMw": null},
    "SE3": {"link": "DC", "mw": null, "t": null, "exportCapMw": null, "importCapMw": null},
    "EE": {"link": "DC", "mw": null, "t": null, "exportCapMw": null, "importCapMw": null},
    "NO": {"link": "AC", "mw": null, "t": null},
    "AX_SE": {"link": "AC", "mw": null, "t": null}
  }
}
```

## Screens

Five screens sit behind a bottom navigation bar, and Transfers is the default tab.

### Transfers

- **Map:** a schematic of Finland and its neighbours, with one arrow per link: the AC lines to Northern Sweden, the Fenno-Skan DC cables to Central Sweden, the EstLink DC cables to Estonia, the AC line to Norway, and the Åland cable to Sweden. DC and AC links use different line styles. Arrow width follows MW and direction follows the sign.
- **Border cards:** current MW, direction in words ("import from SE1"), and a bar showing flow against intraday capacity where a capacity series exists (SE1, SE3 and EE).
- **History chart:** all borders on one chart with a shared zero line, as in the reference app. Ranges are 6 h, 24 h and 7 d; tapping a legend entry isolates a border.
- **Net position:** total import or export, and its share of consumption.
- **Quiet borders:** a border that has read zero for 24 hours collapses into a single "no flow" row.

### Status

- Grid state as a coloured banner, then consumption, production and net import with their 3-minute change.
- A compact per-type production list that links to the Production screen.
- A 6-hour chart of consumption against production.

### Production

- One row per type with MW, share of total, 3-minute change and a sparkline.
- A stacked area chart of all types for 6 h, 24 h or 7 d.
- Fossil-free share, wind as a share of installed capacity, and the daily minimum and maximum per type.
- Solar carries an "estimate" label because it comes from a forecast.

### System

- Frequency with a 49.9–50.1 Hz band and a short trace.
- Emission factors for consumed and produced electricity, in gCO₂/kWh.
- Electric boiler load and battery charging power.
- Wind and consumption forecasts drawn as dashed continuations of the measured lines.
- Nordic kinetic energy and the two temperature readings.

### Market

- Day-ahead price for today and tomorrow as a bar chart, with the current period highlighted and the daily low, high and average.
- A toggle between €/MWh and c/kWh, with or without VAT.
- The 15-minute imbalance price for the past 24 hours.
- Intraday capacity per border (SE1, SE3, EE) for the current and coming periods.

### Widget

- A small widget shows net import or export and the current price. A larger one adds the three biggest production types.

## Polling and caching

Polling every series every 3 minutes would need about 11,000 calls a day, so the server polls in tiers and stays near 8,600.

| Tier | Series | Interval | Calls per day |
| --- | --- | --- | --- |
| 1 | 5 border flows, total production, consumption, net import (8) | 3 min | 3,840 |
| 2 | Other real-time series: production types, state, frequency, emissions, boilers, batteries, surplus (14) | 6 min | 3,360 |
| 3 | 15-minute series: wind, solar and production forecasts, imbalance prices, kinetic energy, and the two temperatures (8) | 15 min | 768 |
| 4 | Hourly series: the six intraday capacities and the consumption forecast (7) | 60 min | 168 |

These figures assume one dataset per call. If the API's multi-dataset query returns the latest values for several series at once, every real-time series moves to 3 minutes and the daily total falls to about 2,000 calls.

- **Spacing:** the scheduler leaves 2 seconds between calls and backs off on a 429 response.
- **Backfill:** on start, the server requests the last 48 hours per series before it begins the cycle.
- **App refresh:** the app fetches the snapshot every 60 seconds while in the foreground, and history only when a chart opens or its range changes.
- **Widget refresh:** WorkManager updates the widget every 15 minutes, the shortest periodic interval Android allows.
- **Offline:** the app shows the last Room snapshot with its age, and charts keep their cached history.
- **Server updates:** while the cache server restarts or is in maintenance, Caddy answers the API with HTTP 503 `{"maintenance":true}`. The apps then show "the server is being updated" over their cached data instead of an error, and retry the snapshot every 15 seconds until it answers.

## Build phases and open questions

The transfer screen ships first, on top of the server and registry, and each later phase adds one screen. The widget and the Play Store release follow after the beta.

1. **Server and registry:** poller, store, `/snapshot` and `/history`, with every dataset ID confirmed.
2. **App skeleton and Transfers:** navigation, repository, Room cache, map, border cards and history chart.
3. **Status and Production:** the two screens that reuse the same snapshot.
4. **System:** frequency, emissions, flexibility and forecasts.
5. **Market:** the ENTSO-E price fetch on the server, then the price screen.
6. **Own-key fallback, Finnish and English strings, and the sideloaded beta APK.**

Open questions:

- [ ] Does the multi-dataset query return latest values for several series in one call, and with what page limit?
- [ ] Is there a measured real-time solar series, or only the forecast?
- [ ] Which of 420 and 421 is the purchase price and which the sales price, or are they up and down directions?
- [x] What are the capacity series for Estonia to Finland, Norway and Åland? Estonia to Finland day-ahead was 112, ended 29.9.2026 like 115; Norway and Åland have none on Fingrid.
- [x] With Fingrid's day-ahead capacities ended, what do the border bars show? The intraday capacities 44/38, 45/39 and 114/111 (decided 5 December 2026).
- [x] What sign convention does the Russia flow use? Positive = Finland to Russia (dataset 195).
- [ ] Is the Åland–Sweden cable AC or DC? Dataset 90 does not say.
- [x] Is the condensing power series (189) still published? No: Fingrid returns "Could not find dataset '189'" and the list has no condensing series, so it is removed from the registry.
- [ ] Do the ENTSO-E terms allow redistributing day-ahead prices through the cache server?

## Sources

- [Fingrid open data: dataset list](https://data.fingrid.fi/en/datasets) – dataset IDs, names and update intervals
- [Fingrid open data: FAQ](https://data.fingrid.fi/en/faq) – rate limit, daily quota and day-ahead price policy
- [Fingrid open data: instructions](https://data.fingrid.fi/en/instructions) – API address and key header
- [Fingrid open data: about](https://data.fingrid.fi/en/about) – licence
- [Transmission between Finland and Northern Sweden, dataset 87](https://data.fingrid.fi/en/datasets/87) – sign convention
- [Transmission between Sweden and Åland, dataset 90](https://data.fingrid.fi/en/datasets/90) – sign convention
- [Transmission between Finland and Central Sweden, dataset 89](https://data.fingrid.fi/en/datasets/89) – HVDC links and sign convention
- [Transmission between Finland and Estonia, dataset 180](https://data.fingrid.fi/en/datasets/180) – EstLink 1 and 2, sign convention
- [Transmission between Finland and Norway, dataset 187](https://data.fingrid.fi/en/datasets/187) – 220 kV AC line, sign convention
- [fingrid_open_data on GitHub](https://github.com/hoofir/fingrid_open_data) – third-party list the starred IDs originally came from

## Registry verification

Checked on 5 December 2026 against each dataset's page on data.fingrid.fi (public pages, no API key).

| ID | Fingrid name | Result |
| --- | --- | --- |
| 26 | Day-ahead transmission capacity FI-SE1 - official | Correct ID, ended 29.10.2024 |
| 24 | Day-ahead transmission capacity SE1-FI - official | Correct ID, ended 29.10.2024 |
| 27 | Day-ahead transmission capacity FI-SE3 - official | Correct ID, ended 29.10.2024 |
| 25 | Day-ahead transmission capacity SE3-FI - official | Correct ID, ended 29.10.2024 |
| 115 | Day-ahead transmission capacity FI-EE - official | Correct ID, ended 29.9.2026 |
| 112 | Day-ahead transmission capacity EE-FI - official | The missing import ID; ended 29.9.2026 |
| 202 | Industrial cogeneration - real-time data | Correct, active, 3 min |
| 189 | – | Not found; condensing row removed |
| 195 | Transmission of electricity between Finland and Russia - real-time data | Positive = Finland to Russia. Not polled since December 2026: no flow since 2022 |
| 44, 38, 45, 39 | Intraday transmission capacity FI-SE1, SE1-FI, FI-SE3, SE3-FI | Active, 15 min, published once a day |
| 114, 111 | Intraday transmission capacity FI-EE, EE-FI - real time data | Active, 15 min, updated after each intraday trade |

Also noticed: dataset 248 is a solar forecast updated every 15 minutes, a fresher alternative to 247, which is updated once a day.
