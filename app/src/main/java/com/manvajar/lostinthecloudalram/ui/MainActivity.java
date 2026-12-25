package com.manvajar.lostinthecloudalram.ui;

import android.content.ComponentName;
import android.content.Context;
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

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.BleCapabilityChecker;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.ble.RawSighting;
import com.manvajar.lostinthecloudalram.databinding.ActivityMainBinding;
import com.manvajar.lostinthecloudalram.service.TetherService;

import java.util.Locale;

/**
 * Phase 1 diagnostic launcher controlling {@link TetherService} for two-phone filtered BLE
 * detection alongside the Phase 0 capability and permission checks.
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "phase1_debug_prefs";
    private static final String KEY_MEMBER_ID = "selected_member_id";

    private ActivityMainBinding binding;
    private SharedPreferences prefs;
    private int selectedMemberId = 1;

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

        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        selectedMemberId = prefs.getInt(KEY_MEMBER_ID, 1);

        binding.textGroupCode.setText(
                "Test group: " + PacketCodec.formatGroupCode(TetherService.TEST_GROUP_ID)
                        + "  |  ScanFilter: 56-bit group match");
        applyMemberSelectionToToggle(selectedMemberId);

        binding.toggleMemberId.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            selectedMemberId = memberIdForButton(checkedId);
            prefs.edit().putInt(KEY_MEMBER_ID, selectedMemberId).apply();
        });

        binding.btnStartTracking.setOnClickListener(v -> startTracking());
        binding.btnStopTracking.setOnClickListener(v -> stopTracking());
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
        super.onStop();
    }

    private void startTracking() {
        if (!PermissionHelper.hasBlePermissions(this)) {
            requestMissingPermissions();
            return;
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
        binding.textServiceStatus.setText("State: Stopped\nPick a unique member number on each phone and tap Start tracking");
        binding.textDuplicateWarning.setVisibility(View.GONE);
        binding.textDetectedMembers.setText(R.string.empty_detected);
    }

    private void renderServiceSnapshot(TetherService.ServiceSnapshot snapshot) {
        if (snapshot.state == TetherService.State.STOPPED) {
            renderStoppedState();
            return;
        }

        String status = "State: " + snapshot.statusMessage + "\n"
                + "Self: #" + snapshot.memberId
                + "  |  Scan: " + (snapshot.scanning ? "ON" : "OFF")
                + "  |  Adv: " + (snapshot.advertising ? "ON" : "OFF") + "\n"
                + "Valid pkts: " + snapshot.totalValidPackets
                + "  |  Rejected RSSI: " + snapshot.rejectedRssiPackets;
        binding.textServiceStatus.setText(status);

        binding.textDuplicateWarning.setVisibility(
                snapshot.duplicateSelfIdDetected ? View.VISIBLE : View.GONE);

        if (snapshot.sightings.isEmpty()) {
            binding.textDetectedMembers.setText(R.string.empty_detected);
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (RawSighting s : snapshot.sightings) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            double ageSec = s.getAgeSeconds(snapshot.nowElapsedMs);
            sb.append(String.format(
                    Locale.US,
                    "#%d  |  %d dBm  |  pkts %d  |  seq %d  |  %.1fs ago%s",
                    s.getMemberId(),
                    s.getLastRssiDbm(),
                    s.getPacketCount(),
                    s.getLastSequence(),
                    ageSec,
                    s.isSos() ? "  [SOS]" : ""));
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
