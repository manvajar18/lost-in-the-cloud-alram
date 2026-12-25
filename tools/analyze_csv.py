#!/usr/bin/env python3
"""Local CSV analyzer & TrackerConfig threshold tuner for Lost in the Cloud Alram.

Reads exported CSV files from app-private filesDir/debug_logs/, omits personal notes and GPS
coordinates from output, computes RSSI/gap percentiles, counts Near<->Far flaps, and suggests
starting Close/Normal/Wide thresholds with a 6 dB hysteresis gap.

Usage:
    python tools/analyze_csv.py <path-to-log.csv> [more.csv ...]
    python tools/analyze_csv.py --self-test
"""

from __future__ import annotations

import csv
import io
import math
import sys
from collections import defaultdict
from pathlib import Path
from typing import Dict, List, Tuple

CURRENT_PRESETS: Dict[str, Tuple[float, float, int]] = {
    "Close": (-70.0, -64.0, 20),
    "Normal": (-78.0, -72.0, 20),
    "Wide": (-85.0, -79.0, 20),
}
HYSTERESIS_DB = 6.0


def percentile(values: List[float], pct: float) -> float:
    if not values:
        return math.nan
    ordered = sorted(values)
    if len(ordered) == 1:
        return ordered[0]
    pos = (pct / 100.0) * (len(ordered) - 1)
    lo = int(math.floor(pos))
    hi = min(lo + 1, len(ordered) - 1)
    frac = pos - lo
    return ordered[lo] + (ordered[hi] - ordered[lo]) * frac


def analyze_rows(rows: List[Dict[str, str]]) -> Dict[str, object]:
    raw_by_member: Dict[str, List[float]] = defaultdict(list)
    filt_by_member: Dict[str, List[float]] = defaultdict(list)
    times_by_member: Dict[str, List[int]] = defaultdict(list)
    state_counts: Dict[str, int] = defaultdict(int)
    transitions: Dict[str, int] = defaultdict(int)
    flaps = 0
    sos_packets = 0
    all_gaps_ms: List[float] = []

    for row in rows:
        event = (row.get("event") or "").strip().upper()
        member = (row.get("member_id") or "").strip()
        if event == "PACKET" and member:
            try:
                raw_rssi = float(row["raw_rssi_dbm"])
                filt_rssi = float(row["filtered_rssi_dbm"])
                elapsed_ms = int(row["elapsed_ms"])
            except (KeyError, ValueError):
                continue
            if raw_rssi >= 127.0:
                continue
            raw_by_member[member].append(raw_rssi)
            filt_by_member[member].append(filt_rssi)
            times_by_member[member].append(elapsed_ms)
            state_counts[(row.get("state") or "UNKNOWN").strip().upper()] += 1
            if (row.get("sos") or "").strip() == "1":
                sos_packets += 1
        elif event == "TRANSITION":
            note = (row.get("note") or "").strip().upper()
            if "->" in note:
                transitions[note] += 1
                if note in ("NEAR->FAR", "FAR->NEAR"):
                    flaps += 1

    for member, timestamps in times_by_member.items():
        ordered = sorted(timestamps)
        for prev, curr in zip(ordered, ordered[1:]):
            gap = curr - prev
            if gap >= 0:
                all_gaps_ms.append(float(gap))

    all_filt = [v for vals in filt_by_member.values() for v in vals]
    all_raw = [v for vals in raw_by_member.values() for v in vals]

    # Suggest Normal near->far slightly below p10 of in-range filtered RSSI (clamped to sane BLE range).
    suggested_near_to_far = None
    suggested_far_to_near = None
    if all_filt:
        p10 = percentile(all_filt, 10)
        suggested_near_to_far = max(-92.0, min(-65.0, round(p10 - 3.0)))
        suggested_far_to_near = suggested_near_to_far + HYSTERESIS_DB

    suggested_lost_sec = 20
    if all_gaps_ms:
        p95_sec = percentile(all_gaps_ms, 95) / 1000.0
        suggested_lost_sec = max(15, min(45, int(math.ceil(max(20.0, p95_sec * 3.0)))))

    return {
        "members": sorted(raw_by_member.keys()),
        "packet_count": len(all_raw),
        "sos_packets": sos_packets,
        "state_counts": dict(state_counts),
        "transitions": dict(transitions),
        "near_far_flaps": flaps,
        "raw_p10_p50_p90": (
            percentile(all_raw, 10),
            percentile(all_raw, 50),
            percentile(all_raw, 90),
        ),
        "filt_p10_p50_p90": (
            percentile(all_filt, 10),
            percentile(all_filt, 50),
            percentile(all_filt, 90),
        ),
        "gap_p50_p95_max_s": (
            percentile(all_gaps_ms, 50) / 1000.0 if all_gaps_ms else math.nan,
            percentile(all_gaps_ms, 95) / 1000.0 if all_gaps_ms else math.nan,
            max(all_gaps_ms) / 1000.0 if all_gaps_ms else math.nan,
        ),
        "suggested_normal": (suggested_near_to_far, suggested_far_to_near, suggested_lost_sec),
    }


def format_triplet(values: Tuple[float, float, float], unit: str) -> str:
    if any(math.isnan(v) for v in values):
        return "n/a"
    return f"{values[0]:.1f} / {values[1]:.1f} / {values[2]:.1f} {unit}"


def print_report(stats: Dict[str, object]) -> None:
    print("=== Lost in the Cloud Alram — Anonymized CSV Analysis ===")
    print(f"Members observed   : {len(stats['members'])}")
    print(f"Valid packets      : {stats['packet_count']} (SOS-flagged: {stats['sos_packets']})")
    print(f"State counts       : {stats['state_counts']}")
    print(f"Transitions        : {stats['transitions']}")
    print(f"Near<->Far flaps   : {stats['near_far_flaps']}")
    print(f"Raw RSSI p10/50/90 : {format_triplet(stats['raw_p10_p50_p90'], 'dBm')}")
    print(f"Filt RSSI p10/50/90: {format_triplet(stats['filt_p10_p50_p90'], 'dBm')}")
    print(f"Gap p50/p95/max    : {format_triplet(stats['gap_p50_p95_max_s'], 's')}")
    print("\nCurrent TrackerConfig presets (near->far / far->near / lost_s):")
    for name, (n2f, f2n, lost_s) in CURRENT_PRESETS.items():
        print(f"  {name:6s}: {n2f:.0f} dBm / {f2n:.0f} dBm / {lost_s}s")
    n2f, f2n, lost_s = stats["suggested_normal"]
    if n2f is not None:
        print("\nSuggested Normal starting point (verify with more field runs):")
        print(f"  Normal: {n2f:.0f} dBm / {f2n:.0f} dBm / {lost_s}s (6 dB hysteresis)")
    else:
        print("\nNot enough valid packet rows to suggest thresholds.")


def run_self_test() -> int:
    sample_csv = "\n".join(
        [
            "wall_time,elapsed_ms,event,group_code,self_member,member_id,raw_rssi_dbm,filtered_rssi_dbm,trend_dbm,state,sos,seq,note",
            "2026-12-26T00:00:01.000,1000,PACKET,4C43-0001,1,2,-62,-62.00,0.00,NEAR,0,1,",
            "2026-12-26T00:00:02.000,2000,PACKET,4C43-0001,1,2,-76,-68.50,-3.10,NEAR,0,2,",
            "2026-12-26T00:00:03.200,3200,PACKET,4C43-0001,1,2,127,-68.50,0.00,NEAR,0,3,",
            "2026-12-26T00:00:04.500,4500,PACKET,4C43-0001,1,2,-74,-71.20,-1.80,FAR,1,4,",
            "2026-12-26T00:00:04.600,4600,TRANSITION,4C43-0001,1,2,-74,-71.20,,FAR,,,NEAR->FAR",
            "2026-12-26T00:00:06.000,6000,PACKET,4C43-0001,1,2,-66,-68.80,2.40,NEAR,0,5,",
            "2026-12-26T00:00:06.100,6100,TRANSITION,4C43-0001,1,2,-66,-68.80,,NEAR,,,FAR->NEAR",
        ]
    )
    reader = csv.DictReader(io.StringIO(sample_csv))
    stats = analyze_rows(list(reader))
    assert stats["packet_count"] == 4, f"expected 4 valid packets (skipping RSSI 127), got {stats['packet_count']}"
    assert stats["sos_packets"] == 1, f"expected 1 SOS packet, got {stats['sos_packets']}"
    assert stats["near_far_flaps"] == 2, f"expected 2 flaps, got {stats['near_far_flaps']}"
    n2f, f2n, lost_s = stats["suggested_normal"]
    assert n2f is not None and f2n - n2f == HYSTERESIS_DB and lost_s >= 15
    print("SELF_TEST=PASS (synthetic data only; RSSI 127 skipped, SOS & flaps counted)")
    print_report(stats)
    return 0


def main(argv: List[str]) -> int:
    if len(argv) < 2:
        print(__doc__)
        return 2
    if argv[1] == "--self-test":
        return run_self_test()

    all_rows: List[Dict[str, str]] = []
    for raw_path in argv[1:]:
        path = Path(raw_path)
        if not path.is_file():
            print(f"File not found: {path}", file=sys.stderr)
            return 1
        with path.open("r", encoding="utf-8", newline="") as handle:
            all_rows.extend(csv.DictReader(handle))

    print_report(analyze_rows(all_rows))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
