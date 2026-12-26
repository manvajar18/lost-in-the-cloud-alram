package com.manvajar.lostinthecloudalram.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.fragment.app.Fragment;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.BleCapabilityChecker;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.ble.TrackerConfig;
import com.manvajar.lostinthecloudalram.databinding.FragmentSettingsBinding;
import com.manvajar.lostinthecloudalram.service.TetherService;

/**
 * Alarm Settings, sensitivity presets, background survival checks, field-test CSV logger, and
 * collapsible hardware/protocol diagnostics.
 */
public class SettingsFragment extends Fragment implements TetherHost.SnapshotObserver {

    private FragmentSettingsBinding binding;
    private TetherHost host;
    private boolean csvLogging;
    private boolean suppressSosSwitchCallback;
    private int lastScanRefreshes;
    private int footerTapCount;
    private long lastFooterTapMs;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        host = (TetherHost) context;
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        binding = FragmentSettingsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        applyPreset(host.getSelectedPresetName());
        binding.togglePreset.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            if (checkedId == R.id.btnPresetClose) {
                host.setSelectedPreset("Close", TrackerConfig.close());
            } else if (checkedId == R.id.btnPresetWide) {
                host.setSelectedPreset("Wide", TrackerConfig.wide());
            } else {
                host.setSelectedPreset("Normal", TrackerConfig.normal());
            }
        });

        binding.switchLostAlarm.setChecked(host.isLostAlarmEnabled());
        binding.switchFarAlert.setChecked(host.isFarAlertEnabled());
        binding.switchSosSend.setChecked(host.isSosSendEnabled());
        binding.switchLostAlarm.setOnCheckedChangeListener((b, checked) -> host.setLostAlarmEnabled(checked));
        binding.switchFarAlert.setOnCheckedChangeListener((b, checked) -> host.setFarAlertEnabled(checked));
        binding.switchSosSend.setOnCheckedChangeListener((b, checked) -> {
            if (suppressSosSwitchCallback) {
                return;
            }
            if (!checked) {
                host.setSosSendEnabled(false);
                return;
            }
            // Keep the switch visually OFF until the user explicitly confirms in the dialog.
            setSosSwitchChecked(false);
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.sos_enable_dialog_title)
                    .setMessage(R.string.sos_enable_dialog_body)
                    .setPositiveButton(R.string.btn_turn_on_sos, (d, w) -> {
                        host.setSosSendEnabled(true);
                        setSosSwitchChecked(true);
                    })
                    .setNegativeButton(android.R.string.cancel, (d, w) -> setSosSwitchChecked(false))
                    .setOnCancelListener(d -> setSosSwitchChecked(false))
                    .show();
        });

        binding.btnTestAlarm.setOnClickListener(v -> host.triggerAlarmPreview());
        binding.btnBatterySettings.setOnClickListener(
                v -> startActivity(PermissionHelper.createBatteryOptimizationSettingsIntent()));
        binding.btnAppSettings.setOnClickListener(
                v -> startActivity(PermissionHelper.createAppSettingsIntent(requireContext())));
        binding.btnRequestPermissions.setOnClickListener(v -> host.requestMissingPermissions());

        binding.btnCsvToggle.setOnClickListener(v -> {
            TetherService svc = host.getTetherService();
            if (svc != null) {
                svc.setCsvLoggingEnabled(!csvLogging);
            }
        });
        binding.btnNoteOpen.setOnClickListener(v -> sendNote("Open ground"));
        binding.btnNotePocket.setOnClickListener(v -> sendNote("In pocket"));
        binding.btnNoteBag.setOnClickListener(v -> sendNote("In bag"));
        binding.btnNoteCrowd.setOnClickListener(v -> sendNote("Crowded room"));

        binding.btnRefreshDiag.setOnClickListener(v -> {
            refreshDiagnostics();
            if (binding.textDiagnosticsBody.getVisibility() != View.VISIBLE) {
                binding.textDiagnosticsBody.setVisibility(View.VISIBLE);
                binding.textDiagnosticsBody.setAlpha(0f);
                binding.textDiagnosticsBody.animate().alpha(1f).setDuration(180L).start();
            }
        });
        binding.btnDial112.setOnClickListener(v -> host.dialEmergencyNumber("112"));
        binding.btnDial1098.setOnClickListener(v -> host.dialEmergencyNumber("1098"));
        binding.rowAppearance.setOnClickListener(v -> host.openAppearanceDialog());
        binding.textAppearanceValue.setText(appearanceLabel(host.getAppearanceMode()));
        binding.btnPrivacyNotice.setOnClickListener(v -> host.openPrivacyNoticeDialog(false));
        binding.rowLicenses.setOnClickListener(v -> host.openLicensesDialog());
        binding.btnDeleteAllData.setOnClickListener(v -> host.openDeleteAllDataDialog());
        binding.sectionCsvLogger.setVisibility(
                host.isDevToolsEnabled() ? View.VISIBLE : View.GONE);
        binding.textCopyrightFooter.setOnClickListener(v -> onFooterTapped());
        binding.headerDiagnostics.setOnClickListener(v -> {
            int next = binding.textDiagnosticsBody.getVisibility() == View.VISIBLE
                    ? View.GONE
                    : View.VISIBLE;
            binding.textDiagnosticsBody.setVisibility(next);
            if (next == View.VISIBLE) {
                binding.textDiagnosticsBody.setAlpha(0f);
                binding.textDiagnosticsBody.animate().alpha(1f).setDuration(180L).start();
            }
        });
        refreshDiagnostics();
    }

    @Override
    public void onStart() {
        super.onStart();
        host.registerSnapshotObserver(this);
        onSnapshotUpdated(host.getLatestSnapshot());
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshDiagnostics();
    }

    @Override
    public void onStop() {
        host.unregisterSnapshotObserver(this);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    @Override
    public void onSnapshotUpdated(@Nullable TetherService.ServiceSnapshot snapshot) {
        if (binding == null) {
            return;
        }
        boolean batteryOk = PermissionHelper.isIgnoringBatteryOptimizations(requireContext());
        binding.textBatteryStatus.setText(
                batteryOk ? R.string.battery_unrestricted : R.string.battery_optimized);

        lastScanRefreshes = snapshot != null ? snapshot.scanRefreshCount : 0;
        binding.sectionCsvLogger.setVisibility(
                host.isDevToolsEnabled() ? View.VISIBLE : View.GONE);

        csvLogging = snapshot != null && snapshot.csvLogging;
        binding.btnCsvToggle.setText(csvLogging ? R.string.btn_csv_stop : R.string.btn_csv_start);
        if (csvLogging && snapshot != null) {
            binding.textCsvStatus.setText(getString(
                    R.string.csv_recording_fmt, snapshot.csvRowCount, snapshot.csvFilePath));
        } else if (snapshot != null && snapshot.csvFilePath != null && !snapshot.csvFilePath.isEmpty()) {
            binding.textCsvStatus.setText(getString(
                    R.string.csv_saved_fmt, snapshot.csvRowCount, snapshot.csvFilePath));
        } else {
            binding.textCsvStatus.setText(R.string.csv_stopped);
        }
    }

    private void setSosSwitchChecked(boolean checked) {
        if (binding == null) {
            return;
        }
        suppressSosSwitchCallback = true;
        binding.switchSosSend.setChecked(checked);
        suppressSosSwitchCallback = false;
    }

    private void onFooterTapped() {
        long now = System.currentTimeMillis();
        if (now - lastFooterTapMs > 2_000L) {
            footerTapCount = 0;
        }
        lastFooterTapMs = now;
        footerTapCount++;
        if (footerTapCount >= 5) {
            footerTapCount = 0;
            boolean next = !host.isDevToolsEnabled();
            host.setDevToolsEnabled(next);
            if (binding != null) {
                binding.sectionCsvLogger.setVisibility(next ? View.VISIBLE : View.GONE);
            }
            Toast.makeText(
                    requireContext(),
                    next ? R.string.dev_tools_enabled_toast : R.string.dev_tools_hidden_toast,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void sendNote(String note) {
        TetherService svc = host.getTetherService();
        if (svc != null && csvLogging) {
            svc.addCsvNote(note);
        }
    }

    private void applyPreset(String presetName) {
        if ("Close".equals(presetName)) {
            binding.togglePreset.check(R.id.btnPresetClose);
        } else if ("Wide".equals(presetName)) {
            binding.togglePreset.check(R.id.btnPresetWide);
        } else {
            binding.togglePreset.check(R.id.btnPresetNormal);
        }
    }

    private int appearanceLabel(int mode) {
        if (mode == AppCompatDelegate.MODE_NIGHT_YES) {
            return R.string.appearance_dark;
        }
        if (mode == AppCompatDelegate.MODE_NIGHT_NO) {
            return R.string.appearance_light;
        }
        return R.string.appearance_system;
    }

    private void refreshDiagnostics() {
        if (binding == null) {
            return;
        }
        BleCapabilityChecker.CapabilityReport report = BleCapabilityChecker.check(requireContext());
        int g = host.getCurrentGroupId();
        int m = host.getCurrentSelfMemberId();
        BlePacket sample = new BlePacket(PacketCodec.PROTOCOL_VERSION, g, m, BlePacket.FLAG_SOS, -59, 42);
        byte[] encoded = PacketCodec.encode(sample);
        boolean roundTrip = sample.equals(PacketCodec.decode(encoded));
        boolean filterOk = PacketCodec.matchesFilter(
                encoded,
                PacketCodec.buildGroupFilterData(g),
                PacketCodec.buildGroupFilterMask());

        String text = report.toDiagnosticText()
                + "\n\n" + PermissionHelper.buildDiagnosticText(requireContext())
                + "\n\n" + getString(R.string.scan_refreshes_fmt, lastScanRefreshes)
                + "\nPacket: " + PacketCodec.TOTAL_LEGACY_AD_BYTES + " / " + PacketCodec.LEGACY_AD_MAX_BYTES + " bytes"
                + " · Round-trip: " + (roundTrip ? "PASS" : "FAIL")
                + " · Filter: " + (filterOk ? "PASS" : "FAIL");
        binding.textDiagnosticsBody.setText(text);
    }
}
