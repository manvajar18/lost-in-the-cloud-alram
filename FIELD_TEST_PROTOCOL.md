# Field-Test Protocol — Lost in the Cloud Alram (₹0 Real-Phone Kit)

Run these tests with **2 or 3 existing / borrowed Android phones** (Android 8.0 / API 26 or newer) to tune `TrackerConfig` thresholds from real radio measurements. **Never commit raw `.csv` logs or personal GPS coordinates to Git** (already excluded in `.gitignore`).

> **Safety limit:** BLE range is short, bodies and bags weaken signal strength, and Bluetooth must stay on. Treat this app as a helper, not a guarantee of anyone's safety.

---

## 1. Before You Start (Device Checklist)

On each phone:
- [ ] Install the debug APK (`app/build/outputs/apk/debug/app-debug.apk`).
- [ ] Open the app, read and accept the bilingual **Privacy & Safety Notice (DPDP Act, 2023)**.
- [ ] Open **Settings → Request permissions** and grant Bluetooth, Location, and Notifications.
- [ ] Open **Settings → Battery settings** and set battery usage to **Unrestricted**.
- [ ] Open **Settings → Hardware and protocol diagnostics** and record:
  - Device brand/model (anonymized, e.g., `Phone A: Mid-range Android 14`)
  - `Role check`: `Full member (scan + advertise)` or `Receive-only`
  - Keep **Allow sending SOS** **OFF** on unattended phones; turn **ON** only on the phone testing SOS.

## 2. Group Setup (3-Phone Collision Check)

- [ ] On **Phone A**: open **Group → Create group**, name it `FieldTest`, tap **Show QR**.
- [ ] On **Phone B** and **Phone C**: tap **Group → Scan QR** on Phone A's screen.
- [ ] Verify all 3 phones show **3 different member IDs** (e.g., `#41`, `#118`, `#203`) with zero duplicate-ID warning banner.
- [ ] Force-close and reopen Phone B; verify the saved group and local names survive restart (Room DB).
- [ ] Open **Live → Start tracking** on all phones; open **Settings → Start CSV** on Phone A.

## 3. Structured Test Matrix

Tag each transition inside Phone A using the quick note buttons (**Open**, **Pocket**, **Bag**, **Crowd**) so `tools/analyze_csv.py` can separate conditions.

| ID | Scenario | Screen State | Duration | What to Measure |
|---|---|---|---|---|
| T1 | **Open ground** (walk away until `FAR`, then out of range until `LOST`, walk back) | Screen ON | 5 min | Seconds to `FAR`, seconds to `LOST`, seconds to recover `NEAR`, RSSI band |
| T2 | **Hand vs front pocket** (2–4 m apart, turn body away from Phone A) | Screen OFF (locked) | 10 min | RSSI drop when body blocks line of sight; false `FAR`/`LOST` alarms |
| T3 | **Inside backpack / thick bag** (zipped bag, walking normally) | Screen OFF (locked) | 10 min | Whether `Wide` preset cuts false alarms vs `Normal` |
| T4 | **Crowded room / corridor** (several people walking between phones) | Screen OFF (locked) | 15 min | False alarms per 15 min; `Near ↔ Far` flapping count |
| T5 | **35-minute screen-off soak** (phones stationary 2–3 m apart, locked) | Screen OFF (locked) | 35 min | Confirms 22-min safe scan refresh keeps packets arriving past Android's 30-min rule; record **battery %/hr** |
| T6 | **SOS latency (airplane mode + BT ON)** (turn ON `Allow sending SOS` on Phone C, hold 2s) | Receiver locked | 3 trials | Seconds until Phone A alarms (`tether_alerts_sos`); verify releasing finger does **not** cancel SOS; verify GPS coordinates save in **History** |
| T7 | **Failure & recovery** (turn BT OFF → wait 10s → BT ON; revoke Notifications/BLE permission) | Mixed | 3 min | Verify clear BT-OFF warning, clean auto-resume when BT turns back ON, no crash |
| T8 | **Cleanup (DPDP §12)** | Screen ON | 1 min | Tap **Settings → Delete all local data**; confirm group, History, CSV logs, and SOS opt-in reset cleanly |

## 4. Export & Analyze CSV Logs (Local Only)

1. Tap **Settings → Stop CSV** on Phone A.
2. Copy the private CSV via `adb` (USB debugging) without uploading it anywhere:
   ```powershell
   adb shell run-as com.manvajar.lostinthecloudalram.debug ls files/debug_logs
   adb exec-out run-as com.manvajar.lostinthecloudalram.debug cat files/debug_logs/<filename>.csv > local_run.csv
   ```
3. Run the local analyzer (prints percentiles & suggested `TrackerConfig` values):
   ```powershell
   python tools\analyze_csv.py local_run.csv
   ```
4. Delete `local_run.csv` after recording **anonymized** summary rows into `FIELD_TEST_REPORT.md`.

## 5. Anonymized Field-Test Recording Table

| Trial | Phone Pair (Anon) | Preset | Body/Bag | Screen | `FAR` Latency (s) | `LOST` Latency (s) | False Alarms / 15m | SOS Latency (s) | Battery %/hr | Notes |
|---|---|---|---|---|---:|---:|---:|---:|---:|---|
| T1 | `[PENDING]` | Normal | Open | ON | — | — | — | — | — | |
| T2 | `[PENDING]` | Normal | Pocket | OFF | — | — | — | — | — | |
| T3 | `[PENDING]` | Wide | Bag | OFF | — | — | — | — | — | |
| T4 | `[PENDING]` | Close / Normal | Crowd | OFF | — | — | — | — | — | |
| T5 | `[PENDING]` | Normal | Stationary | OFF (35m) | — | — | — | — | — | |
| T6 | `[PENDING]` | Normal | Open (BT only) | OFF | — | — | — | — | — | |
| T7 | `[PENDING]` | Normal | Recovery | Mixed | — | — | — | — | — | |
