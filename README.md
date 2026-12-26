# Lost in the Cloud Alarm

Offline Android (Java) family proximity helper for fairs, festivals, and crowded stations. Phones broadcast tiny Bluetooth LE packets and monitor signal strength to show group members as **Near**, **Far**, or **Lost**, ring an alarm when someone drifts away, trigger an **SOS** alert in range, and save the last-seen time and GPS location.

> **Important limit:** BLE range is short, walls/bodies weaken signals, and Bluetooth must stay on. Treat this app as a helper, not a guarantee of anyone's safety.

## User Guide
- Download the plain-language step-by-step family guide: [`user-guide/User_Guide_Lost_in_the_Cloud_Alarm.pdf`](user-guide/User_Guide_Lost_in_the_Cloud_Alarm.pdf) (9 pages, no internet required, includes sample preview screens and a redacted non-scannable demo QR).

## Key Constraints
- **Android + Java** (`minSdk 26`, Java 17, ViewBinding, Material 3)
- **No internet, no server, no Bluetooth pairing** (`INTERNET` permission is intentionally omitted)
- **Exact distance is never shown** — bodies and bags weaken RSSI

## Phase Roadmap
- [x] **Phase 0** — Foundation, BLE packet contract (`PacketCodec`), capability probe, API 26+ permission helper, unit tests, GitHub setup
- [x] **Phase 1** — Two-phone filtered BLE detection (`TetherService` foreground service + `ScanFilter`)
- [x] **Phase 2** — Kalman smoothing, Near/Far/Lost state machine, hysteresis, CSV logger
- [x] **Phase 3** — Alarm system (`USAGE_ALARM`), snooze, and screen-off / soak survival
- [x] **Phase 4** — Room database, QR group joining (ZXing), unique member IDs
- [x] **Phase 5** — SOS broadcast bit and offline last-seen GPS (`LocationManager`)
- [x] **Phase 6** — Full 5-screen UI (minimalist grouped-list Dark & Light + `App appearance` switcher, smooth motion, India DPDP EN/हिन्दी notice, `112`/`1098` Child Helpline manual dialer on Live & Settings, security hardening, opt-in SOS guard, open-source licenses, portrait QR scanner with auto-connect on join)
- [x] **Phase 7** — Field-test protocol, local CSV threshold-tuning analyzer (`tools/analyze_csv.py`), locked SOS visual polish, and honest readiness report (real 2–3 phone measurements marked `[PENDING]`)

## BLE Packet Layout (Phase 0 Contract)
Legacy Manufacturer Specific Data (`0xFF`, Company ID `0xFFFF` for dev/testing; 18 / 31 bytes total AD size):

| Bytes | Field | Purpose |
|---|---|---|
| 0–1 | Magic (`'L'`, `'C'`) | Filters out unrelated beacons |
| 2 | Version (`0x01`) | Protocol version |
| 3–6 | Group ID (4B big-endian) | 32-bit random group identifier |
| 7 | Member ID (1B) | `1..254` unique per group |
| 8 | Flags (1B) | `bit 0 = SOS`, `bit 1 = Low Battery` |
| 9 | Tx Power (1B signed) | Calibrated dBm or `0` |
| 10 | Sequence (1B) | Rolling `0..255` counter |

`0xFFFF` is reserved by Bluetooth SIG for internal testing/development only. A shipping build should migrate to a custom 128-bit Service Data UUID or assigned Company ID.

## Build, Test & Field-Tuning Tools (Windows)
Set `JAVA_HOME` to Android Studio's JBR if `java` is not on `PATH`:
```powershell
$env:JAVA_HOME = "M:\android studio\jbr"
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug --no-daemon
python tools\analyze_csv.py --self-test
```
Current verified automated baseline: **55/55 unit tests**, **0 Lint errors**, **0 restricted permissions** (`INTERNET`, `CALL_PHONE`, `READ_CONTACTS`, `WRITE_EXTERNAL_STORAGE`, `ACCESS_BACKGROUND_LOCATION`).

See [`FIELD_TEST_PROTOCOL.md`](FIELD_TEST_PROTOCOL.md) and [`FIELD_TEST_REPORT.md`](FIELD_TEST_REPORT.md) for the ₹0 2–3 phone testing guide and anonymized report template. Raw `.csv` logs and local `docs/` guides stay gitignored.

## Credits
- UI polishing skill in `.agents/skills/unslop/` is **unslop** by Damir Sokolovsky (`@heydamir`), licensed under **CC BY 4.0**.
- QR generation and scanning use **ZXing (`zxing-android-embedded`)** under **Apache License 2.0**.
- Local persistence and UI components use **AndroidX, Room, and Material Components** under **Apache License 2.0**.

## Copyright & License
**Copyright © 2026 Manvajar. All rights reserved.**

Original source code, UI designs, and app icon in this repository are proprietary and may not be copied, modified, or redistributed without prior written permission. See [`LICENSE`](LICENSE) for full terms and third-party notices.
