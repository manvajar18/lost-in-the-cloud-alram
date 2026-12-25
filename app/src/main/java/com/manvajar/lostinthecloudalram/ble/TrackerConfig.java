package com.manvajar.lostinthecloudalram.ble;

/**
 * Tunable thresholds for {@link MemberTracker}. Defaults are starting points to refine during
 * Phase 7 real-world testing across open ground, crowded rooms, pockets, and bags.
 */
public final class TrackerConfig {

    public static final long DEFAULT_FAR_DWELL_MS = 3_000L;
    public static final long DEFAULT_NEAR_DWELL_MS = 2_000L;
    public static final long DEFAULT_LOST_TIMEOUT_MS = 20_000L;

    public final String presetName;
    public final double nearToFarRssiDbm;
    public final double farToNearRssiDbm;
    public final long farDwellMs;
    public final long nearDwellMs;
    public final long lostTimeoutMs;
    public final double processNoiseQ;
    public final double measurementNoiseR;

    public TrackerConfig(
            String presetName,
            double nearToFarRssiDbm,
            double farToNearRssiDbm,
            long farDwellMs,
            long nearDwellMs,
            long lostTimeoutMs,
            double processNoiseQ,
            double measurementNoiseR) {
        if (farToNearRssiDbm <= nearToFarRssiDbm) {
            throw new IllegalArgumentException(
                    "farToNearRssiDbm must be greater than nearToFarRssiDbm for hysteresis");
        }
        if (farDwellMs < 0L || nearDwellMs < 0L || lostTimeoutMs <= 0L) {
            throw new IllegalArgumentException("Dwell times must be >= 0 and lostTimeoutMs > 0");
        }
        if (processNoiseQ <= 0.0 || measurementNoiseR <= 0.0) {
            throw new IllegalArgumentException("Kalman noise parameters must be positive");
        }
        this.presetName = presetName;
        this.nearToFarRssiDbm = nearToFarRssiDbm;
        this.farToNearRssiDbm = farToNearRssiDbm;
        this.farDwellMs = farDwellMs;
        this.nearDwellMs = nearDwellMs;
        this.lostTimeoutMs = lostTimeoutMs;
        this.processNoiseQ = processNoiseQ;
        this.measurementNoiseR = measurementNoiseR;
    }

    /** Tighter zone for very crowded stations or younger children. */
    public static TrackerConfig close() {
        return new TrackerConfig(
                "Close",
                -70.0,
                -64.0,
                DEFAULT_FAR_DWELL_MS,
                DEFAULT_NEAR_DWELL_MS,
                DEFAULT_LOST_TIMEOUT_MS,
                SignalFilter.DEFAULT_PROCESS_NOISE_Q,
                SignalFilter.DEFAULT_MEASUREMENT_NOISE_R);
    }

    /** Balanced starting defaults with 6 dB hysteresis gap. */
    public static TrackerConfig normal() {
        return new TrackerConfig(
                "Normal",
                -78.0,
                -72.0,
                DEFAULT_FAR_DWELL_MS,
                DEFAULT_NEAR_DWELL_MS,
                DEFAULT_LOST_TIMEOUT_MS,
                SignalFilter.DEFAULT_PROCESS_NOISE_Q,
                SignalFilter.DEFAULT_MEASUREMENT_NOISE_R);
    }

    /** Wider zone for open parks/grounds or phones kept inside thick bags. */
    public static TrackerConfig wide() {
        return new TrackerConfig(
                "Wide",
                -85.0,
                -79.0,
                DEFAULT_FAR_DWELL_MS,
                DEFAULT_NEAR_DWELL_MS,
                DEFAULT_LOST_TIMEOUT_MS,
                SignalFilter.DEFAULT_PROCESS_NOISE_Q,
                SignalFilter.DEFAULT_MEASUREMENT_NOISE_R);
    }
}
