# Battery Health

**[Download APK v1.3.0-preview.1 (Android 8.0+)](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk)** · [Release notes](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1) · [SHA-256 checksum](https://github.com/kcxy001/BatteryHealth/releases/download/v1.3.0-preview.1/BatteryHealth-1.3.0-preview.1.apk.sha256)

**Record every charge and discharge, understand capacity and health trends, and estimate endurance from your own usage history.**

Battery Health is a local-first Android battery manager for phones and tablets, developed as an independent derivative of the open-source ABattery project. It connects live readings, long-lived charge and discharge sessions, measured capacity, health trends and personalized endurance estimates so that results can be traced back to the records that produced them. The app has no account system, ads or analytics SDK and does **not** request the Android Internet permission.

> **Project status: first open-source pre-release `1.3.0-preview.1` (versionCode 17).** This independent derivative of ABattery/abCheck now provides a signed APK. The preview still needs validation on more devices.

[![Android CI](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml/badge.svg)](https://github.com/kcxy001/BatteryHealth/actions/workflows/android.yml)
[![Apache 2.0](https://img.shields.io/badge/base-Apache--2.0-blue.svg)](LICENSE)
[![MITNC-1.0](https://img.shields.io/badge/new%20maintainer%20work-MITNC--1.0-red.svg)](LICENSE-MITNC)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84.svg)](https://developer.android.com/)

## Background and relationship to upstream

The starting point is [abanana84/abattery](https://github.com/abanana84/abattery), now renamed [abCheck](https://github.com/abanana84/abCheck). This repository retains the upstream [Apache License 2.0](LICENSE) and copyright notices, then adds and reworks charging/discharging history, valid charge-interval measurement, health snapshots, personalized endurance, optional app-drain attribution, battery profiles, local backup/restore, adaptive layouts and collection diagnostics for this project's own needs.

This public repository starts a fresh Git history and contains only audited current source, tests and documentation, with no development-process records. **It contains no raw device database, full backup or direct device identifiers. Some algorithm regression tests use real-device samples after timestamp conversion and app-name classification; all showcase screenshots use synthetic demonstration data.** ABattery is named only to describe provenance. This is an independent community fork, not an official ABattery release, and it is not endorsed by the upstream maintainers. The public package uses its own applicationId, `io.github.kcxy001.batteryhealth`, so it can coexist with upstream `com.abanana.abattery` without replacing it.

## Features implemented today

| Area | What is present in this source tree |
| --- | --- |
| Live status | Battery level, charging/discharging state, current, voltage, temperature and charging power, plus local state transitions |
| Live charts | Current and temperature charts with 1-minute, 10-minute, 1-hour and 12-hour ranges; missing readings and gaps break the line |
| Charge and discharge history | Separate tabs, paged lists, date navigation, an overview chart, session details and raw quality events |
| Capacity and health | Full-charge capacity inferred from eligible charge intervals, weighted across five SOC-span bands; historical health snapshots distinguish measured, design and system-reported values |
| Health trend | Measurement points, configurable centered fit window (0–30 days), 1–365-day or all-saved display range, and configurable measurement/fit colors |
| Capacity comparison | Compares recent and previous non-overlapping eligible measurements using weights and sample variability; states when data is accumulating |
| Endurance | Current and full-charge screen-on and standby estimates from local discharge history, charge-to-full evidence, and a fallback to valid screen-on samples when a whole-session fit is unusable |
| App-drain analysis | Optional foreground-usage access attributes measured charge loss inside a session to apps or generic categories and explains whole-device drain during their foreground use |
| Battery profiles | Replacement boundaries, design capacity, source and notes; old sessions and snapshots remain with the old profile while a new battery accumulates separately |
| Alerts and monitoring | Separate charging, screen-on and screen-off sampling intervals; charge-level, high-temperature and low-temperature alerts; explicit stopped state persists |
| Local data management | Storage cap and maintenance, validated versioned ZIP export, identity-based merge restore, idempotent skips and optional settings restore |
| Collection diagnostics | Sample availability, interval and gap summaries by collection mode for recent 24-hour/7-day windows; classified availability diagnostics without raw exception messages |
| Adaptive UI | Single-column phone layout, compact two-column wide layout and history list/detail panes; content and key state survive narrow windows, large fonts, rotation and resizing |
| Appearance and language | Light/dark/system theme, 16 selectable app languages, custom chart colors; Chinese and default English cover newer text while other languages retain existing translations with English fallback |

The UI is the actual Compose implementation from this repository; no showcase-only screens are fabricated.

## Screenshots

The images below are real renders of **this public candidate running in isolated Android 16/API 36 emulators**, captured at phone and tablet window sizes. Records shown are explicitly **synthetic demonstration data**, not personal records from a physical device and not untreated real captures. No image editor rewrote app content.

| Phone: home | Phone: history | Phone: endurance | Phone: settings |
| --- | --- | --- | --- |
| [![Phone home](docs/images/phone-home.png)](docs/images/phone-home.png) | [![Phone history](docs/images/phone-history.png)](docs/images/phone-history.png) | [![Phone endurance](docs/images/phone-endurance.png)](docs/images/phone-endurance.png) | [![Phone settings](docs/images/phone-settings.png)](docs/images/phone-settings.png) |

| Tablet: two-column home | History list and detail | Two-column settings |
| --- | --- | --- |
| [![Tablet home](docs/images/tablet-home.png)](docs/images/tablet-home.png) | [![Tablet history](docs/images/tablet-history.png)](docs/images/tablet-history.png) | [![Tablet settings](docs/images/tablet-settings.png)](docs/images/tablet-settings.png) |

Version, window configuration, data provenance, pixel dimensions and SHA-256 are recorded in [docs/images/screenshots.json](docs/images/screenshots.json).

## Install and use

Download the signed APK from [v1.3.0-preview.1](https://github.com/kcxy001/BatteryHealth/releases/tag/v1.3.0-preview.1). Android 8.0 or newer is required.

1. Open the home screen for live readings. Background sampling is off by default and starts only when you enable it.
2. Choose separate charging, screen-on and screen-off intervals, alerts and log capacity in monitor settings.
3. Accumulate normal charge/discharge sessions. Health measurement needs a usable charge counter and a valid interval spanning at least 10 SOC points; otherwise the UI says it is collecting data or why a record was excluded.
4. Grant the optional system Usage Access permission only if you want per-app estimates. The overall history remains usable without it.
5. Register a battery replacement boundary before changing the battery. Backups are saved to a location you choose through Android's system file picker.

### Install identity and old data

- Package: `io.github.kcxy001.batteryhealth`. This is a distinct app identity, **not** an in-place upgrade of an existing `com.abanana.abattery` installation or the upstream package. It has its own Android app-sandbox data directory and does not overwrite those installations.
- A compatible ZIP backup exported from an older version can be imported through the system picker. Keep the original app and a full backup before trying a migration; do not delete the only copy of your records. This public candidate has not performed a cross-package migration on a user's physical phone.
- Public releases use this project's independent release signing key. If you previously installed a self-built Debug APK with the same package name, export a compatible backup first; the different signing certificate requires reinstalling the app when switching to the Release APK.

## How capacity and health are estimated

The app distinguishes four quantities:

- **Design capacity**: the baseline of the active battery profile, supplied by the user, a system field or a narrowly scoped known-model fallback.
- **System-reported capacity**: shown only when the device/OEM actually exposes it; fields vary by vendor, and unavailable values stay missing.
- **Measured full-charge capacity**: inferred inside a selected charge interval as `net charge mAh × 100 / ΔSOC`, after counter range, time order, gap, reverse-direction and counter-jump checks. Each session contributes at most its widest eligible interval.
- **Health snapshot**: the first valid measurement stores that session's capacity, design baseline, percentage, weight and algorithm version. Later edits to current design capacity or trend windows do not rewrite old snapshots.

Eligible measurements use five SOC-span weights: 1.00 at 60+ points, 0.85 at 40–below 60, 0.60 at 25–below 40, 0.35 at 15–below 25 and 0.15 at 10–below 15. The current aggregate uses the latest ten eligible measurements from the active profile, weighted by those span weights. The health-chart fitting window is a way to read the stored points; it is not extra evidence or a calibration claim.

Screen-on and standby are estimated separately. App-level endurance appears only with enough sessions and coverage, otherwise the display falls back to aggregate history. An app rate describes **whole-device** drain while that app is in the foreground, including display, network, system and background load; it is not isolated process power. See [battery-estimation.md](docs/battery-estimation.md) and [android-battery-data.md](docs/android-battery-data.md).

## Permissions and privacy

- No `INTERNET` permission, ads, in-app purchases, account system or analytics SDK. Records and calculations stay on-device.
- Permissions: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` and `WAKE_LOCK` support sampling only after the user enables it; `POST_NOTIFICATIONS` supports the ongoing notification and battery alerts; `RECEIVE_BOOT_COMPLETED` resumes a previously enabled collector after reboot/package update; `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` is an optional background setting; `PACKAGE_USAGE_STATS` is the optional Usage Access permission.
- Rolling raw samples are retained for 3 days and session archives for 365 days under the current rules, subject to the user's log capacity. There is no built-in upload endpoint. A user-exported ZIP goes to the location chosen in Android's file picker. Android system backup (`allowBackup=true`) may retain or restore app data through the user's system backup provider depending on device settings.
- Public test fixtures are sanitized: no accounts, device serial numbers, IMEI, Android ID, real app package names, databases or full backups. See [PRIVACY.md](PRIVACY.md) and the [fixture note](app/src/test/resources/README.md).

## Compatibility and validation scope

- Minimum **Android 8.0 / API 26**; `compileSdk` and `targetSdk` are **36**. Build uses JDK 17, Android SDK 36 and the repository's Gradle 8.14.5 wrapper.
- JVM regression, lint and APK build were actually run for this candidate on Windows/JDK 17. The GitHub Actions workflow is configured to repeat source checks on Ubuntu/JDK 17. See Actions for actual run results.
- Early 1.2.3 development records include installation/browsing and UI captures on a Xiaomi 14 (Android 16/API 36) and a nubia NP05J tablet (Android 16/API 36). Those are provenance of earlier materials, **not** a claim that this public package was revalidated on those physical devices. Public screenshots here come from API 36 isolated emulators.
- Manufacturers expose current, temperature, capacity, cycle and charge-counter data differently. Missing values show `N/A` or an explanation instead of invented numbers; no per-device accuracy claim is made. API 26–29 window fallback, vendor split-screen, foldable hinges, ChromeOS pointer/keyboard and spoken TalkBack output still need validation on suitable devices.

## Current limitations

- This is a pre-release that still needs validation across more devices and use cases.
- Capacity, health and endurance are estimates from readable signals and local history, not laboratory measurements or manufacturer service diagnostics. Usage and charging changes affect results.
- Some devices do not expose a charge counter, design capacity, full-charge capacity or cycle count. The app can only display available data or ask for more usable records.
- Background cadence depends on Android power management and OEM policy. Not every UI clock tick reads the hardware, and scheduling is not a guarantee of exact wake-up seconds.
- Per-app analysis requires optional Usage Access. Without it the breakdown is absent; ranking is a reference for usage scenarios, not process-level power measurement.
- Chinese and default English cover newer text across 16 selectable languages; the other languages retain earlier translations and fall back to English for untranslated entries.
- Scrolling and chart switching on large histories depend on device, system and data size. No universal performance claim is made.

## Build from source

Requirements: JDK 17, Android SDK Platform 36, the checked-in Gradle wrapper and Python 3 for resource/rule checks. No machine-specific path, custom Maven proxy or hidden script is required by the source tree.

```bash
git clone https://github.com/kcxy001/BatteryHealth.git battery-health
cd battery-health
./gradlew testDebugUnitTest lintDebug assembleDebug
```

On Windows use `gradlew.bat`. The Debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Run the repository checks with:

```bash
python3 -B scripts/check_ui_rules.py
python3 -B scripts/generate_locale_strings.py --check
python3 -B -m unittest discover -s scripts/tests -v
```

Release builds enable R8 shrinking and keep the checked-in rules. The repository contains **no signing configuration or key**. A plain `assembleRelease` produces an unsigned artifact; maintainers sign and verify the distribution APK in a controlled environment before uploading it to GitHub Releases. See [validation.md](docs/validation.md).

## Roadmap — not implemented in this round

These are planned directions, not existing functionality:

- Personalized charging prediction with a multilayer perceptron, plus dynamic updates during charging for a better estimated time to full.
- Cross-device evaluation and calibration of prediction models; course labs, non-public personal data or untested accuracy figures are not product claims.
- A user-chosen prediction-testing mechanism whose data and purpose are clear before opting in, and privacy-minded data-sharing interfaces.

This public repository includes no machine-learning coursework, training scripts, model weights, personal device database or upload endpoint. No new Internet permission, analytics SDK, advertising or account system will be added without a separate design, review and authorization. See [CHANGELOG.md](CHANGELOG.md).

## Contributing and support

Reproducible bugs, device-reading differences, translations, documentation fixes, tests and implementation changes are welcome. Read [CONTRIBUTING.md](.github/CONTRIBUTING.md) and [CODE_OF_CONDUCT.md](.github/CODE_OF_CONDUCT.md) first. Remove accounts, device identifiers, app-usage details, raw databases and full backups before posting. Do not disclose exploitable security details in a public issue. See [SUPPORT.md](.github/SUPPORT.md) and [GitHub Issues](https://github.com/kcxy001/BatteryHealth/issues).

## License, provenance and acknowledgements

This is an independent derivative of [ABattery](https://github.com/abanana84/abattery), now [abCheck](https://github.com/abanana84/abCheck). The original [Apache License 2.0](LICENSE) and copyright notice **Copyright 2026 ABattery contributors** are retained verbatim. We thank the ABattery author and contributors for the foundation; upstream contributions are not this fork's independent work.

Compared with upstream, this repository adds or reworks session history and health analysis, app-drain attribution, profiles, backup/restore, adaptive layouts, diagnostics and localization. Modified upstream files carry a change notice; see [NOTICE](NOTICE).

Material through commit `2ba4313538d1` retains its existing terms. After that commit, [MITNC-1.0](LICENSE-MITNC) applies by default to original additions and original portions of changes that maintainer kcxy001 has the right to license. It grants no rights to Anthropic or the other excluded parties it defines. Upstream material and external contributions submitted under [Apache-2.0](LICENSE) retain that license. Include both licenses and [NOTICE](NOTICE) when redistributing a version containing both kinds of material.

Third-party dependencies are declared in the Gradle version catalog and are used under their respective open-source licenses (AndroidX, Jetpack Compose, Kotlin, Hilt, Room, Paging, JUnit and others). No paid font or third-party artwork requiring a separate license is bundled. The ABattery name is used only for provenance and does not imply an official release or upstream endorsement.

---

More documentation: [Architecture](docs/architecture.md) · [Estimation rules](docs/battery-estimation.md) · [UI guidelines](docs/ui-guidelines.md) · [Validation](docs/validation.md) · [Privacy](PRIVACY.md) · [Security](SECURITY.md)
