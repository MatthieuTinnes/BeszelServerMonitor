<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="15%" alt="Beszel Monitor logo" />
</p>
<h1 align="center">Beszel Monitor</h1>
<p align="center">
<b>Android app for your <a href="https://beszel.dev">Beszel</a> hub</b>: every system, chart,
container, disk and alert of your homelab or servers, in your pocket.
<br />
Get it from <a href="https://github.com/MatthieuTinnes/BeszelServerMonitor/releases">Releases</a>.
</p>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/MatthieuTinnes/BeszelServerMonitor">
    <img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" height="90" alt="Get it on Obtainium" />
  </a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="30%" alt="Fleet screen: every system as a tile, the most urgent first" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="30%" alt="System screen with CPU, memory, disk, network and temperature charts" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="30%" alt="S.M.A.R.T. disk health and systemd services" />
</p>

## Features

- **Fleet**: every system of the hub, sorted by urgency (offline first, then the busiest), as
  tiles or as a table with chosen columns; search, filters and sort.
- **System details**: live charts for CPU, memory, swap, disks and disk I/O, extra file systems,
  network, load, temperatures, GPU and battery, from 1 hour to 30 days, with peak values.
- **Containers**: Docker and Podman containers across the fleet or per system, with health,
  usage, logs and details.
- **Disks and services**: S.M.A.R.T. health and attributes, systemd services and their logs,
  temperature sensors.
- **Alerts**: active alerts, history, and editing of the hub's alert rules (Beszel 0.18.7+).
- **Notifications**: optional background checks for systems going down and alerts firing or
  resolving.
- **Demo**: "Try the demo" on the login screen opens a made-up homelab, with no hub nor network.
- Light and dark themes, four accent colours, °C/°F and bytes/bits units, English and French.

The app talks to your hub and nothing else: no account of ours, no ads, no trackers. It signs in
with the hub's email and password, over HTTPS or plain HTTP on a LAN.

> Beszel Monitor is an independent client: it is not affiliated with the Beszel project and needs
> a running Beszel hub (0.21 tested), except for its demo.

## Tech stack

- **Kotlin** + **Jetpack Compose** (Material 3)
- **MVVM**: `BeszelRepository` (hub access) → `ViewModel` (screen state) → `Composable`
- **OkHttp** for a minimal PocketBase REST client and its realtime (SSE) stream,
  **kotlinx.serialization** for the hub's records
- **DataStore Preferences** for the session and settings, the auth token encrypted with an
  Android Keystore key
- **WorkManager** for the background checks behind notifications
- minSdk 26 · targetSdk 37 · compileSdk 37

## Requirements

- Recent Android Studio (AGP 9.5, Kotlin 2.4)
- JDK 17+ (the JBR bundled with Android Studio works)
- A Beszel hub to sign in to, or the built-in demo

## Build

```bash
./gradlew assembleDebug
```

On Windows (PowerShell), make sure `JAVA_HOME` points to the Android Studio JBR before calling
`gradlew`:

```powershell
$env:JAVA_HOME = "<path to Android Studio>\jbr"
.\gradlew.bat assembleDebug
```

## Tests

```bash
./gradlew test
```

## Project structure

```
app/src/main/java/app/matthieu/beszelservermonitor/
├── data/          BeszelRepository, hub records (model/), PocketBase client and realtime (remote/),
│                  session and settings store (local/), built-in demo hub (demo/)
├── notify/        Background checks (WorkManager) and notifications
└── ui/            Compose screens and ViewModels, by feature
    ├── screens/fleet/       Fleet (home)
    ├── screens/system/      System details and charts
    ├── screens/containers/
    ├── screens/disks/       Disks, services and sensors
    ├── screens/alerts/      Alerts, history and rule editor
    ├── screens/settings/
    ├── screens/login/
    ├── components/          Shared building blocks
    └── theme/               "Bento" colours and typography
```

Services are created once in `AppContainer` (`BeszelApp.kt`) and handed to the ViewModels.

## Releases

Releases are built by the **Release** workflow (Actions → Release → Run workflow): it bumps
`VERSION_NAME`/`VERSION_CODE` in `gradle.properties`, writes the release notes from the
conventional commits (`cliff.toml`), signs the APK and publishes it as a GitHub release. It then
sends the AAB to Google Play's closed testing track (see
[docs/store-screenshots.md](docs/store-screenshots.md#publishing)). A dry run builds everything
without pushing anything.

## License

Beszel Monitor is free software, licensed under the
[GNU General Public License v3.0](LICENSE).

## Credits

- **[Beszel](https://github.com/henrygd/beszel)** by henrygd : the monitoring hub this app is a
  client for.
- **[Manrope](https://github.com/google/fonts/tree/main/ofl/manrope)** : used only in the store screenshots,
  licensed under the [SIL Open Font License 1.1](https://openfontlicense.org/open-font-license-official-text/).
- **[Roborazzi](https://github.com/takahirom/roborazzi)** with Robolectric : generates the store
  screenshots in `fastlane/metadata/android/*/images/` from the app's real screens (see
  [docs/store-screenshots.md](docs/store-screenshots.md)).
