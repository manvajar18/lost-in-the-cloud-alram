# Lost in the Cloud Alram

Offline Android (Java) family proximity helper for fairs, festivals, and crowded stations. Phones broadcast tiny Bluetooth LE packets and monitor signal strength to show group members as **Near**, **Far**, or **Lost**, ring an alarm when someone drifts away, trigger an **SOS** alert in range, and save the last-seen time and GPS location.

> **Important limit:** BLE range is short, walls/bodies weaken signals, and Bluetooth must stay on. Treat this app as a helper, not a guarantee of anyone's safety.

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
- [x] **Phase 6** — Full 5-screen UI + local `unslop` design pass (Liquid Glass + Ink)
- [ ] **Phase 7** — Field testing (open ground, crowd, pockets/bags), threshold tuning, summary report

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

## Build & Test (Windows)
Set `JAVA_HOME` to Android Studio's JBR if `java` is not on `PATH`:
```powershell
$env:JAVA_HOME = "M:\android studio\jbr"
.\gradlew.bat testDebugUnitTest assembleDebug
```

## Credits
- UI polishing skill in `.agents/skills/unslop/` is **unslop** by Damir Sokolovsky (`@heydamir`), licensed under **CC BY 4.0**.
