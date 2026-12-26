package com.manvajar.lostinthecloudalram.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.BleScanFilterFactory;
import com.manvajar.lostinthecloudalram.ble.MemberState;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ble.MemberTracker;
import com.manvajar.lostinthecloudalram.ble.MemberTransition;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.ble.RawSighting;
import com.manvajar.lostinthecloudalram.ble.RawSightingStore;
import com.manvajar.lostinthecloudalram.ble.ScanStartGuard;
import com.manvajar.lostinthecloudalram.ble.TrackerConfig;
import com.manvajar.lostinthecloudalram.data.GroupRepository;
import com.manvajar.lostinthecloudalram.location.LocationSnapshot;
import com.manvajar.lostinthecloudalram.location.LocationSnapshotProvider;
import com.manvajar.lostinthecloudalram.ui.MainActivity;
import com.manvajar.lostinthecloudalram.util.DebugLogExporter;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Foreground service that broadcasts this phone's BLE group packet and scans for the same group
 * using a hardware {@link ScanFilter} so results keep arriving with the screen off.
 *
 * <p>Phase 3 adds {@link AlarmPolicy} and {@link AlertManager} (USAGE_ALARM siren, vibration,
 * Snooze/Acknowledge, short-lived WakeLock, BT-OFF warning) plus a safe 22-minute scan refresh to
 * avoid Android's 30-minute opportunistic scan downgrade while the screen is off.
 */
public class TetherService extends Service {

    /** Hardcoded group ID for Phase 1–3 testing before QR joining arrives in Phase 4. */
    public static final int TEST_GROUP_ID = 0x4C430001;

    public static final String ACTION_START =
            "com.manvajar.lostinthecloudalram.action.START_TETHER";
    public static final String ACTION_STOP =
            "com.manvajar.lostinthecloudalram.action.STOP_TETHER";
    public static final String ACTION_SNOOZE_ALARM =
            "com.manvajar.lostinthecloudalram.action.SNOOZE_ALARM";
    public static final String ACTION_ACK_ALARM =
            "com.manvajar.lostinthecloudalram.action.ACK_ALARM";
    public static final String ACTION_ACK_SOS =
            "com.manvajar.lostinthecloudalram.action.ACK_SOS";
    public static final String EXTRA_GROUP_ID = "extra_group_id";
    public static final String EXTRA_MEMBER_ID = "extra_member_id";

    private static final String CHANNEL_STATUS_ID = "tether_status";
    private static final int NOTIFICATION_ID = 1001;
    private static final long UI_TICK_INTERVAL_MS = 1_000L;
    // Safely refreshes a continuous scan every 22 minutes (under Android's 30-min downgrade).
    private static final long SCAN_REFRESH_INTERVAL_MS = 22L * 60L * 1000L;
    // Cooldown protecting Finder mode switches against Android's 5-starts-in-30s scan limit.
    private static final long FINDER_SWITCH_COOLDOWN_MS = 10_000L;

    public enum State {
        STOPPED,
        ACTIVE_FULL,
        ACTIVE_SCAN_ONLY,
        BLUETOOTH_OFF,
        THROTTLED,
        ERROR
    }

    public static final class ServiceSnapshot {
        public final State state;
        public final String statusMessage;
        public final int groupId;
        public final int memberId;
        public final boolean scanning;
        public final boolean advertising;
        public final boolean duplicateSelfIdDetected;
        public final long totalValidPackets;
        public final long rejectedRssiPackets;
        public final long nowElapsedMs;
        public final String presetName;
        public final boolean csvLogging;
        public final String csvFilePath;
        public final long csvRowCount;
        public final String lastTransitionSummary;
        public final boolean alarmRinging;
        public final boolean alarmSnoozed;
        public final boolean sosBroadcasting;
        public final boolean sosRinging;
        public final boolean finderLowLatencyActive;
        public final boolean farAlertEnabled;
        public final boolean lostAlarmEnabled;
        public final int scanRefreshCount;
        public final boolean ignoringBatteryOptimizations;
        public final String lastSavedGpsSummary;
        public final List<Integer> unacknowledgedLostIds;
        public final List<Integer> activeSosIds;
        public final Map<Integer, String> memberLabels;
        public final List<RawSighting> sightings;
        public final List<MemberStatus> memberStatuses;

        public ServiceSnapshot(
                State state,
                String statusMessage,
                int groupId,
                int memberId,
                boolean scanning,
                boolean advertising,
                boolean duplicateSelfIdDetected,
                long totalValidPackets,
                long rejectedRssiPackets,
                long nowElapsedMs,
                String presetName,
                boolean csvLogging,
                String csvFilePath,
                long csvRowCount,
                String lastTransitionSummary,
                boolean alarmRinging,
                boolean alarmSnoozed,
                boolean sosBroadcasting,
                boolean sosRinging,
                boolean finderLowLatencyActive,
                boolean farAlertEnabled,
                boolean lostAlarmEnabled,
                int scanRefreshCount,
                boolean ignoringBatteryOptimizations,
                String lastSavedGpsSummary,
                List<Integer> unacknowledgedLostIds,
                List<Integer> activeSosIds,
                Map<Integer, String> memberLabels,
                List<RawSighting> sightings,
                List<MemberStatus> memberStatuses) {
            this.state = state;
            this.statusMessage = statusMessage;
            this.groupId = groupId;
            this.memberId = memberId;
            this.scanning = scanning;
            this.advertising = advertising;
            this.duplicateSelfIdDetected = duplicateSelfIdDetected;
            this.totalValidPackets = totalValidPackets;
            this.rejectedRssiPackets = rejectedRssiPackets;
            this.nowElapsedMs = nowElapsedMs;
            this.presetName = presetName;
            this.csvLogging = csvLogging;
            this.csvFilePath = csvFilePath;
            this.csvRowCount = csvRowCount;
            this.lastTransitionSummary = lastTransitionSummary;
            this.alarmRinging = alarmRinging;
            this.alarmSnoozed = alarmSnoozed;
            this.sosBroadcasting = sosBroadcasting;
            this.sosRinging = sosRinging;
            this.finderLowLatencyActive = finderLowLatencyActive;
            this.farAlertEnabled = farAlertEnabled;
            this.lostAlarmEnabled = lostAlarmEnabled;
            this.scanRefreshCount = scanRefreshCount;
            this.ignoringBatteryOptimizations = ignoringBatteryOptimizations;
            this.lastSavedGpsSummary = lastSavedGpsSummary;
            this.unacknowledgedLostIds = unacknowledgedLostIds;
            this.activeSosIds = activeSosIds;
            this.memberLabels = memberLabels;
            this.sightings = sightings;
            this.memberStatuses = memberStatuses;
        }
    }

    public interface StatusListener {
        void onSnapshot(ServiceSnapshot snapshot);
    }

    public final class LocalBinder extends Binder {
        public TetherService getService() {
            return TetherService.this;
        }
    }

    // Process-wide so Android's 5-starts-in-30s scan limit is enforced even across Stop -> Start.
    private static final ScanStartGuard SCAN_START_GUARD = new ScanStartGuard();

    private final IBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final RawSightingStore sightingStore = new RawSightingStore();
    private final MemberTracker memberTracker = new MemberTracker(TrackerConfig.normal());
    private final AlarmPolicy alarmPolicy = new AlarmPolicy();
    private final SosPolicy sosPolicy = new SosPolicy();
    private AlertManager alertManager;
    private GroupRepository groupRepository;
    private LocationSnapshotProvider locationProvider;
    private DebugLogExporter debugLogExporter;
    private volatile Map<Integer, String> memberLabels = new HashMap<>();

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner scanner;
    private BluetoothLeAdvertiser advertiser;
    private boolean receiverRegistered;

    private boolean trackingRequested;
    private boolean scanning;
    private boolean advertising;
    private boolean advertiseRequested;
    private boolean sosSendAllowed;
    private boolean selfSosActive;
    private boolean finderModeDesired;
    private boolean finderLowLatencyActive;
    private long lastModeSwitchElapsedMs;
    private final Runnable applyFinderModeRunnable = this::applyDesiredScanModeNow;
    private int activeGroupId = TEST_GROUP_ID;
    private int activeMemberId = 1;
    private int sequence;
    private State state = State.STOPPED;
    private String statusMessage = "Stopped";
    private String lastTransitionSummary = "None yet";
    private String lastSavedGpsSummary = "No GPS fix saved yet";
    private long lastNotificationUpdateMs;
    private long lastScanRefreshElapsedMs;
    private int scanRefreshCount;

    @Nullable
    private StatusListener listener;

    private final Runnable trackerTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!trackingRequested) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            boolean changed = false;
            List<MemberTransition> transitions = memberTracker.tick(now);
            if (!transitions.isEmpty()) {
                for (MemberTransition transition : transitions) {
                    onMemberTransition(transition, now);
                }
                changed = true;
            }
            AlarmPolicy.Action snoozeAction = alarmPolicy.tick(now);
            if (snoozeAction != AlarmPolicy.Action.NONE) {
                applyAlarmAction(snoozeAction, null);
                changed = true;
            }
            maybeRefreshScanFor30MinLimit(now);
            if (changed) {
                updateNotificationNow();
            }
            if (listener != null) {
                dispatchSnapshot();
            }
            mainHandler.postDelayed(this, UI_TICK_INTERVAL_MS);
        }
    };

    private final BroadcastReceiver bluetoothStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                return;
            }
            int btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (btState == BluetoothAdapter.STATE_TURNING_OFF
                    || btState == BluetoothAdapter.STATE_OFF) {
                onBluetoothTurnedOff();
            } else if (btState == BluetoothAdapter.STATE_ON && trackingRequested) {
                startBleSession();
            }
        }
    };

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            handleScanResult(result);
        }

        @Override
        public void onBatchScanResults(List<ScanResult> results) {
            for (ScanResult result : results) {
                handleScanResult(result);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            setState(State.ERROR, "Scan failed: " + describeScanError(errorCode));
        }
    };

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override
        public void onStartSuccess(AdvertiseSettings settingsInEffect) {
            if (!trackingRequested || !advertiseRequested) {
                try {
                    if (advertiser != null) {
                        advertiser.stopAdvertising(this);
                    }
                } catch (SecurityException | IllegalStateException ignored) {
                }
                advertising = false;
                advertiseRequested = false;
                return;
            }
            advertising = true;
            if (scanning) {
                setState(State.ACTIVE_FULL, "Scanning and advertising");
            }
        }

        @Override
        public void onStartFailure(int errorCode) {
            advertising = false;
            advertiseRequested = false;
            if (scanning) {
                setState(
                        State.ACTIVE_SCAN_ONLY,
                        "Scan-only (advertise failed: " + describeAdvertiseError(errorCode) + ")");
            } else {
                setState(State.ERROR, "Advertise failed: " + describeAdvertiseError(errorCode));
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createStatusChannel();
        alertManager = new AlertManager(this);
        groupRepository = GroupRepository.getInstance(this);
        locationProvider = new LocationSnapshotProvider(this);
        debugLogExporter = new DebugLogExporter(this);
        BluetoothManager manager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        bluetoothAdapter = manager != null ? manager.getAdapter() : null;
        registerReceiver(
                bluetoothStateReceiver,
                new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
        receiverRegistered = true;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            stopTrackingAndSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_SNOOZE_ALARM.equals(action)) {
            snoozeAlarm();
            return START_NOT_STICKY;
        }
        if (ACTION_ACK_ALARM.equals(action)) {
            acknowledgeAllAlarms();
            return START_NOT_STICKY;
        }
        if (ACTION_ACK_SOS.equals(action)) {
            acknowledgeSos();
            return START_NOT_STICKY;
        }

        int groupId = intent != null
                ? intent.getIntExtra(EXTRA_GROUP_ID, TEST_GROUP_ID)
                : TEST_GROUP_ID;
        if (groupId == 0) {
            groupId = TEST_GROUP_ID;
        }
        int memberId = intent != null
                ? intent.getIntExtra(EXTRA_MEMBER_ID, 1)
                : 1;
        memberId = Math.max(PacketCodec.MIN_MEMBER_ID, Math.min(PacketCodec.MAX_MEMBER_ID, memberId));

        if (!PermissionHelper.hasBlePermissions(this)) {
            setState(State.ERROR, "Missing Bluetooth permissions");
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!enterForegroundSafely()) {
            setState(State.ERROR, "Could not start foreground service");
            stopSelf();
            return START_NOT_STICKY;
        }

        boolean sessionChanged = !trackingRequested
                || groupId != activeGroupId
                || memberId != activeMemberId;
        activeGroupId = groupId;
        activeMemberId = memberId;
        trackingRequested = true;

        if (sessionChanged) {
            stopBleOperationsOnly();
            sightingStore.reset(activeGroupId, activeMemberId);
            memberTracker.reset();
            alarmPolicy.reset();
            sosPolicy.reset();
            selfSosActive = false;
            if (alertManager != null) {
                alertManager.clearAll();
            }
            lastTransitionSummary = "None yet";
            scanRefreshCount = 0;
            refreshMemberLabels();
            startBleSession();
            startTrackerTick();
        } else if (!scanning && isBluetoothOn()) {
            startBleSession();
        } else {
            dispatchSnapshot();
        }

        return START_NOT_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(trackerTickRunnable);
        mainHandler.removeCallbacks(applyFinderModeRunnable);
        stopBleOperationsOnly();
        trackingRequested = false;
        if (alertManager != null) {
            alertManager.clearAll();
        }
        if (debugLogExporter != null) {
            debugLogExporter.shutdown();
        }
        if (receiverRegistered) {
            try {
                unregisterReceiver(bluetoothStateReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            receiverRegistered = false;
        }
        super.onDestroy();
    }

    public void setStatusListener(@Nullable StatusListener listener) {
        this.listener = listener;
        if (listener != null) {
            dispatchSnapshot();
        }
    }

    public void setTrackerConfig(TrackerConfig config) {
        memberTracker.updateConfig(config);
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote(
                    "Preset changed to " + config.presetName,
                    SystemClock.elapsedRealtime());
        }
        dispatchSnapshot();
    }

    public void setFarAlertEnabled(boolean enabled) {
        alarmPolicy.setFarAlertEnabled(enabled);
        dispatchSnapshot();
    }

    public void setLostAlarmEnabled(boolean enabled) {
        alarmPolicy.setLostAlarmEnabled(enabled);
        if (!enabled && alertManager != null) {
            alertManager.silenceLostAlarm();
        }
        dispatchSnapshot();
    }

    public void snoozeAlarm() {
        alarmPolicy.snoozeAll(SystemClock.elapsedRealtime());
        if (alertManager != null) {
            alertManager.silenceLostAlarm();
        }
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote("Alarm snoozed 60s", SystemClock.elapsedRealtime());
        }
        dispatchSnapshot();
    }

    public void acknowledgeAllAlarms() {
        alarmPolicy.acknowledgeAll();
        if (alertManager != null) {
            alertManager.silenceLostAlarm();
        }
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote("Alarm acknowledged", SystemClock.elapsedRealtime());
        }
        dispatchSnapshot();
    }

    public void setSosSendAllowed(boolean allowed) {
        this.sosSendAllowed = allowed;
        if (!allowed && selfSosActive) {
            setSelfSosActive(false);
        }
    }

    public void setSelfSosActive(boolean active) {
        if (active && !sosSendAllowed) {
            return;
        }
        if (selfSosActive == active) {
            return;
        }
        selfSosActive = active;
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote(
                    active ? "Self SOS ON (LOW_LATENCY broadcast)" : "Self SOS cancelled",
                    SystemClock.elapsedRealtime());
        }
        if (active && locationProvider != null && groupRepository != null) {
            int g = activeGroupId;
            int m = activeMemberId;
            long wallNow = System.currentTimeMillis();
            locationProvider.captureSnapshotAsync(loc -> {
                if (loc != null) {
                    lastSavedGpsSummary = "Self SOS · " + loc.formatCoordinates();
                }
                groupRepository.recordEventWithLocation(
                        g, m, "SOS", "NORMAL", "SOS_SENT", 0, 0.0, wallNow, loc);
                dispatchSnapshot();
            });
        }
        if (trackingRequested && isBluetoothOn()) {
            restartAdvertisingOnly();
        }
        updateNotificationNow();
        dispatchSnapshot();
    }

    public void acknowledgeSos() {
        sosPolicy.acknowledgeAll();
        if (alertManager != null) {
            alertManager.silenceSosAlarm();
        }
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote("Remote SOS acknowledged", SystemClock.elapsedRealtime());
        }
        dispatchSnapshot();
    }

    public void triggerTestAlarm() {
        if (alertManager != null) {
            alertManager.startTestAlarm();
        }
    }

    public void stopTestAlarm() {
        if (alertManager != null) {
            alertManager.stopTestAlarm();
        }
    }

    public void setCsvLoggingEnabled(boolean enabled) {
        if (debugLogExporter == null) {
            return;
        }
        if (enabled) {
            debugLogExporter.startSession(activeGroupId, activeMemberId);
            debugLogExporter.logNote(
                    "Session started (" + memberTracker.getConfig().presetName + ")",
                    SystemClock.elapsedRealtime());
        } else {
            debugLogExporter.stopSession();
        }
        dispatchSnapshot();
    }

    public void addCsvNote(String note) {
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote(note, SystemClock.elapsedRealtime());
            dispatchSnapshot();
        }
    }

    public void refreshMemberLabels() {
        if (groupRepository == null) {
            return;
        }
        int g = activeGroupId;
        groupRepository.getMemberLabelsMap(g, map -> {
            if (g == activeGroupId && map != null) {
                memberLabels = map;
                dispatchSnapshot();
            }
        });
    }

    public void setFinderModeEnabled(boolean enabled) {
        if (finderModeDesired == enabled) {
            return;
        }
        finderModeDesired = enabled;
        applyDesiredScanModeNow();
    }

    private void applyDesiredScanModeNow() {
        mainHandler.removeCallbacks(applyFinderModeRunnable);
        if (!trackingRequested || !scanning || !isBluetoothOn()) {
            return;
        }
        if (finderLowLatencyActive == finderModeDesired) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        long elapsed = now - lastModeSwitchElapsedMs;
        if (lastModeSwitchElapsedMs > 0L && elapsed < FINDER_SWITCH_COOLDOWN_MS) {
            mainHandler.postDelayed(applyFinderModeRunnable, FINDER_SWITCH_COOLDOWN_MS - elapsed);
            return;
        }
        if (!SCAN_START_GUARD.canStart(now)) {
            long waitMs = Math.max(2_000L, SCAN_START_GUARD.remainingCooldownMs(now));
            mainHandler.postDelayed(applyFinderModeRunnable, waitMs);
            return;
        }
        if (scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        scanning = false;
        finderLowLatencyActive = finderModeDesired;
        lastModeSwitchElapsedMs = now;
        startScanning(now);
    }

    public Set<Integer> getSeenRemoteMemberIds() {
        Set<Integer> ids = new HashSet<>();
        for (RawSighting s : sightingStore.getSnapshotSorted()) {
            ids.add(s.getMemberId());
        }
        return ids;
    }

    public ServiceSnapshot getCurrentSnapshot() {
        long now = SystemClock.elapsedRealtime();
        boolean csvLogging = debugLogExporter != null && debugLogExporter.isLogging();
        String csvPath = debugLogExporter != null ? debugLogExporter.getActiveFilePath() : "";
        long csvRows = debugLogExporter != null ? debugLogExporter.getLoggedRowCount() : 0L;
        boolean ringing = alertManager != null && alertManager.isRinging();
        boolean sosRinging = alertManager != null && alertManager.isSosRinging();
        return new ServiceSnapshot(
                state,
                statusMessage,
                activeGroupId,
                activeMemberId,
                scanning,
                advertising,
                sightingStore.isDuplicateSelfIdDetected(),
                sightingStore.getTotalValidPackets(),
                sightingStore.getRejectedRssiPackets(),
                now,
                memberTracker.getConfig().presetName,
                csvLogging,
                csvPath,
                csvRows,
                lastTransitionSummary,
                ringing,
                alarmPolicy.hasActiveSnooze(),
                selfSosActive,
                sosRinging,
                finderLowLatencyActive,
                alarmPolicy.isFarAlertEnabled(),
                alarmPolicy.isLostAlarmEnabled(),
                scanRefreshCount,
                PermissionHelper.isIgnoringBatteryOptimizations(this),
                lastSavedGpsSummary,
                alarmPolicy.getUnacknowledgedLostIdsSorted(),
                sosPolicy.getActiveSosIdsSorted(),
                new HashMap<>(memberLabels),
                sightingStore.getSnapshotSorted(),
                memberTracker.getSnapshotsSorted(now));
    }

    private boolean enterForegroundSafely() {
        Notification notification = buildNotification("Starting BLE tracking");
        int baseType = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            baseType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
        }
        int desiredType = baseType;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && PermissionHelper.hasLocationPermission(this)) {
            desiredType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
        }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, desiredType);
            return true;
        } catch (SecurityException e) {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, baseType);
                return true;
            } catch (SecurityException ignored) {
                return false;
            }
        }
    }

    private void startBleSession() {
        if (bluetoothAdapter == null) {
            setState(State.ERROR, "Bluetooth adapter unavailable");
            return;
        }
        if (!isBluetoothOn()) {
            onBluetoothTurnedOff();
            return;
        }
        if (!PermissionHelper.hasBlePermissions(this)) {
            setState(State.ERROR, "Missing Bluetooth permissions");
            return;
        }
        if (alertManager != null) {
            alertManager.clearBluetoothOffWarning();
        }

        long now = SystemClock.elapsedRealtime();
        if (!scanning) {
            long waitMs = SCAN_START_GUARD.remainingCooldownMs(now);
            if (waitMs > 0L) {
                long waitSec = (waitMs + 999L) / 1000L;
                setState(State.THROTTLED, "Wait " + waitSec + "s before restarting BLE scan");
                return;
            }
        }

        startScanning(now);
        startAdvertising();
    }

    private void startScanning(long nowElapsedMs) {
        if (scanning) {
            return;
        }
        try {
            scanner = bluetoothAdapter.getBluetoothLeScanner();
            if (scanner == null) {
                setState(State.ERROR, "BLE scanner unavailable");
                return;
            }
            List<ScanFilter> filters = Collections.singletonList(
                    BleScanFilterFactory.forGroup(activeGroupId));
            int scanMode = finderLowLatencyActive
                    ? ScanSettings.SCAN_MODE_LOW_LATENCY
                    : ScanSettings.SCAN_MODE_BALANCED;
            ScanSettings settings = new ScanSettings.Builder()
                    .setScanMode(scanMode)
                    .setReportDelay(0L)
                    .build();
            SCAN_START_GUARD.recordStart(nowElapsedMs);
            scanner.startScan(filters, settings, scanCallback);
            scanning = true;
            lastScanRefreshElapsedMs = nowElapsedMs;
            setState(
                    advertising ? State.ACTIVE_FULL : State.ACTIVE_SCAN_ONLY,
                    advertising ? "Scanning and advertising" : "Scanning (starting broadcast)");
        } catch (SecurityException e) {
            scanning = false;
            setState(State.ERROR, "Scan blocked: permission denied");
        } catch (IllegalStateException e) {
            scanning = false;
            setState(State.ERROR, "Scan failed: Bluetooth not ready");
        }
    }

    private void startAdvertising() {
        if (advertising || advertiseRequested) {
            return;
        }
        try {
            advertiser = bluetoothAdapter.getBluetoothLeAdvertiser();
            if (advertiser == null) {
                if (scanning) {
                    setState(State.ACTIVE_SCAN_ONLY, "Receive-only (device cannot advertise)");
                }
                return;
            }
            sequence = (sequence + 1) & 0xFF;
            int flags = selfSosActive ? BlePacket.FLAG_SOS : 0;
            BlePacket packet = new BlePacket(
                    PacketCodec.PROTOCOL_VERSION,
                    activeGroupId,
                    activeMemberId,
                    flags,
                    0,
                    sequence);
            byte[] payload = PacketCodec.encode(packet);

            int advMode = selfSosActive
                    ? AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY
                    : AdvertiseSettings.ADVERTISE_MODE_BALANCED;
            AdvertiseSettings settings = new AdvertiseSettings.Builder()
                    .setAdvertiseMode(advMode)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                    .setConnectable(false)
                    .setTimeout(0)
                    .build();

            AdvertiseData data = new AdvertiseData.Builder()
                    .setIncludeDeviceName(false)
                    .setIncludeTxPowerLevel(false)
                    .addManufacturerData(PacketCodec.DEV_COMPANY_ID, payload)
                    .build();

            advertiseRequested = true;
            advertiser.startAdvertising(settings, data, advertiseCallback);
        } catch (SecurityException e) {
            advertising = false;
            advertiseRequested = false;
            if (scanning) {
                setState(State.ACTIVE_SCAN_ONLY, "Scan-only (advertise permission denied)");
            }
        } catch (IllegalStateException e) {
            advertising = false;
            advertiseRequested = false;
            if (scanning) {
                setState(State.ACTIVE_SCAN_ONLY, "Scan-only (advertiser not ready)");
            }
        }
    }

    private void onBluetoothTurnedOff() {
        scanning = false;
        advertising = false;
        advertiseRequested = false;
        scanner = null;
        advertiser = null;
        if (trackingRequested && alertManager != null) {
            alertManager.triggerBluetoothOffWarning();
        }
        setState(State.BLUETOOTH_OFF, "Bluetooth is OFF — tracking paused");
    }

    private void maybeRefreshScanFor30MinLimit(long nowElapsedMs) {
        if (!scanning || !isBluetoothOn()) {
            return;
        }
        if (nowElapsedMs - lastScanRefreshElapsedMs < SCAN_REFRESH_INTERVAL_MS) {
            return;
        }
        if (!SCAN_START_GUARD.canStart(nowElapsedMs)) {
            return;
        }
        if (scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        scanning = false;
        scanRefreshCount++;
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logNote("Safe 22-min scan refresh #" + scanRefreshCount, nowElapsedMs);
        }
        startScanning(nowElapsedMs);
    }

    private void stopBleOperationsOnly() {
        if (scanner != null && scanning) {
            try {
                scanner.stopScan(scanCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        scanning = false;

        if (advertiser != null && (advertising || advertiseRequested)) {
            try {
                advertiser.stopAdvertising(advertiseCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        advertising = false;
        advertiseRequested = false;
    }

    private void restartAdvertisingOnly() {
        if (advertiser != null && (advertising || advertiseRequested)) {
            try {
                advertiser.stopAdvertising(advertiseCallback);
            } catch (SecurityException | IllegalStateException ignored) {
            }
        }
        advertising = false;
        advertiseRequested = false;
        startAdvertising();
    }

    private void stopTrackingAndSelf() {
        trackingRequested = false;
        selfSosActive = false;
        finderModeDesired = false;
        finderLowLatencyActive = false;
        mainHandler.removeCallbacks(trackerTickRunnable);
        mainHandler.removeCallbacks(applyFinderModeRunnable);
        stopBleOperationsOnly();
        alarmPolicy.reset();
        sosPolicy.reset();
        if (alertManager != null) {
            alertManager.clearAll();
        }
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.stopSession();
        }
        setState(State.STOPPED, "Stopped");
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void handleScanResult(ScanResult result) {
        if (result == null) {
            return;
        }
        ScanRecord record = result.getScanRecord();
        if (record == null) {
            return;
        }
        byte[] payload = record.getManufacturerSpecificData(PacketCodec.DEV_COMPANY_ID);
        BlePacket packet = PacketCodec.decode(payload);
        if (packet == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        int rawRssi = result.getRssi();
        boolean updated = sightingStore.recordPacket(packet, rawRssi, now);
        if (updated) {
            MemberTransition transition = memberTracker.recordPacket(packet, rawRssi, now);
            if (transition != null) {
                onMemberTransition(transition, now);
            }
            SosPolicy.Action sosAction = sosPolicy.onPacket(packet.getMemberId(), packet.isSos());
            if (sosAction != SosPolicy.Action.NONE) {
                handleSosAction(sosAction, packet, rawRssi, now);
            }
            if (debugLogExporter != null && debugLogExporter.isLogging()) {
                MemberStatus status = memberTracker.getMemberStatus(packet.getMemberId(), now);
                debugLogExporter.logPacket(status, now);
            }
            maybeRefreshNotification(now);
            dispatchSnapshot();
        } else if (sightingStore.isDuplicateSelfIdDetected()) {
            dispatchSnapshot();
        }
    }

    private void handleSosAction(
            SosPolicy.Action sosAction,
            BlePacket packet,
            int rawRssi,
            long nowElapsedMs) {
        if (sosAction == SosPolicy.Action.SOS_START_OR_UPDATE && alertManager != null) {
            String summary = formatMemberListNames(sosPolicy.getUnacknowledgedSosIdsSorted());
            alertManager.startOrUpdateSosAlarm(summary);
            if (packet.isSos()) {
                String tag = formatMemberTag(packet.getMemberId());
                if (debugLogExporter != null && debugLogExporter.isLogging()) {
                    debugLogExporter.logNote("SOS received from " + tag, nowElapsedMs);
                }
                if (locationProvider != null && groupRepository != null) {
                    int g = activeGroupId;
                    long wallNow = System.currentTimeMillis();
                    MemberStatus st = memberTracker.getMemberStatus(packet.getMemberId(), nowElapsedMs);
                    double filtered = st != null ? st.getFilteredRssiDbm() : rawRssi;
                    locationProvider.captureSnapshotAsync(loc -> {
                        if (loc != null) {
                            lastSavedGpsSummary = "SOS " + tag + " · " + loc.formatCoordinates();
                        }
                        groupRepository.recordEventWithLocation(
                                g, packet.getMemberId(), "SOS", "ACTIVE", "SOS",
                                rawRssi, filtered, wallNow, loc);
                        dispatchSnapshot();
                    });
                }
            }
        } else if (sosAction == SosPolicy.Action.SOS_CLEAR && alertManager != null) {
            alertManager.silenceSosAlarm();
            if (debugLogExporter != null && debugLogExporter.isLogging()) {
                debugLogExporter.logNote("SOS cleared", nowElapsedMs);
            }
        }
    }

    private void onMemberTransition(MemberTransition transition, long nowElapsedMs) {
        String label = formatMemberTag(transition.getMemberId());
        lastTransitionSummary = String.format(
                Locale.US,
                "%s %s -> %s (%.1f dBm)",
                label,
                transition.getPreviousState().name(),
                transition.getNewState().name(),
                transition.getFilteredRssiDbm());
        if (groupRepository != null) {
            long wallNow = System.currentTimeMillis();
            int g = activeGroupId;
            boolean needsGps = transition.getNewState() == MemberState.FAR
                    || transition.getNewState() == MemberState.LOST;
            if (needsGps && locationProvider != null) {
                locationProvider.captureSnapshotAsync(loc -> {
                    if (loc != null) {
                        lastSavedGpsSummary = label + " " + transition.getNewState().name()
                                + " · " + loc.formatCoordinates();
                    }
                    groupRepository.recordTransition(g, transition, wallNow, loc);
                    dispatchSnapshot();
                });
            } else {
                LocationSnapshot cached = locationProvider != null
                        ? locationProvider.getBestLastKnown()
                        : null;
                groupRepository.recordTransition(g, transition, wallNow, cached);
            }
        }
        if (debugLogExporter != null && debugLogExporter.isLogging()) {
            debugLogExporter.logTransition(transition);
        }
        AlarmPolicy.Action action = alarmPolicy.onTransition(transition, nowElapsedMs);
        applyAlarmAction(action, transition.getMemberId());
    }

    private String formatMemberListNames(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return "group member";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(formatMemberTag(ids.get(i)));
        }
        return sb.toString();
    }

    private String formatMemberTag(int memberId) {
        String custom = memberLabels.get(memberId);
        if (custom != null && !custom.isEmpty() && !custom.startsWith("Member #")) {
            return custom + " (#" + memberId + ")";
        }
        return "#" + memberId;
    }

    private void applyAlarmAction(AlarmPolicy.Action action, @Nullable Integer memberId) {
        if (alertManager == null) {
            return;
        }
        if (action == AlarmPolicy.Action.LOST_START_OR_UPDATE) {
            alertManager.startOrUpdateLostAlarm(alarmPolicy.getUnacknowledgedLostIdsSorted());
        } else if (action == AlarmPolicy.Action.LOST_CLEAR) {
            alertManager.silenceLostAlarm();
        } else if (action == AlarmPolicy.Action.FAR_GENTLE && memberId != null) {
            alertManager.triggerFarAlert(memberId);
        }
    }

    private boolean isBluetoothOn() {
        if (bluetoothAdapter == null) {
            return false;
        }
        try {
            return bluetoothAdapter.isEnabled();
        } catch (SecurityException e) {
            return false;
        }
    }

    private void setState(State newState, String message) {
        this.state = newState;
        this.statusMessage = message;
        updateNotificationNow();
        dispatchSnapshot();
    }

    private void dispatchSnapshot() {
        StatusListener target = listener;
        if (target == null) {
            return;
        }
        ServiceSnapshot snapshot = getCurrentSnapshot();
        mainHandler.post(() -> {
            if (listener == target) {
                target.onSnapshot(snapshot);
            }
        });
    }

    private void startTrackerTick() {
        mainHandler.removeCallbacks(trackerTickRunnable);
        if (trackingRequested) {
            mainHandler.postDelayed(trackerTickRunnable, UI_TICK_INTERVAL_MS);
        }
    }

    private void maybeRefreshNotification(long nowElapsedMs) {
        if (nowElapsedMs - lastNotificationUpdateMs >= 3_000L) {
            updateNotificationNow();
        }
    }

    private void updateNotificationNow() {
        if (!trackingRequested) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        lastNotificationUpdateMs = now;
        List<MemberStatus> statuses = memberTracker.getSnapshotsSorted(now);
        int near = 0;
        int far = 0;
        int lost = 0;
        for (MemberStatus s : statuses) {
            if (s.getState() == MemberState.NEAR) {
                near++;
            } else if (s.getState() == MemberState.FAR) {
                far++;
            } else {
                lost++;
            }
        }
        String text = statusMessage
                + " · " + PacketCodec.formatGroupCode(activeGroupId)
                + " · #" + activeMemberId
                + " · " + near + " near / " + far + " far / " + lost + " lost";
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPending = PendingIntent.getActivity(
                this,
                0,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, TetherService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this,
                1,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_STATUS_ID)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(text)
                .setContentIntent(contentPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, getString(R.string.btn_stop_tracking), stopPending)
                .build();
    }

    private void createStatusChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_STATUS_ID,
                getString(R.string.channel_status_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.channel_status_desc));
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private static String describeScanError(int errorCode) {
        switch (errorCode) {
            case ScanCallback.SCAN_FAILED_ALREADY_STARTED:
                return "already started";
            case ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED:
                return "app registration failed";
            case ScanCallback.SCAN_FAILED_INTERNAL_ERROR:
                return "internal error";
            case ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED:
                return "feature unsupported";
            default:
                return "code " + errorCode;
        }
    }

    private static String describeAdvertiseError(int errorCode) {
        switch (errorCode) {
            case AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE:
                return "data too large";
            case AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS:
                return "too many advertisers";
            case AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED:
                return "already started";
            case AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR:
                return "internal error";
            case AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED:
                return "unsupported";
            default:
                return "code " + errorCode;
        }
    }
}
