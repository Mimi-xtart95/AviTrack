# AviTrack - Offline-First Digital Logbook & Early Warning System for Laying Hen Farms

AviTrack replaces paper barn logbooks with a daily report that operators can complete even when connectivity is unreliable. It tracks flock size, feed, water, temperature, humidity, and mortality. Age-adjusted intake targets and early warnings help operators check conditions before leaving the barn and give veterinary and office staff a history to review.

[Project Essay](./ESSAY.md) · [Apache License 2.0](./LICENSE)

## Demo screencast and sign-in

**Demo screencast:** [Watch on YouTube (with English subtitles)](https://www.youtube.com/watch?v=-EyqoPnjtTE&cc_load_policy=1&cc_lang_pref=en)

**Ready to run.** Android, Desktop, and Web WasmJs include the public credentials for the shared Supabase demo. With the target's build tools installed, clone the repository and use the commands below. The demo needs no Supabase account, `.env` file, `local.properties` credentials, or environment variables.

| Profile | Name | Demo PIN |
| --- | --- | --- |
| Farm Operator (Barn Operator) | Carlos | `1234` |
| Vet & Office (Office Veterinarian) | Dr. Elena | `0000` |

## Kotlin Multiplatform architecture

AviTrack uses Kotlin Multiplatform and Compose Multiplatform (Material 3) to share the UI, state, and farm logic across Android, Desktop (JVM), and Web (WasmJs). The three application modules launch the shared UI and provide the platform entry points.

| Module | Responsibility |
| --- | --- |
| [`:shared`](./AviTrack/shared/) | Common domain models, pure zootechnical engine, local repository, Supabase REST client, CSV exporter, and the complete Compose Multiplatform UI and state. |
| [`:desktopApp`](./AviTrack/desktopApp/) | JVM desktop entry point. |
| [`:androidApp`](./AviTrack/androidApp/) | Android application and activity entry point. |
| [`:webApp`](./AviTrack/webApp/) | Browser entry point for WasmJs and the optional Kotlin/JS build. |

**94.30% of production Kotlin is in `commonMain`** (3,591 of 3,808 nonblank lines). The count includes all production source sets, including the optional JS and iOS code. Tests, Gradle scripts, and generated sources are excluded.

| Production source set or module | Kotlin files | Nonblank lines |
| --- | ---: | ---: |
| `shared/src/commonMain` | 20 | 3,591 |
| `shared/src/jvmMain` | 1 | 47 |
| `shared/src/androidMain` | 1 | 58 |
| `shared/src/wasmJsMain` | 1 | 29 |
| `shared/src/jsMain` | 1 | 29 |
| `shared/src/iosMain` | 2 | 13 |
| `desktopApp` | 1 | 11 |
| `androidApp` | 1 | 21 |
| `webApp` | 1 | 9 |
| **Total** | **29** | **3,808** |

The hand-written `expect`/`actual` boundary is `CsvFileSaver`. Desktop writes to `Downloads` or `Descargas` under the home directory and falls back to the home directory. Android opens the system document picker. Web requests a browser download. The optional JS build has its own browser adapter. The iOS project retains a Swift entry point and a CSV stub.

## Daily reporting and early warnings

- **99-week intake curve.** For weeks 18–99, the curve provides a technical reference calibrated with commercial laying-hen standards and input from poultry professionals. The report date and the barn's placement settings (`placementEpochDay` and `placementAgeWeeks`) determine flock age in whole weeks. The engine uses that age to calculate daily feed targets, including **75.0 g/bird at week 18** and **113.0 g/bird at week 28**. Feed warning limits are 90-110% of the target. Water limits scale with the feed target at 1.80-2.20 times its numeric value, in cm³/bird/day.
- **Cumulative water meter.** `waterM3` is the meter reading in m³. A report cannot contain a reading below the previous one for the same barn. The engine divides the difference by the number of elapsed days, so a Saturday-to-Monday gap is averaged over two days. The first reading establishes a baseline.
- **Environmental and mortality alerts.** Office staff can set the comfort range and analog/digital sensor deviation limit per barn. Defaults are 18.0-28.0 °C and 2.0 °C of sensor deviation. Daily mortality reduces the live-bird count. The fixed sustained-mortality warning threshold is more than 0.02% of live birds on at least three consecutive days. Any nonblank note in a daily report interrupts the consecutive-day mortality alert streak to avoid repeating warnings once an incident has been documented. Humidity and manure removal are recorded for context.
- **EN/ES and Day/Night.** Switch language or theme from the UI. Decimal displays use `.` in English and `,` in Spanish. The Office Dashboard adapts to narrow and wide layouts and exports a CSV report for the selected barn.

### Offline behavior

AviTrack keeps the current farm snapshot and the `PENDING` sync queue in memory using `StateFlow`. You can save locally while **Offline**. Switching back to **Online** automatically attempts to upload pending changes through Ktor and kotlinx.serialization to the Supabase REST API. If the upload fails, records remain pending during that session. Closing the app or reloading the browser discards unsynced changes. There is no on-disk queue.

## Build and run

### Prerequisites

- **JDK 21.** The Gradle 9.5.1 wrapper selects an Azul Zulu JDK 21 for the Gradle daemon and can provision it on supported hosts during the first build.
- **Android Studio and Android SDK Platform 37** for Android. Install Android SDK Platform-Tools for `adb`, and use an emulator or device running **Android 7.0 / API 24 or newer**.
- **A modern browser with WasmGC** for Web, such as a current Chrome, Edge, or Firefox release.
- An internet connection on the first build so Gradle can download dependencies. The judge walkthrough works with the demo backend configured in the project.

Clone the repository and run the commands below from the nested **`AviTrack/`** directory containing `settings.gradle.kts` and `gradlew.bat`. On macOS or Linux, run `chmod +x gradlew` once if the wrapper lacks execute permission. In Android Studio, open this same nested directory as the project. For a command-line Android build, set `ANDROID_HOME` to the SDK location if Studio has not created `local.properties`. Add the SDK's `platform-tools` directory to your `PATH` to use `adb`.

| Task | macOS / Linux | Windows PowerShell |
| --- | --- | --- |
| JVM unit tests | `./gradlew :shared:jvmTest` | `.\gradlew.bat :shared:jvmTest` |
| Android build (debug APK) | `./gradlew :androidApp:assembleDebug` | `.\gradlew.bat :androidApp:assembleDebug` |
| Desktop build (JVM) | `./gradlew :desktopApp:assemble` | `.\gradlew.bat :desktopApp:assemble` |
| Desktop run (JVM) | `./gradlew :desktopApp:run` | `.\gradlew.bat :desktopApp:run` |
| Web build (WasmJs) | `./gradlew :webApp:wasmJsBrowserDevelopmentWebpack` | `.\gradlew.bat :webApp:wasmJsBrowserDevelopmentWebpack` |
| Web run (WasmJs) | `./gradlew :webApp:wasmJsBrowserDevelopmentRun` | `.\gradlew.bat :webApp:wasmJsBrowserDevelopmentRun` |

**Desktop.** The run task opens a desktop window.

**Web.** Keep Gradle running and open the local URL printed by the development server if the browser does not open automatically. For the optional JS build, run `:webApp:jsBrowserDevelopmentRun` with the same wrapper.

**Android.** Select the `androidApp` run configuration and an emulator or connected device in Android Studio, then click **Run**. To use the APK built above, start an emulator or connect a device with USB debugging enabled and run the following from the Gradle project directory.

```sh
adb devices
adb install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
adb shell am start -n org.avitrack.app/.MainActivity
```

Open **AviTrack** from the device launcher.

**Optional iOS scaffold.** On macOS with Xcode, open [`iosApp.xcodeproj`](./AviTrack/iosApp/iosApp.xcodeproj/) and run the `iosApp` scheme on an iOS simulator. The CSV exporter for iOS is a stub. The walkthrough below covers the Desktop, Web, and Android builds.

## Supabase demo backend

Gradle bundles the demo project URL and public publishable key from [`gradle/supabase-demo.properties`](./AviTrack/gradle/supabase-demo.properties) through `:shared` on all three platforms. The defaults apply when `local.properties` is absent or only contains the Android SDK path. The demo project is shared. Use synthetic data, and expect online history and settings to reflect other sessions. The bundled snapshot is available at launch, and a successful cloud refresh may replace bundled history.

To run against a separate Supabase project:

1. Create a Supabase project and open its SQL Editor.
2. Run [`202611250001_initial_schema.sql`](./AviTrack/supabase/migrations/202611250001_initial_schema.sql), then [`202611260001_barn_flock_settings.sql`](./AviTrack/supabase/migrations/202611260001_barn_flock_settings.sql).
3. Set both `SUPABASE_URL` and `SUPABASE_ANON_KEY` to your project's API URL and **publishable key** or legacy **anon** JWT. Gradle reads each override from a `-P` property, a build environment variable (including on Vercel), or the Gradle project's `local.properties`, in that order. A partial override fails the build with an explanation. Rebuild and relaunch to use the new configuration on Android, Desktop, and Web.
4. Save a synthetic report and switch to **Online** to test a real upload. Bundled history serves as example data. The sync queue uploads the reports you save.

The migrations grant `anon` read, insert, and update access and define the matching RLS policies. The profile PINs switch roles inside the app. Reports upsert by `(barn_id, epoch_day)`, and the app derives the current flock size from stored mortality and the barn's initial count. If the backend configuration, request, or write confirmation fails, reports remain pending and the app log records the error.

## Five-minute judge walkthrough

1. **Open a barn and preview intake.** Sign in as **Carlos**, switch the header to **Offline**, and open **Barn 01 - North** or **Barn 02 - South**. In the bundled dataset, select **2026-11-18** using the **Date** button to see week **28** (North, **113.0 g/bird/day**) or week **18** (South, **75.0 g/bird/day**). These are ages on the seed date. The app recalculates the age for any other report date. Change **Daily feed consumption** and **Water meter reading** to see the per-bird estimates before saving. For example, on the North seed date, try approximately **2,030 kg** of feed and add **4.0 m³** to the **Previous reading**. If the cloud has replaced the bundled history, use a report date with a previous reading and follow the targets shown in the form.
2. **Trigger an early warning.** Use **Date** to select an unused day after the latest report for that barn. Enter all required numeric values and set both temperature minima to **22.0 °C** and both maxima to **29.5 °C** to exceed the default comfort limit. Use a water reading at or above the prior reading (for North, roughly **4 m³** added per elapsed day in the seed example), humidity **62%**, and mortality **1**. Choose **Save**, then review the **Early Warning Detected** dialog. If a previous demo session changed the barn's comfort limit, enter paired maxima above the configured limit.
3. **Observe session sync.** After closing the dialog, check that **Last submission** shows **Pending** (`PENDING`). Switch the header to **Online** and wait for **Synced** (`SYNCED`) after a successful upload. Keep the same app session open. A failed request leaves the report pending.
4. **Review and export as Office staff.** Sign out and sign in as **Dr. Elena**. Switch between North and South to compare live birds, intake, active alerts, trends, and recent reports. Open **Barn settings** (**Configurar nave**) to inspect or edit placement date, placement age, and the comfort limit. For a test edit, use your own demo backend or switch **Offline** before saving. Choose **Export CSV** and check the confirmation and destination. Android prompts for a save location, Web uses browser downloads, and Desktop shows the saved path.

Use the header controls during the walkthrough to verify instant **EN/ES** and **Day/Night** switching.
