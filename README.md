# Voimakiikari

Voimakiikari ("power binoculars") shows the live state of the Finnish power system, with cross-border transfers as the main screen. Data comes from [Fingrid open data](https://data.fingrid.fi/en/) (CC BY 4.0, "Source: Fingrid") and day-ahead prices from the ENTSO-E Transparency Platform.

## Repository layout

| Path | What goes there |
| --- | --- |
| `claude/voimakiikari-spec.md` | The product and technical spec, including the Fingrid dataset registry. Start here. |
| `server/` | The cache server under voimakiikari.net: polls Fingrid and ENTSO-E, serves `/snapshot` and `/history`, holds the API keys. |
| `shared/registry/` | The Fingrid dataset registry as a dependency-free Kotlin module, shared by the server and the Android app. |
| `android/` | The Android app (Kotlin, Jetpack Compose, minimum API 26). |
| `ios/` | The iOS app, after Android version 1. |

## API keys

Keys are never committed. Copy `.env.example` to `.env` (git-ignored) and fill in `FINGRID_API_KEY` and `ENTSOE_API_KEY`, or set them as environment variables. The app package never contains a key.
