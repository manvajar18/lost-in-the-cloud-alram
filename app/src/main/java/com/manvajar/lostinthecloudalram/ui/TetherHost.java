package com.manvajar.lostinthecloudalram.ui;

import androidx.annotation.Nullable;

import com.manvajar.lostinthecloudalram.ble.TrackerConfig;
import com.manvajar.lostinthecloudalram.data.GroupEntity;
import com.manvajar.lostinthecloudalram.data.GroupRepository;
import com.manvajar.lostinthecloudalram.data.SightingEntity;
import com.manvajar.lostinthecloudalram.service.TetherService;

/**
 * Shared contract implemented by {@link MainActivity} so all 5 Fragments share one bound
 * {@link TetherService}, one Room {@link GroupRepository}, and clean cross-tab navigation.
 */
public interface TetherHost {

    int TAB_LIVE = 0;
    int TAB_FINDER = 1;
    int TAB_GROUP = 2;
    int TAB_HISTORY = 3;
    int TAB_SETTINGS = 4;

    interface SnapshotObserver {
        void onSnapshotUpdated(@Nullable TetherService.ServiceSnapshot snapshot);
    }

    @Nullable
    TetherService getTetherService();

    @Nullable
    TetherService.ServiceSnapshot getLatestSnapshot();

    GroupRepository getGroupRepository();

    @Nullable
    GroupEntity getActiveGroup();

    int getCurrentGroupId();

    int getCurrentSelfMemberId();

    int getQuickTestMemberId();

    void setQuickTestMemberId(int memberId);

    String getSelectedPresetName();

    void setSelectedPreset(String presetName, TrackerConfig config);

    boolean isLostAlarmEnabled();

    void setLostAlarmEnabled(boolean enabled);

    boolean isFarAlertEnabled();

    void setFarAlertEnabled(boolean enabled);

    boolean isSosSendEnabled();

    void setSosSendEnabled(boolean enabled);

    void startTracking();

    void stopTracking();

    void requestMissingPermissions();

    void triggerAlarmPreview();

    void openFinderForMember(int memberId);

    int getSelectedFinderMemberId();

    void setSelectedFinderMemberId(int memberId);

    void navigateToTab(int tabIndex);

    void openCreateGroupDialog();

    void openShowQrDialog();

    void openScanQr();

    void openManualJoinDialog();

    void openRenameMemberDialog();

    void openLeaveGroupDialog();

    void autoFixDuplicateMemberId();

    void openSightingInMaps(SightingEntity sighting);

    void reloadActiveGroup();

    boolean hasAcceptedPrivacyConsent();

    void openPrivacyNoticeDialog(boolean requireAccept);

    void openDeleteAllDataDialog();

    void dialEmergencyNumber(String number);

    void openLicensesDialog();

    boolean isDevToolsEnabled();

    void setDevToolsEnabled(boolean enabled);

    int getAppearanceMode();

    void openAppearanceDialog();

    void registerSnapshotObserver(SnapshotObserver observer);

    void unregisterSnapshotObserver(SnapshotObserver observer);
}
