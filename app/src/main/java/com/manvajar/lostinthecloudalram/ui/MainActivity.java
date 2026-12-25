package com.manvajar.lostinthecloudalram.ui;

import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.manvajar.lostinthecloudalram.ble.BleCapabilityChecker;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.databinding.ActivityMainBinding;

/**
 * Phase 0 diagnostic launcher verifying BLE capability, API-versioned runtime permissions,
 * and the binary packet codec contract on real phones before starting Phase 1.
 */
public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> refreshDiagnostics());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.btnRequestPermissions.setOnClickListener(v -> requestMissingPermissions());
        binding.btnRefresh.setOnClickListener(v -> refreshDiagnostics());
        binding.btnAppSettings.setOnClickListener(
                v -> startActivity(PermissionHelper.createAppSettingsIntent(this)));

        refreshDiagnostics();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDiagnostics();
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

    private String runPacketSelfTest() {
        int sampleGroup = 0x4829AF12;
        BlePacket sample = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                sampleGroup,
                3,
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
