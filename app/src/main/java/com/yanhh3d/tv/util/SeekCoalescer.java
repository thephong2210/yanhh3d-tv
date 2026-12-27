package com.yanhh3d.tv.util;

/**
 * Pure helper that coalesces rapid TV D-pad seek presses with progressive step acceleration
 * (10s for first 3 taps, 20s for taps 4-6, 30s beyond) and safe duration clamping.
 */
public final class SeekCoalescer {

    public static final long BASE_STEP_MS = 10_000L;
    public static final long MID_STEP_MS = 20_000L;
    public static final long FAST_STEP_MS = 30_000L;
    public static final long END_GUARD_MS = 1_000L;

    private long baseMs = -1L;
    private long deltaMs = 0L;
    private int consecutiveCount = 0;
    private boolean lastForward = true;

    public boolean hasPendingSeek() {
        return baseMs >= 0L;
    }

    public long getDeltaMs() {
        return deltaMs;
    }

    public void reset() {
        baseMs = -1L;
        deltaMs = 0L;
        consecutiveCount = 0;
        lastForward = true;
    }

    public long step(long currentPosMs, long durationMs, boolean forward) {
        if (baseMs < 0L) {
            baseMs = Math.max(0L, currentPosMs);
            deltaMs = 0L;
            consecutiveCount = 0;
            lastForward = forward;
        } else if (lastForward != forward) {
            consecutiveCount = 0;
            lastForward = forward;
        }
        consecutiveCount++;
        long stepSize;
        if (consecutiveCount <= 3) {
            stepSize = BASE_STEP_MS;
        } else if (consecutiveCount <= 6) {
            stepSize = MID_STEP_MS;
        } else {
            stepSize = FAST_STEP_MS;
        }
        deltaMs += forward ? stepSize : -stepSize;
        long target = clampTarget(baseMs + deltaMs, durationMs);
        deltaMs = target - baseMs;
        return target;
    }

    public long consumeTarget(long durationMs) {
        if (baseMs < 0L) {
            return -1L;
        }
        long target = clampTarget(baseMs + deltaMs, durationMs);
        reset();
        return target;
    }

    private static long clampTarget(long rawTarget, long durationMs) {
        long target = Math.max(0L, rawTarget);
        if (durationMs > 0L) {
            long maxTarget = Math.max(0L, durationMs - END_GUARD_MS);
            if (target > maxTarget) {
                target = maxTarget;
            }
        }
        return target;
    }
}
