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
        this.accuracyMeters = accuracyMeters;
        this.timestampWallMs = timestampWallMs;
        this.provider = provider != null ? provider : "unknown";
    }

    public String formatCoordinates() {
        if (accuracyMeters > 0f) {
            return String.format(
                    Locale.US, "%.5f, %.5f (±%.0fm)", latitude, longitude, accuracyMeters);
        }
        return String.format(Locale.US, "%.5f, %.5f", latitude, longitude);
    }

    /** Offline-compatible geo: URI that opens any installed map app without our app needing internet. */
    public String toGeoUri() {
        return String.format(
                Locale.US, "geo:%.5f,%.5f?q=%.5f,%.5f(Last+seen)",
                latitude, longitude, latitude, longitude);
    }
}
