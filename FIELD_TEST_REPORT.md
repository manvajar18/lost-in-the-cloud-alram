# Final Phase 7 Field-Test & Readiness Report — Lost in the Cloud Alram

> **Transparency note:** This repository was built and verified with automated JUnit tests, Android Lint, static security checks, and an **Android 17 emulator** (`Medium_Phone_API_37.0`, single simulated BLE radio). **No physical 2–3 phone radio measurements were fabricated.** Real-world rows below remain marked `[PENDING]` until run on your phones using [`FIELD_TEST_PROTOCOL.md`](FIELD_TEST_PROTOCOL.md) and analyzed locally with [`tools/analyze_csv.py`](tools/analyze_csv.py).

## 1. Completed & Verified Checks (Phases 0–7)

| Area | Verification Method | Result |
|---|---|---|
| **BLE Packet Contract & Filtering** | `PacketCodecTest` (9), `RawSightingStoreTest` (4), `ScanStartGuardTest` (2) | **PASS** — 18 / 31 byte legacy AD, 56-bit `ScanFilter` mask, RSSI `127` rejected, 4-starts/30s guard |
| **Kalman Filter & State Machine** | `SignalFilterTest` (4), `MemberTrackerTest` (7), `RealUserScenarioTest` (5) | **PASS** — cold-start seed, hysteresis (6 dB), 3s/2s dwell, independent 20s Lost tick, filter reset on recovery |
| **Alarm Policy & Screen-Off FGS** | `AlarmPolicyTest` (5) + Android 17 emulator FGS check | **PASS** — multi-member Lost, 60s snooze re-arm, `connectedDevice|location` FGS, BT OFF/ON pause & resume |
| **Room DB & QR Group Joining** | `QrPayloadCodecTest` (6) + emulator `MelaTrip` QR dialog | **PASS** — Room v1 schema exported, no member ID inside QR, random `1..254` IDs, `30-day` retention pruning |
| **SOS & Offline Last-Seen GPS** | `SosPolicyTest` (4), `LocationSnapshotTest` (1) + emulator SOS E2E | **PASS** — opt-in OFF by default, confirmation dialog, 2s deterministic hold survives finger release, deliberate second tap cancels, Room GPS pin saved (`±5m`) |
| **Security & Indian Law Readiness** | `SecurityAndComplianceTest` (5) + merged manifest scan + `logcat` audit | **PASS** — CWE-1236 CSV neutralization, 256-char QR cap, bidi/control stripping, tapjacking defense, **0** restricted permissions (`INTERNET`, `CALL_PHONE`, `READ_CONTACTS`, `WRITE_EXTERNAL_STORAGE`, `ACCESS_BACKGROUND_LOCATION`), **0** `Log.*` PII leaks, bilingual EN/हिन्दी DPDP notice, Delete All local data, manual `Dial 112` / `Dial 1098` |
| **UI/UX (`unslop` + Ember & Sand)** | Light & Dark visual QA across all 5 screens (`Medium_Phone_API_37.0`) | **PASS** — rounded pill buttons (`24dp`), frosted Liquid Glass cards, optical `SignalDialView`, neutral locked SOS pill, smooth `cubic-bezier(0.22, 1, 0.36, 1)` motion |
| **Build, Unit Tests & Lint** | `.\gradlew.bat testDebugUnitTest assembleDebug lintDebug --no-daemon` | **PASS** — **52/52 unit tests**, **0 Lint errors**, clean APK |
| **CSV Threshold Tuner** | `python tools\analyze_csv.py --self-test` (synthetic data only) | **PASS** — skips `RSSI = 127`, counts SOS & flaps, outputs 6 dB hysteresis suggestion |

## 2. Current Starting Defaults (`TrackerConfig.java`)

Until physical multi-phone CSV logs are collected, defaults remain conservative starting points:

| Preset | Near → Far | Far → Near | Far Dwell | Near Dwell | Lost Timeout | Kalman `Q` / `R` |
|---|---:|---:|---:|---:|---:|---:|
| **Close** | `-70 dBm` | `-64 dBm` | `3.0 s` | `2.0 s` | `20 s` | `0.125 / 4.0` |
| **Normal** | `-78 dBm` | `-72 dBm` | `3.0 s` | `2.0 s` | `20 s` | `0.125 / 4.0` |
| **Wide** | `-85 dBm` | `-79 dBm` | `3.0 s` | `2.0 s` | `20 s` | `0.125 / 4.0` |

## 3. Real-Phone Field Results *(Pending Hardware)*

| Metric | Target | Measured Result | Status |
|---|---|---|---|
| Phone models tested (2–3 Android brands) | Android 8–15+ | `[PENDING]` | Pending phones |
| Open-ground `FAR` / `LOST` detection latency | ~20–25 s (`LOST`) | `[PENDING]` | Pending phones |
| Pocket / bag / crowd false alarms per 15 min | Low / tolerable | `[PENDING]` | Pending phones |
| 35-minute screen-off soak test (past 30-min rule) | Continuous packets | `[PENDING]` | Pending phones |
| SOS alert latency (airplane mode + BT ON) | < 3 s | `[PENDING]` | Pending phones |
| Battery drain per hour (screen OFF) | Measure %/hr | `[PENDING]` | Pending phones |
| Receive-only phone fallback verified | Scans without crash | `[PENDING]` | Pending phones |

## 4. Before Any Public Play Store Release

1. Replace dev Company ID `0xFFFF` with a **Bluetooth SIG-assigned Company ID** or a custom **128-bit Service Data UUID (`0x21`)**.
2. Complete formal legal review against **India DPDP Act 2023 & DPDP Rules 2025** and publish an online Privacy Policy URL (required by Google Play Console).
3. Configure a release signing keystore (never committed to Git), enable/test R8 shrinking rules, and run Play Console Data Safety & Foreground Service declaration reviews (`connectedDevice` + `location`).
4. Apply any tuned `TrackerConfig` values measured from your `FIELD_TEST_PROTOCOL.md` CSV runs.
