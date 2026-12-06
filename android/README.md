# android

The Android app: Kotlin, Jetpack Compose, Retrofit and Room, minimum API 26. UI strings in Finnish and English. The app talks only to the cache server (`/snapshot` and `/history`), never to Fingrid with a shared key.

## Status

Milestone 1: app skeleton and the Transfers screen.

- Bottom navigation with the five screens from the spec. Transfers is the default tab; Status, Production, System and Market are placeholders.
- Transfers: outline map of Finland and its neighbours with each link at its real location (arrow width follows MW, AC solid, DC dashed, a value chip per border), net position, a card per border with direction and a bar against the intraday capacity (SE1, SE3, EE), a "no flow in 24 h" row for quiet borders, and a 6 h / 24 h / 7 d history chart with a shared zero line where tapping a border shows it alone.
- The snapshot refreshes every 60 s while the screen is visible. Values older than three polling intervals of their series are greyed out.
- The last snapshot and history are kept in Room, so the screen works offline and says how old the data is.
- A slim note above every screen when the server reports a problem with the Fingrid or ENTSO-E feed (`serverStatus` in `/snapshot`).
- Touch or slide a finger sideways over any chart to see the time and the values under it.
- "Source: Fingrid (CC BY 4.0)" on every screen.

Not yet: WorkManager (arrives with the widget), the own-key fallback, and market prices (no ENTSO-E key yet).

## Build

```sh
cd android
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest
```

Needs JDK 21 (the shared registry module uses a Java 21 toolchain; Android Studio's bundled JDK works) and the Android SDK. CI builds the debug APK on every pull request that touches `android/` or `shared/registry/`; download it from the run's artifacts.

### Server address

The default is `https://api.voimakiikari.net/`. Override it at build time:

```sh
./gradlew :app:assembleDebug -Pvoimakiikari.baseUrl=http://10.0.2.2:8080/
# or
VOIMAKIIKARI_BASE_URL=http://10.0.2.2:8080/ ./gradlew :app:assembleDebug
```

Debug builds allow plain HTTP so they can talk to a local server; release builds are HTTPS only. The app holds no API keys.

## Layout

| Package | Contents |
| --- | --- |
| `data` | Retrofit API, server JSON models, Room cache, `PowerRepository` |
| `domain` | Pure Kotlin: staleness, flow direction, net position, quiet borders (unit tested) |
| `alerts` | Phone notifications: `GridAlerts` and the WorkManager `AlertWorker` |
| `ui` | Compose screens, navigation, theme |

The dataset registry is the same `shared/registry` module the server uses (`implementation(project(":registry"))`).

## Alerts

The app notifies when the power system state (dataset 209) leaves normal, changes, or returns to normal, and when frequency (dataset 177) goes outside 49.9–50.1 Hz. Both are on by default and switch off on the Options page (gear at the top of each screen), which also has the compact layout for Production, Consumption and System.

- No push service: a WorkManager job fetches `/snapshot` about every 15 minutes (the Android minimum) while any alert is on, so alerts also work when the app is closed. Android may defer it in Doze. While the app is open, every refreshed snapshot is checked too.
- The rules are pure functions in `domain/Alerts.kt`. Stale or missing values never alert, so a server outage does not look like a change.
- A frequency alert fires once per deviation. It re-arms only after a value inside 49.92–50.08 Hz, and at least 30 minutes pass between two alerts.
- Android 13+ asks for the notification permission at first launch.

## Map base

`app/src/main/assets/map_base.txt` holds simplified country and lake outlines from [Natural Earth](https://www.naturalearthdata.com/) 1:10m (public domain). Rebuild it with `tools/make_map.py` (needs `shapely`); the script's header has the details.
