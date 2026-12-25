package com.manvajar.lostinthecloudalram.location;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.manvajar.lostinthecloudalram.ble.PermissionHelper;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Offline-first GPS snapshot helper using Android's built-in {@link LocationManager} (zero Google
 * Play Services dependency and zero internet permission).
 *
 * <p>Uses lazy one-shot fixes only on Far/Lost/SOS events (never continuous 1 Hz GPS) and always
 * falls back gracefully to the best cached last-known location if indoors or timed out.
 */
public final class LocationSnapshotProvider {

    public interface Callback {
        void onLocation(@Nullable LocationSnapshot snapshot);
    }

    private static final long FRESH_CACHE_MAX_AGE_MS = 2L * 60L * 1000L;
    private static final long ONE_SHOT_TIMEOUT_MS = 8_000L;

    private final Context appContext;
    private final LocationManager locationManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public LocationSnapshotProvider(Context context) {
        this.appContext = context.getApplicationContext();
        this.locationManager =
                (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
    }

    @Nullable
    public LocationSnapshot getBestLastKnown() {
        Location best = findBestLastKnownLocation();
        return best != null ? toSnapshot(best) : null;
    }

    public void captureSnapshotAsync(Callback callback) {
        if (callback == null) {
            return;
        }
        if (locationManager == null || !PermissionHelper.hasLocationPermission(appContext)) {
            mainHandler.post(() -> callback.onLocation(null));
            return;
        }

        Location cached = findBestLastKnownLocation();
        long now = System.currentTimeMillis();
        if (cached != null && now - cached.getTime() <= FRESH_CACHE_MAX_AGE_MS) {
            LocationSnapshot snap = toSnapshot(cached);
            mainHandler.post(() -> callback.onLocation(snap));
            return;
        }

        String provider = chooseOneShotProvider();
        if (provider == null) {
            LocationSnapshot fallback = cached != null ? toSnapshot(cached) : null;
            mainHandler.post(() -> callback.onLocation(fallback));
            return;
        }

        AtomicBoolean completed = new AtomicBoolean(false);
        LocationSnapshot fallbackSnap = cached != null ? toSnapshot(cached) : null;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            CancellationSignal signal = new CancellationSignal();
            Runnable timeoutRunnable = () -> {
                if (completed.compareAndSet(false, true)) {
                    signal.cancel();
                    callback.onLocation(fallbackSnap);
                }
            };
            mainHandler.postDelayed(timeoutRunnable, ONE_SHOT_TIMEOUT_MS);
            try {
                locationManager.getCurrentLocation(
                        provider,
                        signal,
                        appContext.getMainExecutor(),
                        location -> {
                            mainHandler.removeCallbacks(timeoutRunnable);
                            if (completed.compareAndSet(false, true)) {
                                callback.onLocation(
                                        location != null ? toSnapshot(location) : fallbackSnap);
                            }
                        });
            } catch (SecurityException | IllegalArgumentException e) {
                mainHandler.removeCallbacks(timeoutRunnable);
                if (completed.compareAndSet(false, true)) {
                    mainHandler.post(() -> callback.onLocation(fallbackSnap));
                }
            }
        } else {
            captureLegacySingleUpdate(provider, completed, fallbackSnap, callback);
        }
    }

    @SuppressWarnings("deprecation")
    private void captureLegacySingleUpdate(
            String provider,
            AtomicBoolean completed,
            @Nullable LocationSnapshot fallbackSnap,
            Callback callback) {
        final LocationListener[] holder = new LocationListener[1];
        Runnable timeoutRunnable = () -> {
            if (completed.compareAndSet(false, true)) {
                try {
                    if (holder[0] != null) {
                        locationManager.removeUpdates(holder[0]);
                    }
                } catch (SecurityException ignored) {
                }
                callback.onLocation(fallbackSnap);
            }
        };
        holder[0] = new LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                mainHandler.removeCallbacks(timeoutRunnable);
                if (completed.compareAndSet(false, true)) {
                    callback.onLocation(location != null ? toSnapshot(location) : fallbackSnap);
                }
            }

            @Override
            public void onStatusChanged(String p, int status, Bundle extras) {
            }

            @Override
            public void onProviderEnabled(String p) {
            }

            @Override
            public void onProviderDisabled(String p) {
            }
        };
        mainHandler.postDelayed(timeoutRunnable, ONE_SHOT_TIMEOUT_MS);
        try {
            locationManager.requestSingleUpdate(provider, holder[0], Looper.getMainLooper());
        } catch (SecurityException | IllegalArgumentException e) {
            mainHandler.removeCallbacks(timeoutRunnable);
            if (completed.compareAndSet(false, true)) {
                mainHandler.post(() -> callback.onLocation(fallbackSnap));
            }
        }
    }

    @Nullable
    private String chooseOneShotProvider() {
        try {
            if (PermissionHelper.hasFineLocationPermission(appContext)
                    && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                return LocationManager.GPS_PROVIDER;
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                return LocationManager.NETWORK_PROVIDER;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return null;
    }

    @Nullable
    private Location findBestLastKnownLocation() {
        if (locationManager == null || !PermissionHelper.hasLocationPermission(appContext)) {
            return null;
        }
        String[] providers = {
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        };
        Location best = null;
        for (String provider : providers) {
            try {
                Location candidate = locationManager.getLastKnownLocation(provider);
                if (candidate == null) {
                    continue;
                }
                if (best == null || isBetter(candidate, best)) {
                    best = candidate;
                }
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
        }
        return best;
    }

    private static boolean isBetter(Location candidate, Location currentBest) {
        long timeDelta = candidate.getTime() - currentBest.getTime();
        if (timeDelta > FRESH_CACHE_MAX_AGE_MS) {
            return true;
        }
        if (timeDelta < -FRESH_CACHE_MAX_AGE_MS) {
            return false;
        }
        return candidate.getAccuracy() <= currentBest.getAccuracy();
    }

    private static LocationSnapshot toSnapshot(Location location) {
        return new LocationSnapshot(
                location.getLatitude(),
                location.getLongitude(),
                location.hasAccuracy() ? location.getAccuracy() : 0f,
                location.getTime() > 0L ? location.getTime() : System.currentTimeMillis(),
                location.getProvider());
    }
}
