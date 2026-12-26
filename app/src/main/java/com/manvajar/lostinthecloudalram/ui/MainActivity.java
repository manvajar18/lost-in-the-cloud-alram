package com.manvajar.lostinthecloudalram.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.IBinder;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.google.zxing.WriterException;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;
import com.manvajar.lostinthecloudalram.R;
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
import com.manvajar.lostinthecloudalram.util.DebugLogExporter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Single-activity host managing the floating Liquid Glass bottom navigation capsule, 5 Fragments,
 * one bound {@link TetherService}, Room {@link GroupRepository}, QR scanner, and permissions.
 */
public class MainActivity extends AppCompatActivity implements TetherHost {

    private static final String PREFS_NAME = "phase1_debug_prefs";
    private static final String KEY_MEMBER_ID = "selected_member_id";
    private static final String KEY_PRESET = "selected_preset";
    private static final String KEY_LOST_ALARM = "lost_alarm_enabled";
    private static final String KEY_FAR_ALERT = "far_alert_enabled";
    private static final String KEY_SOS_SEND_ENABLED = "sos_send_enabled";
    private static final String KEY_CONSENT_ACCEPTED = "dpdp_consent_accepted";
    private static final String KEY_CONSENT_VERSION = "dpdp_consent_version";
    private static final String KEY_CONSENT_TS = "dpdp_consent_timestamp_ms";
    private static final String KEY_APPEARANCE_MODE = "app_appearance_mode";
    private static final String KEY_DEV_TOOLS = "dev_tools_enabled";
    private static final int CONSENT_VERSION = 1;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private ActivityMainBinding binding;
    private SharedPreferences prefs;
    private GroupRepository groupRepository;
    private GroupEntity activeGroup;
    private AlertManager previewAlertManager;

    private int quickTestMemberId = 1;
    private String selectedPreset = "Normal";
    private boolean lostAlarmEnabled = true;
    private boolean farAlertEnabled = true;
    private boolean sosSendEnabled = false;
    private int selectedFinderMemberId = -1;
    private int currentTab = TAB_LIVE;

    private TetherService tetherService;
    private boolean serviceBound;
    private TetherService.ServiceSnapshot latestSnapshot;
    private final List<SnapshotObserver> observers = new ArrayList<>();

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.RequestMultiplePermissions(),
                    result -> notifyObservers());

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
                                    "Not a Lost in the Cloud Alarm group QR",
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
            tetherService.setSosSendAllowed(sosSendEnabled);
            tetherService.setFinderModeEnabled(currentTab == TAB_FINDER);
            tetherService.setStatusListener(snapshot -> {
                latestSnapshot = snapshot;
                updateHeader(snapshot);
                notifyObservers();
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (tetherService != null) {
                tetherService.setStatusListener(null);
            }
            tetherService = null;
            serviceBound = false;
            latestSnapshot = null;
            updateHeader(null);
            notifyObservers();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int savedMode = prefs.getInt(KEY_APPEARANCE_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        AppCompatDelegate.setDefaultNightMode(savedMode);
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        groupRepository = GroupRepository.getInstance(this);

        // Set system bar icon contrast safely down to API 26 (avoids NewApi lint error on v27 attr).
        boolean isNight = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat insetsController =
                new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        insetsController.setAppearanceLightStatusBars(!isNight);
        insetsController.setAppearanceLightNavigationBars(!isNight);

        // Edge-to-edge system bar insets so content clears status bar and nav gesture bar.
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.topHeader.setPadding(
                    binding.topHeader.getPaddingLeft(),
                    bars.top + dp(12),
                    binding.topHeader.getPaddingRight(),
                    dp(8));
            ViewGroup.MarginLayoutParams navLp =
                    (ViewGroup.MarginLayoutParams) binding.bottomNavCapsule.getLayoutParams();
            navLp.bottomMargin = bars.bottom + dp(12);
            binding.bottomNavCapsule.setLayoutParams(navLp);
            return windowInsets;
        });

        quickTestMemberId = prefs.getInt(KEY_MEMBER_ID, 1);
        selectedPreset = prefs.getString(KEY_PRESET, "Normal");
        lostAlarmEnabled = prefs.getBoolean(KEY_LOST_ALARM, true);
        farAlertEnabled = prefs.getBoolean(KEY_FAR_ALERT, true);
        sosSendEnabled = prefs.getBoolean(KEY_SOS_SEND_ENABLED, false);
        previewAlertManager = new AlertManager(this);

        binding.btnHeaderLeading.setOnClickListener(v -> {
            if (currentTab != TAB_LIVE) {
                navigateToTab(TAB_LIVE);
            }
        });
        binding.navLive.setOnClickListener(v -> navigateToTab(TAB_LIVE));
        binding.navFinder.setOnClickListener(v -> navigateToTab(TAB_FINDER));
        binding.navGroup.setOnClickListener(v -> navigateToTab(TAB_GROUP));
        binding.navHistory.setOnClickListener(v -> navigateToTab(TAB_HISTORY));
        binding.navSettings.setOnClickListener(v -> navigateToTab(TAB_SETTINGS));

        reloadActiveGroup();
        updateHeader(null);
        int initialTab = savedInstanceState != null
                ? savedInstanceState.getInt("saved_current_tab", TAB_LIVE)
                : TAB_LIVE;
        navigateToTab(initialTab, false);
        if (!hasAcceptedPrivacyConsent()) {
            openPrivacyNoticeDialog(true);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt("saved_current_tab", currentTab);
    }

    @Override
    protected void onStart() {
        super.onStart();
        bindService(new Intent(this, TetherService.class), serviceConnection, 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reloadActiveGroup();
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

    @Override
    public void navigateToTab(int tabIndex) {
        if (tabIndex == currentTab
                && getSupportFragmentManager().findFragmentByTag("tab_" + tabIndex) != null) {
            return;
        }
        navigateToTab(tabIndex, true);
    }

    private void navigateToTab(int tabIndex, boolean animate) {
        currentTab = tabIndex;
        Fragment fragment;
        int titleRes;
        switch (tabIndex) {
            case TAB_FINDER:
                fragment = new FinderFragment();
                titleRes = R.string.finder_title;
                break;
            case TAB_GROUP:
                fragment = new GroupFragment();
                titleRes = R.string.group_title;
                break;
            case TAB_HISTORY:
                fragment = new HistoryFragment();
                titleRes = R.string.history_title;
                break;
            case TAB_SETTINGS:
                fragment = new SettingsFragment();
                titleRes = R.string.settings_title;
                break;
            default:
                fragment = new LiveFragment();
                titleRes = R.string.live_title;
                break;
        }
        if (animate) {
            binding.textHeaderTitle.animate().cancel();
            binding.textHeaderTitle.setAlpha(0.35f);
            binding.textHeaderTitle.setText(titleRes);
            binding.textHeaderTitle.animate()
                    .alpha(1f)
                    .setDuration(180L)
                    .setInterpolator(EASE_OUT)
                    .start();
        } else {
            binding.textHeaderTitle.setText(titleRes);
        }
        styleBottomNav(tabIndex, animate);
        boolean isRoot = (tabIndex == TAB_LIVE);
        binding.headerStatusDot.setVisibility(isRoot ? View.VISIBLE : View.GONE);
        binding.iconHeaderBack.setVisibility(isRoot ? View.GONE : View.VISIBLE);
        binding.btnHeaderLeading.setClickable(!isRoot);
        binding.btnHeaderLeading.setFocusable(!isRoot);

        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        if (animate) {
            tx.setCustomAnimations(R.anim.fragment_enter, R.anim.fragment_exit);
        }
        tx.replace(R.id.fragmentContainer, fragment, "tab_" + tabIndex);
        tx.commitAllowingStateLoss();
    }

    private void styleBottomNav(int activeTab, boolean animate) {
        int activeColor = ContextCompat.getColor(this, R.color.text_primary);
        int mutedColor = ContextCompat.getColor(this, R.color.text_muted);

        View[] containers = {
            binding.navLive, binding.navFinder, binding.navGroup,
            binding.navHistory, binding.navSettings
        };
        ImageView[] icons = {
            binding.iconNavLive, binding.iconNavFinder, binding.iconNavGroup,
            binding.iconNavHistory, binding.iconNavSettings
        };
        TextView[] labels = {
            binding.labelNavLive, binding.labelNavFinder, binding.labelNavGroup,
            binding.labelNavHistory, binding.labelNavSettings
        };
        for (int i = 0; i < containers.length; i++) {
            boolean selected = (i == activeTab);
            containers[i].setBackgroundResource(selected ? R.drawable.bg_glass_nav_active : 0);
            int color = selected ? activeColor : mutedColor;
            icons[i].setImageTintList(ColorStateList.valueOf(color));
            labels[i].setTextColor(color);
            if (animate && selected) {
                icons[i].animate().cancel();
                icons[i].setScaleX(0.86f);
                icons[i].setScaleY(0.86f);
                icons[i].animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200L)
                        .setInterpolator(EASE_OUT)
                        .start();
            }
        }
    }

    private void updateHeader(@Nullable TetherService.ServiceSnapshot snapshot) {
        int dotColor;
        String badge;
        if (snapshot == null || snapshot.state == TetherService.State.STOPPED) {
            dotColor = ContextCompat.getColor(this, R.color.text_muted);
            badge = getString(R.string.state_stopped);
        } else if (snapshot.sosRinging || snapshot.alarmRinging) {
            dotColor = ContextCompat.getColor(this, R.color.state_lost);
            badge = snapshot.sosRinging ? "SOS" : getString(R.string.state_lost);
        } else if (snapshot.state == TetherService.State.BLUETOOTH_OFF
                || snapshot.state == TetherService.State.ERROR) {
            dotColor = ContextCompat.getColor(this, R.color.state_far);
            badge = "Paused";
        } else {
            dotColor = ContextCompat.getColor(this, R.color.state_near);
            badge = "Live";
        }
        binding.headerStatusDot.setBackgroundTintList(ColorStateList.valueOf(dotColor));
        binding.textHeaderBadge.setText(badge);
    }

    @Nullable
    @Override
    public TetherService getTetherService() {
        return tetherService;
    }

    @Nullable
    @Override
    public TetherService.ServiceSnapshot getLatestSnapshot() {
        return latestSnapshot;
    }

    @Override
    public GroupRepository getGroupRepository() {
        return groupRepository;
    }

    @Nullable
    @Override
    public GroupEntity getActiveGroup() {
        return activeGroup;
    }

    @Override
    public int getCurrentGroupId() {
        return activeGroup != null ? activeGroup.groupId : TetherService.TEST_GROUP_ID;
    }

    @Override
    public int getCurrentSelfMemberId() {
        return activeGroup != null ? activeGroup.selfMemberId : quickTestMemberId;
    }

    @Override
    public int getQuickTestMemberId() {
        return quickTestMemberId;
    }

    @Override
    public void setQuickTestMemberId(int memberId) {
        this.quickTestMemberId = memberId;
        prefs.edit().putInt(KEY_MEMBER_ID, memberId).apply();
    }

    @Override
    public String getSelectedPresetName() {
        return selectedPreset;
    }

    @Override
    public void setSelectedPreset(String presetName, TrackerConfig config) {
        this.selectedPreset = presetName;
        prefs.edit().putString(KEY_PRESET, presetName).apply();
        if (serviceBound && tetherService != null) {
            tetherService.setTrackerConfig(config);
        }
    }

    @Override
    public boolean isLostAlarmEnabled() {
        return lostAlarmEnabled;
    }

    @Override
    public void setLostAlarmEnabled(boolean enabled) {
        this.lostAlarmEnabled = enabled;
        prefs.edit().putBoolean(KEY_LOST_ALARM, enabled).apply();
        if (serviceBound && tetherService != null) {
            tetherService.setLostAlarmEnabled(enabled);
        }
    }

    @Override
    public boolean isFarAlertEnabled() {
        return farAlertEnabled;
    }

    @Override
    public void setFarAlertEnabled(boolean enabled) {
        this.farAlertEnabled = enabled;
        prefs.edit().putBoolean(KEY_FAR_ALERT, enabled).apply();
        if (serviceBound && tetherService != null) {
            tetherService.setFarAlertEnabled(enabled);
        }
    }

    @Override
    public boolean isSosSendEnabled() {
        return sosSendEnabled;
    }

    @Override
    public void setSosSendEnabled(boolean enabled) {
        this.sosSendEnabled = enabled;
        prefs.edit().putBoolean(KEY_SOS_SEND_ENABLED, enabled).apply();
        if (serviceBound && tetherService != null) {
            tetherService.setSosSendAllowed(enabled);
        }
    }

    @Override
    public void startTracking() {
        if (!hasAcceptedPrivacyConsent()) {
            openPrivacyNoticeDialog(true);
            return;
        }
        if (!PermissionHelper.hasBlePermissions(this)) {
            requestMissingPermissions();
            return;
        }
        if (previewAlertManager != null) {
            previewAlertManager.stopTestAlarm();
        }
        Intent startIntent = new Intent(this, TetherService.class);
        startIntent.setAction(TetherService.ACTION_START);
        startIntent.putExtra(TetherService.EXTRA_GROUP_ID, getCurrentGroupId());
        startIntent.putExtra(TetherService.EXTRA_MEMBER_ID, getCurrentSelfMemberId());
        ContextCompat.startForegroundService(this, startIntent);
        if (!serviceBound) {
            bindService(new Intent(this, TetherService.class), serviceConnection, 0);
        }
    }

    @Override
    public void stopTracking() {
        Intent stopIntent = new Intent(this, TetherService.class);
        stopIntent.setAction(TetherService.ACTION_STOP);
        startService(stopIntent);
        latestSnapshot = null;
        updateHeader(null);
        notifyObservers();
    }

    @Override
    public void requestMissingPermissions() {
        String[] missing = PermissionHelper.getMissingPermissions(this);
        if (missing.length > 0) {
            permissionLauncher.launch(missing);
        } else {
            notifyObservers();
        }
    }

    @Override
    public void triggerAlarmPreview() {
        if (serviceBound && tetherService != null) {
            tetherService.triggerTestAlarm();
        } else if (previewAlertManager != null) {
            previewAlertManager.startTestAlarm();
        }
    }

    @Override
    public void openFinderForMember(int memberId) {
        this.selectedFinderMemberId = memberId;
        navigateToTab(TAB_FINDER);
    }

    @Override
    public int getSelectedFinderMemberId() {
        return selectedFinderMemberId;
    }

    @Override
    public void setSelectedFinderMemberId(int memberId) {
        this.selectedFinderMemberId = memberId;
    }

    @Override
    public void reloadActiveGroup() {
        groupRepository.loadActiveGroup(group -> {
            activeGroup = group;
            Fragment current = getSupportFragmentManager().findFragmentByTag("tab_" + TAB_GROUP);
            if (current instanceof GroupFragment && current.isVisible()) {
                ((GroupFragment) current).renderGroupState();
            }
        });
    }

    @Override
    public boolean hasAcceptedPrivacyConsent() {
        return prefs.getBoolean(KEY_CONSENT_ACCEPTED, false)
                && prefs.getInt(KEY_CONSENT_VERSION, 0) >= CONSENT_VERSION;
    }

    @Override
    public void openPrivacyNoticeDialog(boolean requireAccept) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.privacy_consent_title)
                .setMessage(R.string.privacy_consent_body)
                .setCancelable(!requireAccept);
        if (requireAccept) {
            builder.setPositiveButton(R.string.btn_agree_continue, (d, w) ->
                    prefs.edit()
                            .putBoolean(KEY_CONSENT_ACCEPTED, true)
                            .putInt(KEY_CONSENT_VERSION, CONSENT_VERSION)
                            .putLong(KEY_CONSENT_TS, System.currentTimeMillis())
                            .apply());
            builder.setNegativeButton(R.string.btn_decline, null);
        } else {
            builder.setPositiveButton(android.R.string.ok, null);
        }
        builder.show();
    }

    @Override
    public void openDeleteAllDataDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_all_title)
                .setMessage(R.string.delete_all_body)
                .setPositiveButton(R.string.delete_all_confirm, (d, w) -> {
                    stopTracking();
                    DebugLogExporter.deleteAllLogs(this);
                    prefs.edit().clear().apply();
                    quickTestMemberId = 1;
                    selectedPreset = "Normal";
                    lostAlarmEnabled = true;
                    farAlertEnabled = true;
                    sosSendEnabled = false;
                    selectedFinderMemberId = -1;
                    activeGroup = null;
                    groupRepository.eraseAllLocalData(() -> {
                        Toast.makeText(
                                this,
                                R.string.toast_all_data_deleted,
                                Toast.LENGTH_SHORT).show();
                        AppCompatDelegate.setDefaultNightMode(
                                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                        navigateToTab(TAB_LIVE, true);
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void dialEmergencyNumber(String number) {
        // Strict allowlist: only official India emergency helplines, never auto-calls.
        if (!"112".equals(number) && !"1098".equals(number)) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.toast_no_dialer, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void openLicensesDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.licenses_dialog_title)
                .setMessage(R.string.licenses_dialog_body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    @Override
    public boolean isDevToolsEnabled() {
        return prefs.getBoolean(KEY_DEV_TOOLS, false);
    }

    @Override
    public void setDevToolsEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DEV_TOOLS, enabled).apply();
    }

    @Override
    public int getAppearanceMode() {
        return prefs.getInt(KEY_APPEARANCE_MODE, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    @Override
    public void openAppearanceDialog() {
        String[] labels = {
            getString(R.string.appearance_system),
            getString(R.string.appearance_dark),
            getString(R.string.appearance_light)
        };
        int[] modes = {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            AppCompatDelegate.MODE_NIGHT_YES,
            AppCompatDelegate.MODE_NIGHT_NO
        };
        int currentMode = getAppearanceMode();
        int checked = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == currentMode) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_appearance_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    int next = modes[which];
                    prefs.edit().putInt(KEY_APPEARANCE_MODE, next).apply();
                    dialog.dismiss();
                    AppCompatDelegate.setDefaultNightMode(next);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    public void openCreateGroupDialog() {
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
                                    reloadActiveGroup();
                                    if (latestSnapshot != null
                                            && latestSnapshot.state != TetherService.State.STOPPED) {
                                        startTracking();
                                    } else if (serviceBound && tetherService != null) {
                                        tetherService.refreshMemberLabels();
                                    }
                                    Toast.makeText(
                                            this,
                                            "Group created: " + PacketCodec.formatGroupCode(created.groupId),
                                            Toast.LENGTH_SHORT).show();
                                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void openShowQrDialog() {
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
            imageView.setBackgroundColor(android.graphics.Color.WHITE);
            int pad = dp(12);
            imageView.setPadding(pad, pad, pad, pad);
            int size = dp(248);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            imageView.setLayoutParams(lp);
            container.addView(imageView);

            TextView codeText = new TextView(this);
            codeText.setText(getString(
                    R.string.qr_code_fallback_fmt,
                    PacketCodec.formatGroupCode(activeGroup.groupId)));
            codeText.setPadding(0, dp(16), 0, 0);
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

    @Override
    public void openScanQr() {
        qrScanLauncher.launch(QrHelper.buildScanOptions());
    }

    @Override
    public void openManualJoinDialog() {
        LinearLayout container = buildDialogContainer();
        EditText codeInput = makeInput("8-character hex code (e.g., 4829-AF12)");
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
                        Toast.makeText(this, "Enter a valid 8-character hex code", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    joinGroup(parsed, nameInput.getText().toString(), selfInput.getText().toString());
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptSelfNameAndJoin(int groupId, String groupName) {
        LinearLayout container = buildDialogContainer();
        TextView info = new TextView(this);
        info.setText(getString(
                R.string.group_join_info_fmt,
                groupName,
                PacketCodec.formatGroupCode(groupId)));
        info.setPadding(0, 0, 0, dp(12));
        EditText selfInput = makeInput("Your name (optional)");
        container.addView(info);
        container.addView(selfInput);

        new AlertDialog.Builder(this)
                .setTitle("Join family group")
                .setView(container)
                .setPositiveButton("Join", (d, w) ->
                        joinGroup(groupId, groupName, selfInput.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void joinGroup(int groupId, String groupName, String selfLabel) {
        Set<Integer> seenRemote = (serviceBound && tetherService != null)
                ? tetherService.getSeenRemoteMemberIds()
                : null;
        groupRepository.joinGroup(groupId, groupName, selfLabel, seenRemote, joined -> {
            activeGroup = joined;
            reloadActiveGroup();
            if (hasAcceptedPrivacyConsent() && PermissionHelper.hasBlePermissions(this)) {
                startTracking();
                Toast.makeText(
                        this,
                        "Joined " + joined.groupName + " as #" + joined.selfMemberId + " · Tracking started",
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(
                        this,
                        "Joined as #" + joined.selfMemberId + " · Allow Bluetooth on Live to connect",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void openRenameMemberDialog() {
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
                                reloadActiveGroup();
                            });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void openLeaveGroupDialog() {
        if (activeGroup == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Leave group?")
                .setMessage("Stop tracking and clear " + activeGroup.groupName + " from this phone?")
                .setPositiveButton("Leave and delete", (d, w) -> {
                    stopTracking();
                    groupRepository.leaveActiveGroup(true, () -> {
                        activeGroup = null;
                        reloadActiveGroup();
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void autoFixDuplicateMemberId() {
        if (activeGroup == null) {
            Toast.makeText(this, "Pick another quick test number (#1-#4)", Toast.LENGTH_SHORT).show();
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
                    reloadActiveGroup();
                    startTracking();
                });
    }

    @Override
    public void openSightingInMaps(SightingEntity sighting) {
        if (sighting == null || sighting.latitude == null || sighting.longitude == null) {
            return;
        }
        LocationSnapshot snap = new LocationSnapshot(
                sighting.latitude,
                sighting.longitude,
                sighting.accuracyMeters != null ? sighting.accuracyMeters : 0f,
                sighting.timestampWallMs,
                "gps");
        String geoUri = snap.toGeoUri();
        if (geoUri == null) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(geoUri)));
        } catch (Exception e) {
            Toast.makeText(this, "No map app installed", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void registerSnapshotObserver(SnapshotObserver observer) {
        if (!observers.contains(observer)) {
            observers.add(observer);
        }
    }

    @Override
    public void unregisterSnapshotObserver(SnapshotObserver observer) {
        observers.remove(observer);
    }

    private void notifyObservers() {
        for (SnapshotObserver observer : new ArrayList<>(observers)) {
            observer.onSnapshotUpdated(latestSnapshot);
        }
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

    private LinearLayout buildDialogContainer() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(12), dp(20), 0);
        return layout;
    }

    private EditText makeInput(String hint) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setSingleLine(true);
        return edit;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
