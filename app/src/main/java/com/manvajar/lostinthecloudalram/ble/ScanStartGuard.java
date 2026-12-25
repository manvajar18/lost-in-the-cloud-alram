package com.manvajar.lostinthecloudalram.ble;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Pure-Java guard preventing rapid BLE scan restarts that trigger Android's
 * throttling limit (5 scan starts per 30 seconds).
 *
 * <p>Uses a conservative cap of 4 starts per 30-second window plus a 2-second minimum spacing.
 */
public final class ScanStartGuard {

    public static final long WINDOW_MS = 30_000L;
    public static final int MAX_STARTS_IN_WINDOW = 4;
    public static final long MIN_INTERVAL_MS = 2_000L;

    private final Deque<Long> startTimestamps = new ArrayDeque<>();
    private final long windowMs;
    private final int maxStarts;
    private final long minIntervalMs;

    public ScanStartGuard() {
        this(WINDOW_MS, MAX_STARTS_IN_WINDOW, MIN_INTERVAL_MS);
    }

    public ScanStartGuard(long windowMs, int maxStarts, long minIntervalMs) {
        this.windowMs = windowMs;
        this.maxStarts = maxStarts;
        this.minIntervalMs = minIntervalMs;
    }

    public synchronized boolean canStart(long nowElapsedMs) {
        return remainingCooldownMs(nowElapsedMs) == 0L;
    }

    public synchronized long remainingCooldownMs(long nowElapsedMs) {
        prune(nowElapsedMs);
        long intervalWait = 0L;
        if (!startTimestamps.isEmpty()) {
            long lastStart = startTimestamps.peekLast();
            long elapsed = nowElapsedMs - lastStart;
            if (elapsed < minIntervalMs) {
                intervalWait = minIntervalMs - elapsed;
            }
        }
        long windowWait = 0L;
        if (startTimestamps.size() >= maxStarts) {
            long oldest = startTimestamps.peekFirst();
            long elapsed = nowElapsedMs - oldest;
            if (elapsed < windowMs) {
                windowWait = windowMs - elapsed;
            }
        }
        return Math.max(intervalWait, windowWait);
    }

    public synchronized void recordStart(long nowElapsedMs) {
        prune(nowElapsedMs);
        startTimestamps.addLast(nowElapsedMs);
    }

    private void prune(long nowElapsedMs) {
        while (!startTimestamps.isEmpty()) {
            long oldest = startTimestamps.peekFirst();
            if (nowElapsedMs - oldest >= windowMs) {
                startTimestamps.removeFirst();
            } else {
                break;
            }
        }
    }
}
