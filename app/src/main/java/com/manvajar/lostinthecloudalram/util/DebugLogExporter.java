package com.manvajar.lostinthecloudalram.util;

import android.content.Context;

import com.manvajar.lostinthecloudalram.ble.MemberStatus;
import com.manvajar.lostinthecloudalram.ble.MemberTransition;
import com.manvajar.lostinthecloudalram.ble.PacketCodec;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Writes local CSV field-test logs (raw RSSI, Kalman-filtered RSSI, trend, state transitions, and
 * tester notes) inside app-private storage so no storage permissions or internet are required.
 *
 * <p>Files are stored under {@code filesDir/debug_logs/} and excluded from Git via {@code .gitignore}.
 */
public final class DebugLogExporter {

    private static final String DIR_NAME = "debug_logs";
    private static final String CSV_HEADER =
            "wall_time,elapsed_ms,event,group_code,self_member,member_id,raw_rssi_dbm,"
                    + "filtered_rssi_dbm,trend_dbm,state,sos,seq,note";

    private final File logDir;
    private final ExecutorService writerExecutor = Executors.newSingleThreadExecutor();
    private final AtomicLong rowCount = new AtomicLong(0L);

    private volatile boolean logging;
    private volatile String activeFilePath = "";
    private BufferedWriter writer;
    private String groupCode = "";
    private int selfMemberId;

    public DebugLogExporter(Context context) {
        this.logDir = new File(context.getApplicationContext().getFilesDir(), DIR_NAME);
    }

    public boolean startSession(int groupId, int selfMemberId) {
        if (logging) {
            return true;
        }
        String code = PacketCodec.formatGroupCode(groupId);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File file = new File(logDir, "tether_" + code + "_m" + selfMemberId + "_" + stamp + ".csv");

        rowCount.set(0L);
        activeFilePath = file.getAbsolutePath();
        logging = true;

        writerExecutor.execute(() -> {
            try {
                if (!logDir.exists() && !logDir.mkdirs()) {
                    logging = false;
                    activeFilePath = "";
                    return;
                }
                writer = new BufferedWriter(new FileWriter(file, false));
                this.groupCode = code;
                this.selfMemberId = selfMemberId;
                writer.write(CSV_HEADER);
                writer.newLine();
                writer.flush();
            } catch (IOException e) {
                logging = false;
                activeFilePath = "";
                closeQuietly();
            }
        });
        return true;
    }

    public void logPacket(MemberStatus status, long nowElapsedMs) {
        if (!logging || status == null) {
            return;
        }
        String wall = formatWallTime();
        String line = String.format(
                Locale.US,
                "%s,%d,PACKET,%s,%d,%d,%d,%.2f,%.2f,%s,%d,%d,",
                wall,
                nowElapsedMs,
                groupCode,
                selfMemberId,
                status.getMemberId(),
                status.getRawRssiDbm(),
                status.getFilteredRssiDbm(),
                status.getTrendDbm(),
                status.getState().name(),
                status.isSos() ? 1 : 0,
                status.getLastSequence());
        enqueueLine(line, false);
    }

    public void logTransition(MemberTransition transition) {
        if (!logging || transition == null) {
            return;
        }
        String wall = formatWallTime();
        String note = transition.getPreviousState().name() + "->" + transition.getNewState().name();
        String line = String.format(
                Locale.US,
                "%s,%d,TRANSITION,%s,%d,%d,%d,%.2f,,%s,,,%s",
                wall,
                transition.getElapsedMs(),
                groupCode,
                selfMemberId,
                transition.getMemberId(),
                transition.getRawRssiDbm(),
                transition.getFilteredRssiDbm(),
                transition.getNewState().name(),
                note);
        enqueueLine(line, true);
    }

    public void logNote(String note, long nowElapsedMs) {
        if (!logging || note == null) {
            return;
        }
        String safe = sanitizeCsvField(note);
        String line = String.format(
                Locale.US,
                "%s,%d,NOTE,%s,%d,,,,,,,,%s",
                formatWallTime(),
                nowElapsedMs,
                groupCode,
                selfMemberId,
                safe);
        enqueueLine(line, true);
    }

    /** Neutralizes delimiters, newlines, and spreadsheet formula injection (CWE-1236). */
    public static String sanitizeCsvField(String raw) {
        if (raw == null) {
            return "";
        }
        String safe = raw.replace(",", ";")
                .replace("\n", " ")
                .replace("\r", " ")
                .replace("\t", " ")
                .trim();
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                safe = "'" + safe;
            }
        }
        return safe;
    }

    /** Deletes all app-private CSV field-test logs (DPDP Act §12 right to erasure). */
    public static int deleteAllLogs(Context context) {
        File dir = new File(context.getApplicationContext().getFilesDir(), DIR_NAME);
        File[] files = dir.listFiles();
        if (files == null) {
            return 0;
        }
        int deleted = 0;
        for (File f : files) {
            if (f.isFile() && f.delete()) {
                deleted++;
            }
        }
        return deleted;
    }

    public void stopSession() {
        if (!logging) {
            return;
        }
        logging = false;
        writerExecutor.execute(this::closeQuietly);
    }

    public void shutdown() {
        logging = false;
        writerExecutor.execute(this::closeQuietly);
        writerExecutor.shutdown();
    }

    public boolean isLogging() {
        return logging;
    }

    public String getActiveFilePath() {
        return activeFilePath;
    }

    public long getLoggedRowCount() {
        return rowCount.get();
    }

    private void enqueueLine(String line, boolean flushImmediately) {
        writerExecutor.execute(() -> {
            if (writer == null) {
                return;
            }
            try {
                writer.write(line);
                writer.newLine();
                long count = rowCount.incrementAndGet();
                if (flushImmediately || count % 5L == 0L) {
                    writer.flush();
                }
            } catch (IOException e) {
                logging = false;
                closeQuietly();
            }
        });
    }

    private void closeQuietly() {
        if (writer != null) {
            try {
                writer.flush();
                writer.close();
            } catch (IOException ignored) {
            }
            writer = null;
        }
    }

    private static String formatWallTime() {
        return new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS", Locale.US).format(new Date());
    }
}
