package com.manvajar.lostinthecloudalram.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.BleCapabilityChecker;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.ble.TrackerConfig;
import com.manvajar.lostinthecloudalram.databinding.ActivityMainBinding;
import com.manvajar.lostinthecloudalram.service.AlertManager;
import com.manvajar.lostinthecloudalram.service.TetherService;

import java.util.Locale;

/**
 * Phase 2 diagnostic launcher controlling {@link TetherService} with Kalman-smoothed RSSI,
 * NEAR/FAR/LOST states, zone presets, and local CSV field-test logging.
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "phase1_debug_prefs";
    private static final String KEY_MEMBER_ID = "selected_member_id";
    private static final String KEY_PRESET = "selected_preset";
    private static final String KEY_LOST_ALARM = "lost_alarm_enabled";
    private static final String KEY_FAR_ALERT = "far_alert_enabled";

    private ActivityMainBinding binding;
    private SharedPreferences prefs;
    private int selectedMemberId = 1;
    private String selectedPreset = "Normal";
    private boolean lostAlarmEnabled = true;
    private boolean farAlertEnabled = true;
    private boolean csvCurrentlyLogging;
    private AlertManager previewAlertManager;

    private TetherService tetherService;
    private boolean serviceBound;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> refreshDiagnostics());

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            TetherService.LocalBinder localBinder = (TetherService.LocalBinder) binder;
            tetherService = localBinder.getService();
            serviceBound = true;
            tetherService.setTrackerConfig(presetFromName(selectedPreset));
            tetherService.setLostAlarmEnabled(lostAlarmEnabled);
            tetherService.setFarAlertEnabled(farAlertEnabled);
            tetherService.setStatusListener(MainActivity.this::renderServiceSnapshot);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (tetherService != null) {
                tetherService.setStatusListener(null);
            }
            tetherService = null;
            serviceBound = false;
            renderStoppedState();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Apply system-bar insets so content never sits under the status bar on Android 15–17.
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootScroll, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return windowInsets;
        });

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        selectedMemberId = prefs.getInt(KEY_MEMBER_ID, 1);
        selectedPreset = prefs.getString(KEY_PRESET, "Normal");
        lostAlarmEnabled = prefs.getBoolean(KEY_LOST_ALARM, true);
        farAlertEnabled = prefs.getBoolean(KEY_FAR_ALERT, true);
        previewAlertManager = new AlertManager(this);

        binding.textGroupCode.setText(
                "Test group: " + PacketCodec.formatGroupCode(TetherService.TEST_GROUP_ID)
                        + "  |  ScanFilter: 56-bit group match");
        applyMemberSelectionToToggle(selectedMemberId);
        applyPresetSelectionToToggle(selectedPreset);
        binding.switchLostAlarm.setChecked(lostAlarmEnabled);
        binding.switchFarAlert.setChecked(farAlertEnabled);

        binding.switchLostAlarm.setOnCheckedChangeListener((buttonView, isChecked) -> {
            lostAlarmEnabled = isChecked;
            prefs.edit().putBoolean(KEY_LOST_ALARM, isChecked).apply();
            if (serviceBound && tetherService != null) {
                tetherService.setLostAlarmEnabled(isChecked);
            }
        });
        binding.switchFarAlert.setOnCheckedChangeListener((buttonView, isChecked) -> {
            farAlertEnabled = isChecked;
            prefs.edit().putBoolean(KEY_FAR_ALERT, isChecked).apply();
            if (serviceBound && tetherService != null) {
                tetherService.setFarAlertEnabled(isChecked);
            }
        });

        binding.btnTestAlarm.setOnClickListener(v -> triggerAlarmPreview());
        binding.btnSnoozeAlarm.setOnClickListener(v -> {
            if (serviceBound && tetherService != null) {
                tetherService.snoozeAlarm();
            }
        });
        binding.btnAckAlarm.setOnClickListener(v -> {
            if (serviceBound && tetherService != null) {
                tetherService.acknowledgeAllAlarms();
            }
        });
        binding.btnBatterySettings.setOnClickListener(
                v -> startActivity(PermissionHelper.createBatteryOptimizationSettingsIntent()));

        binding.toggleMemberId.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            selectedMemberId = memberIdForButton(checkedId);
            prefs.edit().putInt(KEY_MEMBER_ID, selectedMemberId).apply();
        });

        binding.togglePreset.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            selectedPreset = presetNameForButton(checkedId);
            prefs.edit().putString(KEY_PRESET, selectedPreset).apply();
            if (serviceBound && tetherService != null) {
                tetherService.setTrackerConfig(presetFromName(selectedPreset));
            }
        });

        binding.btnStartTracking.setOnClickListener(v -> startTracking());
        binding.btnStopTracking.setOnClickListener(v -> stopTracking());
        binding.btnCsvToggle.setOnClickListener(v -> toggleCsvLogging());
        binding.btnNoteOpen.setOnClickListener(v -> sendCsvNote("Open ground"));
        binding.btnNotePocket.setOnClickListener(v -> sendCsvNote("In pocket"));
        binding.btnNoteBag.setOnClickListener(v -> sendCsvNote("In bag"));
        binding.btnNoteCrowd.setOnClickListener(v -> sendCsvNote("Crowded room"));

        binding.btnRequestPermissions.setOnClickListener(v -> requestMissingPermissions());
        binding.btnRefresh.setOnClickListener(v -> refreshDiagnostics());
        binding.btnAppSettings.setOnClickListener(
                v -> startActivity(PermissionHelper.createAppSettingsIntent(this)));

        renderStoppedState();
        refreshDiagnostics();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Intent bindIntent = new Intent(this, TetherService.class);
        bindService(bindIntent, serviceConnection, 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDiagnostics();
    }

    @Override
    protected void onStop() {
        if (serviceBound) {
            if (tetherService != null) {
                tetherService.setStatusListener(null);
            }
            unbindService(serviceConnection);
            serviceBound = false;
            tetherService = null;
        }
        if (previewAlertManager != null) {
            previewAlertManager.stopTestAlarm();
        }
        super.onStop();
    }

    private void triggerAlarmPreview() {
        if (serviceBound && tetherService != null) {
            tetherService.triggerTestAlarm();
        } else if (previewAlertManager != null) {
            previewAlertManager.startTestAlarm();
        }
    }

    private void startTracking() {
        if (!PermissionHelper.hasBlePermissions(this)) {
            requestMissingPermissions();
            return;
        }
        if (previewAlertManager != null) {
            previewAlertManager.stopTestAlarm();
        }
        Intent startIntent = new Intent(this, TetherService.class);
        startIntent.setAction(TetherService.ACTION_START);
        startIntent.putExtra(TetherService.EXTRA_GROUP_ID, TetherService.TEST_GROUP_ID);
        startIntent.putExtra(TetherService.EXTRA_MEMBER_ID, selectedMemberId);
        ContextCompat.startForegroundService(this, startIntent);

        if (!serviceBound) {
            bindService(new Intent(this, TetherService.class), serviceConnection, 0);
        }
    }

    private void stopTracking() {
        Intent stopIntent = new Intent(this, TetherService.class);
        stopIntent.setAction(TetherService.ACTION_STOP);
        startService(stopIntent);
        renderStoppedState();
    }

    private void toggleCsvLogging() {
        if (!serviceBound || tetherService == null) {
            binding.textCsvStatus.setText("Start tracking first to record a CSV session");
            return;
        }
        tetherService.setCsvLoggingEnabled(!csvCurrentlyLogging);
    }

    private void sendCsvNote(String note) {
        if (!serviceBound || tetherService == null || !csvCurrentlyLogging) {
            binding.textCsvStatus.setText("Start CSV logging first to tag notes");
            return;
        }
        tetherService.addCsvNote(note);
    }

    private void requestMissingPermissions() {
        String[] missing = PermissionHelper.getMissingPermissions(this);
        if (missing.length > 0) {
            permissionLauncher.launch(missing);
        } else {
            refreshDiagnostics();
        }
    }

    private void refreshDiagnostics() {
        BleCapabilityChecker.CapabilityReport report = BleCapabilityChecker.check(this);
        binding.textBleReport.setText(report.toDiagnosticText());
        binding.textPermissionReport.setText(PermissionHelper.buildDiagnosticText(this));
        binding.textCodecReport.setText(runPacketSelfTest());
    }

    private void renderStoppedState() {
        csvCurrentlyLogging = false;
        binding.btnCsvToggle.setText(R.string.btn_csv_start);
        binding.textServiceStatus.setText(
                "State: Stopped\nPick a unique member number on each phone and tap Start tracking");
        binding.textLastTransition.setText("Last transition: None");
        binding.textCsvStatus.setText("CSV: Stopped (saved in app-private filesDir/debug_logs)");
        boolean batteryOk = PermissionHelper.isIgnoringBatteryOptimizations(this);
        binding.textAlarmStatus.setText(
                "Alarm: Quiet\nBattery optimization: "
                        + (batteryOk ? "Unrestricted" : "Optimized (allow unrestricted for screen-off)")
                        + "\nScan refreshes: 0 (auto every 22m)");
        binding.layoutActiveAlarmActions.setVisibility(View.GONE);
        binding.textDuplicateWarning.setVisibility(View.GONE);
        binding.textDetectedMembers.setText(R.string.empty_detected);
    }

    private void renderServiceSnapshot(TetherService.ServiceSnapshot snapshot) {
        if (snapshot.state == TetherService.State.STOPPED) {
            renderStoppedState();
            return;
        }

        String alarmLine;
        if (snapshot.alarmRinging) {
            alarmLine = "RINGING for " + snapshot.unacknowledgedLostIds;
        } else if (snapshot.alarmSnoozed) {
            alarmLine = "Snoozed (re-arms in 60s if still Lost)";
        } else {
            alarmLine = "Quiet";
        }
        binding.textAlarmStatus.setText(
                "Alarm: " + alarmLine
                        + "\nBattery optimization: "
                        + (snapshot.ignoringBatteryOptimizations
                                ? "Unrestricted"
                                : "Optimized (allow unrestricted for screen-off)")
                        + "\nScan refreshes: " + snapshot.scanRefreshCount + " (auto every 22m)");
        binding.layoutActiveAlarmActions.setVisibility(
                snapshot.alarmRinging ? View.VISIBLE : View.GONE);

        String status = "State: " + snapshot.statusMessage + "\n"
                + "Self: #" + snapshot.memberId
                + "  |  Preset: " + snapshot.presetName
                + "  |  Scan: " + (snapshot.scanning ? "ON" : "OFF")
                + "  |  Adv: " + (snapshot.advertising ? "ON" : "OFF") + "\n"
                + "Valid pkts: " + snapshot.totalValidPackets
                + "  |  Rejected RSSI: " + snapshot.rejectedRssiPackets;
        binding.textServiceStatus.setText(status);
        binding.textLastTransition.setText("Last transition: " + snapshot.lastTransitionSummary);

        csvCurrentlyLogging = snapshot.csvLogging;
        binding.btnCsvToggle.setText(csvCurrentlyLogging ? R.string.btn_csv_stop : R.string.btn_csv_start);
        if (csvCurrentlyLogging) {
            binding.textCsvStatus.setText(
                    "CSV: Recording · rows " + snapshot.csvRowCount + "\n" + snapshot.csvFilePath);
        } else if (snapshot.csvFilePath != null && !snapshot.csvFilePath.isEmpty()) {
            binding.textCsvStatus.setText(
                    "CSV: Saved · rows " + snapshot.csvRowCount + "\n" + snapshot.csvFilePath);
        } else {
            binding.textCsvStatus.setText("CSV: Stopped (saved in app-private filesDir/debug_logs)");
        }

        binding.textDuplicateWarning.setVisibility(
                snapshot.duplicateSelfIdDetected ? View.VISIBLE : View.GONE);

        if (snapshot.memberStatuses.isEmpty()) {
            binding.textDetectedMembers.setText(R.string.empty_detected);
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (MemberStatus s : snapshot.memberStatuses) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            double ageSec = s.getAgeSeconds(snapshot.nowElapsedMs);
            sb.append(String.format(
                    Locale.US,
                    "#%d  %-4s | raw %d | smooth %.1f | trend %+.1f | %.1fs ago | pkts %d%s",
                    s.getMemberId(),
                    s.getState().name(),
                    s.getRawRssiDbm(),
                    s.getFilteredRssiDbm(),
                    s.getTrendDbm(),
                    ageSec,
                    s.getPacketCount(),
                    s.isSos() ? " [SOS]" : ""));
        }
        binding.textDetectedMembers.setText(sb.toString());
    }

    private void applyMemberSelectionToToggle(int memberId) {
        int buttonId;
        switch (memberId) {
            case 2:
                buttonId = R.id.btnMember2;
                break;
            case 3:
                buttonId = R.id.btnMember3;
                break;
            case 4:
                buttonId = R.id.btnMember4;
                break;
            default:
                buttonId = R.id.btnMember1;
                break;
        }
        binding.toggleMemberId.check(buttonId);
    }

    private void applyPresetSelectionToToggle(String presetName) {
        if ("Close".equals(presetName)) {
            binding.togglePreset.check(R.id.btnPresetClose);
        } else if ("Wide".equals(presetName)) {
            binding.togglePreset.check(R.id.btnPresetWide);
        } else {
            binding.togglePreset.check(R.id.btnPresetNormal);
        }
    }

    private int memberIdForButton(int buttonId) {
        if (buttonId == R.id.btnMember2) {
            return 2;
        }
        if (buttonId == R.id.btnMember3) {
            return 3;
        }
        if (buttonId == R.id.btnMember4) {
            return 4;
        }
        return 1;
    }

    private String presetNameForButton(int buttonId) {
        if (buttonId == R.id.btnPresetClose) {
            return "Close";
        }
        if (buttonId == R.id.btnPresetWide) {
            return "Wide";
        }
        return "Normal";
    }

    private TrackerConfig presetFromName(String presetName) {
        if ("Close".equals(presetName)) {
            return TrackerConfig.close();
        }
        if ("Wide".equals(presetName)) {
            return TrackerConfig.wide();
        }
        return TrackerConfig.normal();
    }

    private String runPacketSelfTest() {
        int sampleGroup = TetherService.TEST_GROUP_ID;
        BlePacket sample = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                sampleGroup,
                selectedMemberId,
                BlePacket.FLAG_SOS,
                -59,
                42);
        byte[] encoded = PacketCodec.encode(sample);
        BlePacket decoded = PacketCodec.decode(encoded);
        boolean roundTripOk = sample.equals(decoded);
        boolean filterOk = PacketCodec.matchesFilter(
                encoded,
                PacketCodec.buildGroupFilterData(sampleGroup),
                PacketCodec.buildGroupFilterMask());

        return "Legacy AD size: " + PacketCodec.TOTAL_LEGACY_AD_BYTES
                + " / " + PacketCodec.LEGACY_AD_MAX_BYTES + " bytes\n"
                + "Payload bytes: " + encoded.length + "\n"
                + "Filter prefix: " + PacketCodec.FILTER_PREFIX_LENGTH + " bytes (56 bits)\n"
                + "Round-trip: " + (roundTripOk ? "PASS" : "FAIL") + "\n"
                + "Group filter match: " + (filterOk ? "PASS" : "FAIL");
    }
}
