package com.manvajar.lostinthecloudalram.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

import androidx.core.app.NotificationCompat;

import com.manvajar.lostinthecloudalram.R;
import com.manvajar.lostinthecloudalram.ui.MainActivity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Handles LOST alarm sound (USAGE_ALARM), strong vibration, short-lived WakeLock, Snooze /
 * Acknowledge notifications, gentle FAR pulses, and Bluetooth-OFF warnings.
 */
public final class AlertManager {

    public static final String CHANNEL_LOST_ID = "tether_alerts_lost";
    public static final String CHANNEL_FAR_ID = "tether_alerts_far";
    public static final String CHANNEL_SOS_ID = "tether_alerts_sos";

    private static final int NOTIFICATION_LOST_ID = 1002;
    private static final int NOTIFICATION_FAR_ID = 1003;
    private static final int NOTIFICATION_BT_OFF_ID = 1004;
    private static final int NOTIFICATION_SOS_ID = 1005;

    private static final long WAKE_LOCK_TIMEOUT_MS = 90_000L;
    private static final long FAR_ALERT_COOLDOWN_MS = 20_000L;
    private static final long TEST_ALARM_DURATION_MS = 3_000L;

    private static final long[] LOST_VIBRATION_PATTERN = {0L, 600L, 300L, 600L, 300L};
    private static final long[] SOS_VIBRATION_PATTERN = {0L, 250L, 120L, 250L, 120L, 600L, 200L};
    private static final long[] FAR_VIBRATION_PATTERN = {0L, 120L, 100L, 120L};

    private final Context appContext;
    private final NotificationManager notificationManager;
    private final AudioManager audioManager;
    private final Vibrator vibrator;
    private final PowerManager powerManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<Integer, Long> lastFarAlertElapsedMs = new HashMap<>();

    private MediaPlayer mediaPlayer;
    private AudioFocusRequest audioFocusRequest;
    private PowerManager.WakeLock wakeLock;
    private boolean lostRinging;
    private boolean sosRinging;
    private boolean testAlarmActive;

    private final Runnable stopTestAlarmRunnable = this::stopTestAlarm;

    public AlertManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.notificationManager =
                (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        this.powerManager = (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
        this.vibrator = resolveVibrator(appContext);
        createChannels();
    }

    public boolean isRinging() {
        return lostRinging;
    }

    public boolean isSosRinging() {
        return sosRinging;
    }

    public void startOrUpdateLostAlarm(List<Integer> lostMemberIds) {
        mainHandler.removeCallbacks(stopTestAlarmRunnable);
        testAlarmActive = false;

        String label = formatMemberList(lostMemberIds);
        Notification notification = buildLostNotification("Lost signal: " + label);
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_LOST_ID, notification);
        }

        if (!lostRinging) {
            lostRinging = true;
            acquireShortWakeLock();
            startAlarmAudio();
            if (!sosRinging) {
                startRepeatingVibration(LOST_VIBRATION_PATTERN);
            }
        }
    }

    public void silenceLostAlarm() {
        lostRinging = false;
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_LOST_ID);
        }
        if (!sosRinging && !testAlarmActive) {
            stopAlarmAudioAndVibration();
            releaseWakeLock();
        }
    }

    public void startOrUpdateSosAlarm(String sendersSummary) {
        mainHandler.removeCallbacks(stopTestAlarmRunnable);
        testAlarmActive = false;

        Notification notification = buildSosNotification("SOS from " + sendersSummary);
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_SOS_ID, notification);
        }

        if (!sosRinging) {
            sosRinging = true;
            acquireShortWakeLock();
            startAlarmAudio();
            startRepeatingVibration(SOS_VIBRATION_PATTERN);
        }
    }

    public void silenceSosAlarm() {
        sosRinging = false;
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_SOS_ID);
        }
        if (lostRinging) {
            startRepeatingVibration(LOST_VIBRATION_PATTERN);
        } else if (!testAlarmActive) {
            stopAlarmAudioAndVibration();
            releaseWakeLock();
        }
    }

    public void triggerFarAlert(int memberId) {
        long now = SystemClock.elapsedRealtime();
        Long previous = lastFarAlertElapsedMs.get(memberId);
        if (previous != null && now - previous < FAR_ALERT_COOLDOWN_MS) {
            return;
        }
        lastFarAlertElapsedMs.put(memberId, now);

        if (!lostRinging && !sosRinging) {
            vibrateOnce(FAR_VIBRATION_PATTERN);
        }

        if (notificationManager != null) {
            Intent openIntent = new Intent(appContext, MainActivity.class);
            openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent contentPending = PendingIntent.getActivity(
                    appContext,
                    10,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification notification = new NotificationCompat.Builder(appContext, CHANNEL_FAR_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle(appContext.getString(R.string.app_name))
                    .setContentText("Member #" + memberId + " moved far")
                    .setContentIntent(contentPending)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(false)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .build();
            notificationManager.notify(NOTIFICATION_FAR_ID, notification);
        }
    }

    public void triggerBluetoothOffWarning() {
        if (!lostRinging && !sosRinging) {
            vibrateOnce(FAR_VIBRATION_PATTERN);
        }
        if (notificationManager == null) {
            return;
        }
        Intent openIntent = new Intent(appContext, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPending = PendingIntent.getActivity(
                appContext,
                11,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification notification = new NotificationCompat.Builder(appContext, CHANNEL_FAR_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(appContext.getString(R.string.alert_bt_off_title))
                .setContentText(appContext.getString(R.string.alert_bt_off_body))
                .setContentIntent(contentPending)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build();
        notificationManager.notify(NOTIFICATION_BT_OFF_ID, notification);
    }

    public void clearBluetoothOffWarning() {
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_BT_OFF_ID);
        }
    }

    /** Short 3-second preview so users verify alarm volume and vibration before entering a crowd. */
    public void startTestAlarm() {
        if (lostRinging || sosRinging) {
            return;
        }
        testAlarmActive = true;
        startAlarmAudio();
        startRepeatingVibration(LOST_VIBRATION_PATTERN);
        mainHandler.removeCallbacks(stopTestAlarmRunnable);
        mainHandler.postDelayed(stopTestAlarmRunnable, TEST_ALARM_DURATION_MS);
    }

    public void stopTestAlarm() {
        mainHandler.removeCallbacks(stopTestAlarmRunnable);
        if (!testAlarmActive) {
            return;
        }
        testAlarmActive = false;
        if (!lostRinging && !sosRinging) {
            stopAlarmAudioAndVibration();
        }
    }

    public void clearAll() {
        mainHandler.removeCallbacks(stopTestAlarmRunnable);
        testAlarmActive = false;
        lostRinging = false;
        sosRinging = false;
        stopAlarmAudioAndVibration();
        releaseWakeLock();
        clearBluetoothOffWarning();
        if (notificationManager != null) {
            notificationManager.cancel(NOTIFICATION_LOST_ID);
            notificationManager.cancel(NOTIFICATION_SOS_ID);
            notificationManager.cancel(NOTIFICATION_FAR_ID);
        }
        lastFarAlertElapsedMs.clear();
    }

    private void startAlarmAudio() {
        stopAlarmAudioOnly();
        Uri alarmUri = resolveAlarmUri();
        if (alarmUri == null) {
            return;
        }

        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        requestAlarmAudioFocus(attrs);

        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(attrs);
            mediaPlayer.setDataSource(appContext, alarmUri);
            mediaPlayer.setLooping(true);
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                stopAlarmAudioOnly();
                return true;
            });
            mediaPlayer.prepare();
            mediaPlayer.start();
        } catch (Exception e) {
            stopAlarmAudioOnly();
        }
    }

    private void stopAlarmAudioAndVibration() {
        stopAlarmAudioOnly();
        if (vibrator != null) {
            vibrator.cancel();
        }
    }

    private void stopAlarmAudioOnly() {
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.stop();
                }
            } catch (IllegalStateException ignored) {
            }
            try {
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        abandonAlarmAudioFocus();
    }

    private void requestAlarmAudioFocus(AudioAttributes attrs) {
        if (audioManager == null) {
            return;
        }
        audioFocusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(change -> { })
                .build();
        audioManager.requestAudioFocus(audioFocusRequest);
    }

    private void abandonAlarmAudioFocus() {
        if (audioManager != null && audioFocusRequest != null) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest);
            audioFocusRequest = null;
        }
    }

    private void startRepeatingVibration(long[] pattern) {
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            VibrationAttributes vAttrs = new VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build();
            vibrator.vibrate(effect, vAttrs);
        } else {
            AudioAttributes aAttrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .build();
            vibrator.vibrate(effect, aAttrs);
        }
    }

    private void vibrateOnce(long[] pattern) {
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, -1);
        vibrator.vibrate(effect);
    }

    private void acquireShortWakeLock() {
        if (powerManager == null) {
            return;
        }
        releaseWakeLock();
        wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "lostinthecloudalram:lost_alarm");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);
    }

    private void releaseWakeLock() {
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) {
                    wakeLock.release();
                }
            } catch (RuntimeException ignored) {
            }
            wakeLock = null;
        }
    }

    private Notification buildLostNotification(String text) {
        Intent openIntent = new Intent(appContext, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPending = PendingIntent.getActivity(
                appContext,
                20,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent snoozeIntent = new Intent(appContext, TetherService.class);
        snoozeIntent.setAction(TetherService.ACTION_SNOOZE_ALARM);
        PendingIntent snoozePending = PendingIntent.getService(
                appContext,
                21,
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent ackIntent = new Intent(appContext, TetherService.class);
        ackIntent.setAction(TetherService.ACTION_ACK_ALARM);
        PendingIntent ackPending = PendingIntent.getService(
                appContext,
                22,
                ackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(appContext, CHANNEL_LOST_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(appContext.getString(R.string.alert_lost_title))
                .setContentText(text)
                .setContentIntent(contentPending)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, appContext.getString(R.string.btn_snooze_1m), snoozePending)
                .addAction(0, appContext.getString(R.string.btn_ack_alarm), ackPending)
                .build();
    }

    private Notification buildSosNotification(String text) {
        Intent openIntent = new Intent(appContext, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPending = PendingIntent.getActivity(
                appContext,
                30,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent ackIntent = new Intent(appContext, TetherService.class);
        ackIntent.setAction(TetherService.ACTION_ACK_SOS);
        PendingIntent ackPending = PendingIntent.getService(
                appContext,
                31,
                ackIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(appContext, CHANNEL_SOS_ID)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(appContext.getString(R.string.alert_sos_title))
                .setContentText(text)
                .setContentIntent(contentPending)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, appContext.getString(R.string.btn_ack_sos), ackPending)
                .build();
    }

    private void createChannels() {
        if (notificationManager == null) {
            return;
        }
        NotificationChannel sosChannel = new NotificationChannel(
                CHANNEL_SOS_ID,
                appContext.getString(R.string.channel_sos_name),
                NotificationManager.IMPORTANCE_HIGH);
        sosChannel.setDescription(appContext.getString(R.string.channel_sos_desc));
        sosChannel.enableVibration(true);
        sosChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        sosChannel.setSound(null, null);
        notificationManager.createNotificationChannel(sosChannel);

        NotificationChannel lostChannel = new NotificationChannel(
                CHANNEL_LOST_ID,
                appContext.getString(R.string.channel_lost_name),
                NotificationManager.IMPORTANCE_HIGH);
        lostChannel.setDescription(appContext.getString(R.string.channel_lost_desc));
        lostChannel.enableVibration(true);
        lostChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        // Audio is driven explicitly via USAGE_ALARM MediaPlayer so silent/vibrate handling stays predictable.
        lostChannel.setSound(null, null);
        notificationManager.createNotificationChannel(lostChannel);

        NotificationChannel farChannel = new NotificationChannel(
                CHANNEL_FAR_ID,
                appContext.getString(R.string.channel_far_name),
                NotificationManager.IMPORTANCE_DEFAULT);
        farChannel.setDescription(appContext.getString(R.string.channel_far_desc));
        farChannel.setSound(null, null);
        notificationManager.createNotificationChannel(farChannel);
    }

    private Uri resolveAlarmUri() {
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (uri == null) {
            uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        }
        if (uri == null) {
            uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }
        return uri;
    }

    private static Vibrator resolveVibrator(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm =
                    (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
    }

    private static String formatMemberList(List<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return "Group member";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('#').append(ids.get(i));
        }
        return sb.toString();
    }
}
