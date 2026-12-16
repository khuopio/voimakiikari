# Voimakiikari

Voimakiikari ("power binoculars") shows the live state of the Finnish power system, with cross-border transfers as the main screen. Data comes from [Fingrid open data](https://data.fingrid.fi/en/) (CC BY 4.0, "Source: Fingrid") and day-ahead prices from the ENTSO-E Transparency Platform.

## Download beta

Beta versions of the Android app are on the [Releases page](https://github.com/khuopio/voimakiikari/releases). They are test builds and may change or break.

1. On your Android phone (Android 8 or newer), open the newest release and download `voimakiikari-<version>.apk` under **Assets**.
2. Open the downloaded file. Android asks you to allow installing apps from your browser or file manager the first time; allow it for that app only.
3. Install. Later betas install over the earlier one and keep your settings.

Optional: check that the file is intact by comparing its SHA-256 with the `.sha256` file next to it, for example `sha256sum -c voimakiikari-<version>.apk.sha256` on a computer.

Debug builds from pull requests (artifact `voimakiikari-debug-apk`) use a separate app id (`fi.voimakiikari.debug`), so both can be installed side by side and show up as two Voimakiikari icons.

Maintainers: see [android/RELEASING.md](android/RELEASING.md) for tags, versions and the signing key.

## Repository layout

| Path | What goes there |
| --- | --- |
| `claude/voimakiikari-spec.md` | The product and technical spec, including the Fingrid dataset registry. Start here. |
| `server/` | The cache server under voimakiikari.net: polls Fingrid and ENTSO-E, serves `/snapshot` and `/history`, holds the API keys. |
| `shared/registry/` | The Fingrid dataset registry as a dependency-free Kotlin module, shared by the server and the Android app. |
| `android/` | The Android app (Kotlin, Jetpack Compose, minimum API 26). |
| `web/` | The web app for voimakiikari.fi (TypeScript, Svelte, Vite), served by the server's Caddy. |
| `ios/` | The iOS app, after Android version 1. |

## API keys

Keys are never committed. Copy `.env.example` to `.env` (git-ignored) and fill in `FINGRID_API_KEY` and `ENTSOE_API_KEY`, or set them as environment variables. The app package never contains a key.
