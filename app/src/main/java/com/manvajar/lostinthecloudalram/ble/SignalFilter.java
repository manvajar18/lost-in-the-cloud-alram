package com.manvajar.lostinthecloudalram.ble;

/**
 * Pure-Java 1D Kalman filter for smoothing noisy BLE RSSI readings (in dBm).
 *
 * <p>Handles two common BLE traps:
 * <ul>
 *   <li>Cold start seeds directly from the first valid sample instead of 0 dBm.</li>
 *   <li>Invalid sentinels (e.g., Android's {@code 127}) and implausible values are ignored.</li>
 * </ul>
 */
public final class SignalFilter {

    public static final double DEFAULT_PROCESS_NOISE_Q = 0.125;
    public static final double DEFAULT_MEASUREMENT_NOISE_R = 4.0;

    private final double processNoiseQ;
    private final double measurementNoiseR;

    private boolean initialized;
    private double estimate;
    private double errorCovariance;

    public SignalFilter() {
        this(DEFAULT_PROCESS_NOISE_Q, DEFAULT_MEASUREMENT_NOISE_R);
    }

    public SignalFilter(double processNoiseQ, double measurementNoiseR) {
        if (processNoiseQ <= 0.0 || measurementNoiseR <= 0.0) {
            throw new IllegalArgumentException("Filter noise values must be positive");
        }
        this.processNoiseQ = processNoiseQ;
        this.measurementNoiseR = measurementNoiseR;
    }

    /**
     * Updates the filter with one raw RSSI reading in dBm and returns the smoothed estimate.
     * Invalid values are ignored without corrupting the current state.
     */
    public double update(int rawRssiDbm) {
        if (!isValidRssi(rawRssiDbm)) {
            return initialized ? estimate : Double.NaN;
        }
        double measurement = rawRssiDbm;
        if (!initialized) {
            estimate = measurement;
            errorCovariance = measurementNoiseR;
            initialized = true;
            return estimate;
        }

        // Prediction step (random-walk model)
        double predictedCovariance = errorCovariance + processNoiseQ;

        // Measurement update step
        double kalmanGain = predictedCovariance / (predictedCovariance + measurementNoiseR);
        estimate = estimate + kalmanGain * (measurement - estimate);
        errorCovariance = (1.0 - kalmanGain) * predictedCovariance;
        return estimate;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public double getEstimate() {
        return initialized ? estimate : Double.NaN;
    }

    public void reset() {
        initialized = false;
        estimate = 0.0;
        errorCovariance = 0.0;
    }

    public static boolean isValidRssi(int rssiDbm) {
        return rssiDbm != RawSightingStore.INVALID_RSSI_SENTINEL
                && rssiDbm >= RawSightingStore.MIN_VALID_RSSI_DBM
                && rssiDbm <= RawSightingStore.MAX_VALID_RSSI_DBM;
    }
}
