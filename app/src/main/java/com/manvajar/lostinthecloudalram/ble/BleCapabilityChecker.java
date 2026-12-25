package com.manvajar.lostinthecloudalram.ble;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;

/**
 * Checks whether the current Android device supports BLE scanning and peripheral advertising.
 * Safe to call even before Bluetooth runtime permissions are granted.
 */
public final class BleCapabilityChecker {

    public static final class CapabilityReport {
        public final int androidSdkInt;
        public final String androidRelease;
        public final String deviceLabel;
        public final boolean hasBleFeature;
        public final boolean adapterAvailable;
        public final boolean bluetoothEnabled;
        public final boolean supportsMultipleAdvertising;
        public final boolean advertiserAvailable;
        public final boolean scannerAvailable;
        public final boolean locationServicesEnabled;
        public final boolean ignoringBatteryOptimizations;

        public CapabilityReport(
                int androidSdkInt,
                String androidRelease,
                String deviceLabel,
                boolean hasBleFeature,
                boolean adapterAvailable,
                boolean bluetoothEnabled,
                boolean supportsMultipleAdvertising,
                boolean advertiserAvailable,
                boolean scannerAvailable,
                boolean locationServicesEnabled,
                boolean ignoringBatteryOptimizations) {
            this.androidSdkInt = androidSdkInt;
            this.androidRelease = androidRelease;
            this.deviceLabel = deviceLabel;
            this.hasBleFeature = hasBleFeature;
            this.adapterAvailable = adapterAvailable;
            this.bluetoothEnabled = bluetoothEnabled;
            this.supportsMultipleAdvertising = supportsMultipleAdvertising;
            this.advertiserAvailable = advertiserAvailable;
            this.scannerAvailable = scannerAvailable;
            this.locationServicesEnabled = locationServicesEnabled;
            this.ignoringBatteryOptimizations = ignoringBatteryOptimizations;
        }

        public boolean canActAsFullMember() {
            return hasBleFeature
                    && adapterAvailable
                    && bluetoothEnabled
                    && advertiserAvailable
                    && scannerAvailable;
        }

        public boolean canScanOnly() {
            return hasBleFeature
                    && adapterAvailable
                    && bluetoothEnabled
                    && scannerAvailable
                    && !advertiserAvailable;
        }

        public String toDiagnosticText() {
            String role;
            if (!hasBleFeature || !adapterAvailable) {
                role = "Unsupported (no BLE hardware)";
            } else if (!bluetoothEnabled) {
                role = "Turn Bluetooth ON to verify advertiser/scanner";
            } else if (canActAsFullMember()) {
                role = "Full member (scan + advertise)";
            } else if (canScanOnly()) {
                role = "Receive-only (cannot advertise)";
            } else {
                role = "Incomplete BLE support";
            }

            return "Device: " + deviceLabel + "\n"
                    + "Android: " + androidRelease + " (API " + androidSdkInt + ")\n"
                    + "BLE feature: " + yesNo(hasBleFeature) + "\n"
                    + "Adapter: " + yesNo(adapterAvailable) + "\n"
                    + "Bluetooth ON: " + yesNo(bluetoothEnabled) + "\n"
                    + "Multi-adv supported: " + yesNo(supportsMultipleAdvertising) + "\n"
                    + "Advertiser available: " + yesNo(advertiserAvailable) + "\n"
                    + "Scanner available: " + yesNo(scannerAvailable) + "\n"
                    + "Location services ON: " + yesNo(locationServicesEnabled) + "\n"
                    + "Battery opt ignored: " + yesNo(ignoringBatteryOptimizations) + "\n"
                    + "Role check: " + role;
        }

        private static String yesNo(boolean value) {
            return value ? "YES" : "NO";
        }
    }

    private BleCapabilityChecker() {
    }

    public static CapabilityReport check(Context context) {
        Context appContext = context.getApplicationContext();
        PackageManager pm = appContext.getPackageManager();
        boolean hasBle = pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE);

        BluetoothManager manager =
                (BluetoothManager) appContext.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter adapter = manager != null ? manager.getAdapter() : null;

        boolean adapterAvailable = adapter != null;
        boolean bluetoothEnabled = false;
        boolean multiAdv = false;
        boolean advertiserAvailable = false;
        boolean scannerAvailable = false;

        if (adapter != null) {
            try {
                bluetoothEnabled = adapter.isEnabled();
                multiAdv = adapter.isMultipleAdvertisementSupported();
                advertiserAvailable = adapter.getBluetoothLeAdvertiser() != null;
                scannerAvailable = adapter.getBluetoothLeScanner() != null;
            } catch (SecurityException ignored) {
                // On API 31+, querying adapter state/scanner may require granted BT permissions.
            }
        }

        boolean locationOn = isLocationEnabled(appContext);
        boolean batteryOptIgnored = PermissionHelper.isIgnoringBatteryOptimizations(appContext);
        String deviceLabel = Build.MANUFACTURER + " " + Build.MODEL;

        return new CapabilityReport(
                Build.VERSION.SDK_INT,
                Build.VERSION.RELEASE,
                deviceLabel,
                hasBle,
                adapterAvailable,
                bluetoothEnabled,
                multiAdv,
                advertiserAvailable,
                scannerAvailable,
                locationOn,
                batteryOptIgnored);
    }

    private static boolean isLocationEnabled(Context context) {
        LocationManager locationManager =
                (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return locationManager.isLocationEnabled();
        }
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                || locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }
}
