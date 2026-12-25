package com.manvajar.lostinthecloudalram.ble;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Centralizes API-versioned runtime permissions across Android 8.0 (API 26) through Android 17 (API 37).
 */
public final class PermissionHelper {

    private PermissionHelper() {
    }

    public static String[] getRequiredBlePermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return new String[] {
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            };
        }
        return new String[] {
            Manifest.permission.ACCESS_FINE_LOCATION
        };
    }

    public static String[] getLocationPermissions() {
        return new String[] {
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        };
    }

    public static String[] getNotificationPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return new String[] {
                Manifest.permission.POST_NOTIFICATIONS
            };
        }
        return new String[0];
    }

    public static String[] getAllPhasePermissions() {
        Set<String> permissions = new LinkedHashSet<>();
        addAll(permissions, getRequiredBlePermissions());
        addAll(permissions, getLocationPermissions());
        addAll(permissions, getNotificationPermissions());
        return permissions.toArray(new String[0]);
    }

    public static boolean hasBlePermissions(Context context) {
        return hasAll(context, getRequiredBlePermissions());
    }

    public static boolean hasLocationPermission(Context context) {
        return isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)
                || isGranted(context, Manifest.permission.ACCESS_COARSE_LOCATION);
    }

    public static boolean hasFineLocationPermission(Context context) {
        return isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION);
    }

    public static boolean hasNotificationPermission(Context context) {
        return hasAll(context, getNotificationPermissions());
    }

    public static String[] getMissingPermissions(Context context) {
        List<String> missing = new ArrayList<>();
        for (String permission : getAllPhasePermissions()) {
            if (!isGranted(context, permission)) {
                missing.add(permission);
            }
        }
        return missing.toArray(new String[0]);
    }

    public static String buildDiagnosticText(Context context) {
        StringBuilder sb = new StringBuilder();
        for (String permission : getAllPhasePermissions()) {
            String shortName = permission.replace("android.permission.", "");
            sb.append(shortName)
                    .append(": ")
                    .append(isGranted(context, permission) ? "GRANTED" : "MISSING")
                    .append('\n');
        }
        return sb.toString().trim();
    }

    public static boolean isIgnoringBatteryOptimizations(Context context) {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm == null) {
            return false;
        }
        return pm.isIgnoringBatteryOptimizations(context.getPackageName());
    }

    public static Intent createAppSettingsIntent(Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", context.getPackageName(), null));
        return intent;
    }

    public static Intent createBatteryOptimizationSettingsIntent() {
        return new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
    }

    private static boolean hasAll(Context context, String[] permissions) {
        for (String permission : permissions) {
            if (!isGranted(context, permission)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isGranted(Context context, String permission) {
        return ContextCompat.checkSelfPermission(context, permission)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static void addAll(Set<String> target, String[] items) {
        for (String item : items) {
            target.add(item);
        }
    }
}
