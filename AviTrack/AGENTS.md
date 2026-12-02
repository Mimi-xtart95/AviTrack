# AviTrack — Project & Coding Rules (KMP Contest)

## Stack & Targets
- **Project:** AviTrack (Offline-first digital logbook & early warning system for laying hen farms).
- **Module & Package:** `org.avitrack.app` inside `shared/src/commonMain/kotlin/org/avitrack/app/`.
- **Targets:** `commonMain` (core, UI, state), `androidMain`, `jvmMain` (Desktop), `wasmJsMain` & `jsMain` (Web/Vercel), `iosMain` (compilation stub). Entrypoints live in `androidApp`, `desktopApp`, `webApp`.
- **UI:** Compose Multiplatform (Material 3). No platform-specific UI libraries.

## Strict Coding Standards (20% Jury Score)
- Follow **Kotlin Coding Conventions** strictly (`https://kotlinlang.org/docs/coding-conventions.html`).
- All code identifiers (classes, functions, variables, comments, git commits) MUST be in **English**.
- UI strings must support runtime switching between **English (default)** and **Spanish** via a lightweight pure-Kotlin `CompositionLocal` (`LocalStrings`).
- Prefer immutable `data class`, `sealed interface`, `StateFlow`, and pure functions in `commonMain`.
- Avoid `!!` (not-null assertion), wildcard imports (`*`), and magic numbers (use named constants).

## Domain & Zootechnical Rules
- Egg counts are NOT logged (handled externally by Moba grading machines).
- Daily log inputs: `analogTempMin`, `analogTempMax`, `digitalTempMin`, `digitalTempMax` (°C),
  `relativeHumidityAvg` (%), `mortalityCount` (birds/day), `feedKg` (kg/day), `waterM3` (cumulative meter reading in m³),
  `litterPercentage` (manure removed, 0..100 in steps of 10), and `notes` (String).
- Alive birds are dynamically decremented: `aliveBirds = initialBirdCount - cumulativeMortality`.
- Average daily water consumption is the difference from the preceding reading for the same barn divided by the number
  of elapsed days. Convert that daily volume to cm³ per live bird. Water intake is unavailable for the first reading,
  a reading below the preceding reading, or a flock with no live birds. These cases produce no water intake alert.
- Flock age for a report is `placementAgeWeeks + max(0, epochDay - placementEpochDay) / 7` using whole weeks.
- Use the standard 99-week feed curve in `ZootechnicalEngine`, clamping the reference week to 1..99.
  At weeks 18, 28, and 30 the targets are 75, 113, and 118 g/bird/day respectively. Weeks 31..51 use 118 g
  and weeks 52..99 use 119 g.
- Alert thresholds:
  - Temperature alerts occur below the barn's comfort minimum (default 18.0 °C) or above its comfort maximum
    (default 28.0 °C) on either probe. The Office profile can configure both thresholds and the flock placement details.
  - Sensor drift alerts occur when the analog and digital minima or maxima differ by more than the barn's configured
    deviation limit (default 2.0 °C, adjustable in Office).
  - Sustained mortality uses a fixed threshold of more than 0.02% of live birds for at least 3 consecutive days
    without explanatory notes.
  - Feed intake alerts occur outside 90–110% of the weekly target in g/bird/day.
  - Water intake alerts occur outside 1.80–2.20 times the weekly feed target, expressed in cm³/bird/day.
    Feed and water limits are rounded to one decimal place.
  - Humidity and manure removal are recorded for information and do not generate alerts.
- The demo contains two barns: Barn 01 - North and Barn 02 - South.

## Token-Saving Output Protocol
- Output **ONLY** requested code or file diffs.
- **NO** greetings, explanations, summaries, or post-code commentary unless explicitly asked.
