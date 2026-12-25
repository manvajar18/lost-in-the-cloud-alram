package com.manvajar.lostinthecloudalram.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.text.InputType;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.zxing.WriterException;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;
import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ble.BleCapabilityChecker;
import com.manvajar.lostinthecloudalram.ble.BlePacket;
import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;
import com.manvajar.lostinthecloudalram.ble.PermissionHelper;
import com.manvajar.lostinthecloudalram.ble.TrackerConfig;
import com.manvajar.lostinthecloudalram.data.GroupEntity;
import com.manvajar.lostinthecloudalram.data.GroupRepository;
import com.manvajar.lostinthecloudalram.data.SightingEntity;
import com.manvajar.lostinthecloudalram.databinding.ActivityMainBinding;
import com.manvajar.lostinthecloudalram.group.QrHelper;
import com.manvajar.lostinthecloudalram.group.QrPayloadCodec;
import com.manvajar.lostinthecloudalram.location.LocationSnapshot;
import com.manvajar.lostinthecloudalram.service.AlertManager;
import com.manvajar.lostinthecloudalram.service.TetherService;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Phase 4 diagnostic launcher adding Room-backed group persistence, offline ZXing QR create/scan
 * joining, collision-free unique member IDs, and local member naming on top of Phases 0–3.
 */
public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "phase1_debug_prefs";
    private static final String KEY_MEMBER_ID = "selected_member_id";
    private static final String KEY_PRESET = "selected_preset";
    private static final String KEY_LOST_ALARM = "lost_alarm_enabled";
    private static final String KEY_FAR_ALERT = "far_alert_enabled";

    private static final long SOS_HOLD_DURATION_MS = 2_000L;

    private ActivityMainBinding binding;
    private SharedPreferences prefs;
    private GroupRepository groupRepository;
    private GroupEntity activeGroup;
    private int savedSightingsCount;
    private SightingEntity latestGpsSighting;
    private String lastRenderedGpsSummary = "";
    private boolean selfSosActive;
    private ValueAnimator sosHoldAnimator;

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

    private final ActivityResultLauncher<ScanOptions> qrScanLauncher =
            registerForActivityResult(
                    new ScanContract(),
                    result -> {
                        if (result.getContents() == null) {
                            return;
                        }
                        QrPayloadCodec.GroupInvite invite =
                                QrPayloadCodec.decode(result.getContents());
                        if (invite == null) {
                            Toast.makeText(
                                    this,
                                    "Not a Lost in the Cloud Alram group QR",
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        promptSelfNameAndJoin(invite.groupId, invite.groupName);
                    });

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
        groupRepository = GroupRepository.getInstance(this);
        selectedMemberId = prefs.getInt(KEY_MEMBER_ID, 1);
        selectedPreset = prefs.getString(KEY_PRESET, "Normal");
        lostAlarmEnabled = prefs.getBoolean(KEY_LOST_ALARM, true);
        farAlertEnabled = prefs.getBoolean(KEY_FAR_ALERT, true);
        previewAlertManager = new AlertManager(this);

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

        binding.btnCreateGroup.setOnClickListener(v -> showCreateGroupDialog());
        binding.btnShowQr.setOnClickListener(v -> showQrDialog());
        binding.btnScanQr.setOnClickListener(v -> qrScanLauncher.launch(QrHelper.buildScanOptions()));
        binding.btnEnterCode.setOnClickListener(v -> showManualJoinDialog());
        binding.btnRenameMember.setOnClickListener(v -> showRenameMemberDialog());
        binding.btnLeaveGroup.setOnClickListener(v -> showLeaveGroupDialog());
        binding.btnAutoFixId.setOnClickListener(v -> autoFixDuplicateMemberId());
        setupSosHoldButton();
        binding.btnAckSos.setOnClickListener(v -> {
            if (serviceBound && tetherService != null) {
                tetherService.acknowledgeSos();
            }
        });
        binding.btnOpenLastGps.setOnClickListener(v -> openLastGpsInMaps());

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

        loadActiveGroup();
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
        loadActiveGroup();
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
        if (sosHoldAnimator != null) {
            sosHoldAnimator.cancel();
            sosHoldAnimator = null;
        }
        if (previewAlertManager != null) {
            previewAlertManager.stopTestAlarm();
        }
        super.onStop();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupSosHoldButton() {
        binding.btnHoldSos.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (selfSosActive) {
                if (action == MotionEvent.ACTION_UP) {
                    v.performClick();
                    if (serviceBound && tetherService != null) {
                        tetherService.setSelfSosActive(false);
                    }
                }
                return true;
            }
            if (!serviceBound || tetherService == null) {
                if (action == MotionEvent.ACTION_UP) {
                    Toast.makeText(this, "Start tracking first to send SOS", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                startSosHoldAnimation();
                return true;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                cancelSosHoldAnimation();
                v.performClick();
                return true;
            }
            return false;
        });
    }

    private void startSosHoldAnimation() {
        cancelSosHoldAnimation();
        sosHoldAnimator = ValueAnimator.ofInt(0, 100);
        sosHoldAnimator.setDuration(SOS_HOLD_DURATION_MS);
        sosHoldAnimator.addUpdateListener(anim -> {
            int value = (int) anim.getAnimatedValue();
            binding.progressSosHold.setProgress(value);
            if (value >= 100 && !selfSosActive && serviceBound && tetherService != null) {
                cancelSosHoldAnimation();
                tetherService.setSelfSosActive(true);
            }
        });
        sosHoldAnimator.start();
    }

    private void cancelSosHoldAnimation() {
        if (sosHoldAnimator != null) {
            sosHoldAnimator.cancel();
            sosHoldAnimator = null;
        }
        binding.progressSosHold.setProgress(0);
    }

    private void openLastGpsInMaps() {
        if (latestGpsSighting == null
                || latestGpsSighting.latitude == null
                || latestGpsSighting.longitude == null) {
            return;
        }
        LocationSnapshot snap = new LocationSnapshot(
                latestGpsSighting.latitude,
                latestGpsSighting.longitude,
                latestGpsSighting.accuracyMeters != null ? latestGpsSighting.accuracyMeters : 0f,
                latestGpsSighting.timestampWallMs,
                "gps");
        Intent mapIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(snap.toGeoUri()));
        try {
            startActivity(mapIntent);
        } catch (Exception e) {
            Toast.makeText(this, "No map app installed to open coordinates", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshLastGpsFromDb() {
        groupRepository.getLatestLocationSighting(currentGroupId(), sighting -> {
            latestGpsSighting = sighting;
            if (sighting != null && sighting.latitude != null && sighting.longitude != null) {
                LocationSnapshot snap = new LocationSnapshot(
                        sighting.latitude,
                        sighting.longitude,
                        sighting.accuracyMeters != null ? sighting.accuracyMeters : 0f,
                        sighting.timestampWallMs,
                        "gps");
                binding.textLastGps.setText(
                        "Last saved GPS (" + sighting.eventType + " #" + sighting.memberId + "): "
                                + snap.formatCoordinates());
                binding.btnOpenLastGps.setEnabled(true);
            } else {
                binding.textLastGps.setText("Last saved GPS: No fix saved yet");
                binding.btnOpenLastGps.setEnabled(false);
            }
        });
    }

    private void loadActiveGroup() {
        groupRepository.loadActiveGroup(group -> {
            activeGroup = group;
            if (group != null) {
                groupRepository.countSightings(group.groupId, count -> {
                    savedSightingsCount = count != null ? count : 0;
                    renderGroupCard();
                });
            } else {
                savedSightingsCount = 0;
                renderGroupCard();
            }
            refreshLastGpsFromDb();
        });
    }

    private void renderGroupCard() {
        if (activeGroup == null) {
            binding.textActiveGroupInfo.setText(R.string.group_none);
            binding.textGroupCode.setText(
                    "Active group: " + PacketCodec.formatGroupCode(TetherService.TEST_GROUP_ID)
                            + " (test)  |  ScanFilter: 56-bit match");
            binding.toggleMemberId.setVisibility(View.VISIBLE);
            binding.btnShowQr.setEnabled(false);
            binding.btnLeaveGroup.setEnabled(false);
            binding.btnRenameMember.setEnabled(false);
            return;
        }
        String code = PacketCodec.formatGroupCode(activeGroup.groupId);
        binding.textActiveGroupInfo.setText(
                "Group: " + activeGroup.groupName + "\n"
                        + "Code: " + code + "  |  My ID: #" + activeGroup.selfMemberId + "\n"
                        + "Saved transitions in Room: " + savedSightingsCount);
        binding.textGroupCode.setText(
                "Active group: " + code + "  |  My ID: #" + activeGroup.selfMemberId
                        + "  |  ScanFilter: 56-bit match");
        binding.toggleMemberId.setVisibility(View.GONE);
        binding.btnShowQr.setEnabled(true);
        binding.btnLeaveGroup.setEnabled(true);
        binding.btnRenameMember.setEnabled(true);
    }

    private int currentGroupId() {
        return activeGroup != null ? activeGroup.groupId : TetherService.TEST_GROUP_ID;
    }

    private int currentSelfMemberId() {
        return activeGroup != null ? activeGroup.selfMemberId : selectedMemberId;
    }

    private void showCreateGroupDialog() {
        LinearLayout container = buildDialogContainer();
        EditText groupInput = makeInput("Group name (e.g., Family Trip)");
        EditText selfInput = makeInput("Your name (optional, e.g., Dad)");
        container.addView(groupInput);
        container.addView(selfInput);

        new AlertDialog.Builder(this)
                .setTitle("Create family group")
                .setView(container)
                .setPositiveButton("Create", (d, w) ->
                        groupRepository.createGroup(
                                groupInput.getText().toString(),
                                selfInput.getText().toString(),
                                created -> {
                                    activeGroup = created;
                                    savedSightingsCount = 0;
                                    renderGroupCard();
                                    Toast.makeText(
                                            this,
                                            "Group created: " + PacketCodec.formatGroupCode(created.groupId),
                                            Toast.LENGTH_SHORT).show();
                                    if (serviceBound && tetherService != null) {
                                        tetherService.refreshMemberLabels();
                                    }
                                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showQrDialog() {
        if (activeGroup == null) {
            return;
        }
        try {
            Bitmap qrBitmap = QrHelper.renderQrBitmap(
                    activeGroup.groupId,
                    activeGroup.groupName,
                    QrHelper.DEFAULT_QR_SIZE_PX);

            LinearLayout container = buildDialogContainer();
            ImageView imageView = new ImageView(this);
            imageView.setImageBitmap(qrBitmap);
            int size = (int) (240 * getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            imageView.setLayoutParams(lp);
            container.addView(imageView);

            TextView codeText = new TextView(this);
            codeText.setText(
                    "Code fallback: " + PacketCodec.formatGroupCode(activeGroup.groupId)
                            + "\nEach phone scanning this QR gets its own unique member ID.");
            codeText.setPadding(0, 24, 0, 0);
            codeText.setTextSize(13f);
            container.addView(codeText);

            new AlertDialog.Builder(this)
                    .setTitle(activeGroup.groupName)
                    .setView(container)
                    .setPositiveButton("Close", null)
                    .show();
        } catch (WriterException e) {
            Toast.makeText(this, "Could not render QR code", Toast.LENGTH_SHORT).show();
        }
    }

    private void showManualJoinDialog() {
        LinearLayout container = buildDialogContainer();
        EditText codeInput = makeInput("8-hex group code (e.g., 4829-AF12)");
        EditText nameInput = makeInput("Group name (optional)");
        EditText selfInput = makeInput("Your name (optional)");
        container.addView(codeInput);
        container.addView(nameInput);
        container.addView(selfInput);

        new AlertDialog.Builder(this)
                .setTitle("Join with code")
                .setView(container)
                .setPositiveButton("Join", (d, w) -> {
                    Integer parsed = PacketCodec.parseGroupCode(codeInput.getText().toString());
                    if (parsed == null || parsed == 0) {
                        Toast.makeText(this, "Enter a valid 8-hex group code", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    joinGroupAndNotify(parsed, nameInput.getText().toString(), selfInput.getText().toString());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptSelfNameAndJoin(int groupId, String groupName) {
        LinearLayout container = buildDialogContainer();
        TextView info = new TextView(this);
        info.setText("Joining " + groupName + " (" + PacketCodec.formatGroupCode(groupId) + ")");
        info.setPadding(0, 0, 0, 16);
        EditText selfInput = makeInput("Your name (optional)");
        container.addView(info);
        container.addView(selfInput);

        new AlertDialog.Builder(this)
                .setTitle("Join family group")
                .setView(container)
                .setPositiveButton("Join", (d, w) ->
                        joinGroupAndNotify(groupId, groupName, selfInput.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void joinGroupAndNotify(int groupId, String groupName, String selfLabel) {
        groupRepository.joinGroup(groupId, groupName, selfLabel, joined -> {
            activeGroup = joined;
            savedSightingsCount = 0;
            renderGroupCard();
            Toast.makeText(
                    this,
                    "Joined as #" + joined.selfMemberId,
                    Toast.LENGTH_SHORT).show();
        });
    }

    private void showRenameMemberDialog() {
        if (activeGroup == null) {
            return;
        }
        LinearLayout container = buildDialogContainer();
        EditText idInput = makeInput("Member number (1-254)");
        idInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        EditText labelInput = makeInput("Local label (e.g., Mom, Aarav)");
        container.addView(idInput);
        container.addView(labelInput);

        new AlertDialog.Builder(this)
                .setTitle("Rename member locally")
                .setView(container)
                .setPositiveButton("Save", (d, w) -> {
                    int memberId;
                    try {
                        memberId = Integer.parseInt(idInput.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        Toast.makeText(this, "Enter a number from 1 to 254", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (memberId < PacketCodec.MIN_MEMBER_ID || memberId > PacketCodec.MAX_MEMBER_ID) {
                        Toast.makeText(this, "Member ID must be 1 to 254", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    groupRepository.renameMember(
                            activeGroup.groupId,
                            memberId,
                            labelInput.getText().toString(),
                            () -> {
                                if (serviceBound && tetherService != null) {
                                    tetherService.refreshMemberLabels();
                                }
                                Toast.makeText(this, "Saved label for #" + memberId, Toast.LENGTH_SHORT).show();
                            });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showLeaveGroupDialog() {
        if (activeGroup == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Leave group?")
                .setMessage("Stop tracking and clear " + activeGroup.groupName + " from this phone?")
                .setPositiveButton("Leave & delete history", (d, w) -> {
                    stopTracking();
                    groupRepository.leaveActiveGroup(true, () -> {
                        activeGroup = null;
                        savedSightingsCount = 0;
                        renderGroupCard();
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void autoFixDuplicateMemberId() {
        if (activeGroup == null) {
            Toast.makeText(
                    this,
                    "Pick a different quick test button (#1-#4) on one phone",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Set<Integer> seen = (serviceBound && tetherService != null)
                ? tetherService.getSeenRemoteMemberIds()
                : new HashSet<>();
        groupRepository.reassignSelfMemberId(
                activeGroup.groupId,
                activeGroup.selfMemberId,
                seen,
                newId -> {
                    activeGroup.selfMemberId = newId;
                    renderGroupCard();
                    Toast.makeText(this, "Assigned new ID #" + newId, Toast.LENGTH_SHORT).show();
                    startTracking();
                });
    }

    private LinearLayout buildDialogContainer() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);
        return layout;
    }

    private EditText makeInput(String hint) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setSingleLine(true);
        return edit;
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
        startIntent.putExtra(TetherService.EXTRA_GROUP_ID, currentGroupId());
        startIntent.putExtra(TetherService.EXTRA_MEMBER_ID, currentSelfMemberId());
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

    private void triggerAlarmPreview() {
        if (serviceBound && tetherService != null) {
            tetherService.triggerTestAlarm();
        } else if (previewAlertManager != null) {
            previewAlertManager.startTestAlarm();
        }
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
                "State: Stopped\nCreate/join a group above (or pick #1-#4) and tap Start tracking");
        binding.textLastTransition.setText("Last transition: None");
        binding.textCsvStatus.setText("CSV: Stopped (saved in app-private filesDir/debug_logs)");
        boolean batteryOk = PermissionHelper.isIgnoringBatteryOptimizations(this);
        binding.textAlarmStatus.setText(
                "Alarm: Quiet\nBattery optimization: "
                        + (batteryOk ? "Unrestricted" : "Optimized (allow unrestricted for screen-off)")
                        + "\nScan refreshes: 0 (auto every 22m)");
        binding.layoutActiveAlarmActions.setVisibility(View.GONE);
        selfSosActive = false;
        binding.btnHoldSos.setText(R.string.btn_hold_sos);
        binding.progressSosHold.setProgress(0);
        binding.textRemoteSosBanner.setVisibility(View.GONE);
        binding.btnAckSos.setVisibility(View.GONE);
        binding.textDuplicateWarning.setVisibility(View.GONE);
        binding.btnAutoFixId.setVisibility(View.GONE);
        binding.textDetectedMembers.setText(R.string.empty_detected);
    }

    private void renderServiceSnapshot(TetherService.ServiceSnapshot snapshot) {
        if (snapshot.state == TetherService.State.STOPPED) {
            renderStoppedState();
            return;
        }

        selfSosActive = snapshot.sosBroadcasting;
        binding.btnHoldSos.setText(
                selfSosActive ? R.string.btn_cancel_sos : R.string.btn_hold_sos);

        if (snapshot.activeSosIds != null && !snapshot.activeSosIds.isEmpty()) {
            binding.textRemoteSosBanner.setVisibility(View.VISIBLE);
            binding.textRemoteSosBanner.setText(
                    "SOS ACTIVE from member IDs: " + snapshot.activeSosIds
                            + (snapshot.sosRinging ? " (RINGING)" : " (acknowledged)"));
            binding.btnAckSos.setVisibility(snapshot.sosRinging ? View.VISIBLE : View.GONE);
        } else {
            binding.textRemoteSosBanner.setVisibility(View.GONE);
            binding.btnAckSos.setVisibility(View.GONE);
        }
        if (snapshot.lastSavedGpsSummary != null
                && !snapshot.lastSavedGpsSummary.startsWith("No GPS")
                && !snapshot.lastSavedGpsSummary.equals(lastRenderedGpsSummary)) {
            lastRenderedGpsSummary = snapshot.lastSavedGpsSummary;
            binding.textLastGps.setText("Last saved GPS: " + snapshot.lastSavedGpsSummary);
            refreshLastGpsFromDb();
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

        int dupVis = snapshot.duplicateSelfIdDetected ? View.VISIBLE : View.GONE;
        binding.textDuplicateWarning.setVisibility(dupVis);
        binding.btnAutoFixId.setVisibility(activeGroup != null ? dupVis : View.GONE);

        if (snapshot.memberStatuses.isEmpty()) {
            binding.textDetectedMembers.setText(R.string.empty_detected);
            return;
        }

        Map<Integer, String> labels =
                snapshot.memberLabels != null ? snapshot.memberLabels : Collections.emptyMap();
        StringBuilder sb = new StringBuilder();
        for (MemberStatus s : snapshot.memberStatuses) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            double ageSec = s.getAgeSeconds(snapshot.nowElapsedMs);
            String custom = labels.get(s.getMemberId());
            String display = (custom != null && !custom.isEmpty() && !custom.startsWith("Member #"))
                    ? custom + " (#" + s.getMemberId() + ")"
                    : "#" + s.getMemberId();
            sb.append(String.format(
                    Locale.US,
                    "%s  %-4s | raw %d | smooth %.1f | trend %+.1f | %.1fs ago | pkts %d%s",
                    display,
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
        int sampleGroup = currentGroupId();
        BlePacket sample = new BlePacket(
                PacketCodec.PROTOCOL_VERSION,
                sampleGroup,
                currentSelfMemberId(),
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
