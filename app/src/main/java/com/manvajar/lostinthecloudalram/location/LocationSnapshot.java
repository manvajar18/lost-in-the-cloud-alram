package com.manvajar.lostinthecloudalram.location;

import java.util.Locale;

/**
 * Immutable offline GPS snapshot captured when a member moves Far, goes Lost, or triggers SOS.
 * Represents <i>this phone's</i> location at the moment the sighting event was recorded.
 */
public final class LocationSnapshot {

    public final double latitude;
    public final double longitude;
    public final float accuracyMeters;
    public final long timestampWallMs;
    public final String provider;

    public LocationSnapshot(
            double latitude,
            double longitude,
            float accuracyMeters,
            long timestampWallMs,
            String provider) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracyMeters = (Float.isFinite(accuracyMeters) && accuracyMeters > 0f)
                ? accuracyMeters
                : 0f;
        this.timestampWallMs = timestampWallMs;
        this.provider = provider != null ? provider : "unknown";
    }

    /** Returns {@code true} only for finite WGS-84 coordinates within valid ranges. */
    public boolean isValid() {
        return Double.isFinite(latitude)
                && Double.isFinite(longitude)
                && latitude >= -90.0
                && latitude <= 90.0
                && longitude >= -180.0
                && longitude <= 180.0;
    }

    public String formatCoordinates() {
        if (!isValid()) {
            return "Invalid location";
        }
        if (accuracyMeters > 0f) {
            return String.format(
                    Locale.US, "%.5f, %.5f (±%.0fm)", latitude, longitude, accuracyMeters);
        }
        return String.format(Locale.US, "%.5f, %.5f", latitude, longitude);
    }

    /**
     * Offline-compatible geo: URI that opens any installed map app without our app needing
     * internet, or {@code null} if the coordinates are invalid.
     */
    public String toGeoUri() {
        if (!isValid()) {
            return null;
        }
        return String.format(
                Locale.US, "geo:%.5f,%.5f?q=%.5f,%.5f(Last+seen)",
                latitude, longitude, latitude, longitude);
    }
}
