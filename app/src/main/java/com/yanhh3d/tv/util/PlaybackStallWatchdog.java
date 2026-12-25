package com.yanhh3d.tv.util;

/**
 * Pure state machine monitoring initial 4K playback health via OS audio playback activity.
 * Triggers automatic 1080p downgrade when 4K stalls during initialization or early playback,
 * while ignoring user-initiated pauses.
 */
public final class PlaybackStallWatchdog {

    public static final long STARTUP_TIMEOUT_MS = 18_000L;
    public static final long MONITOR_WINDOW_MS = 60_000L;
    public static final long STABLE_AUDIO_MIN_MS = 1_500L;
    public static final long MIN_DROP_DURATION_MS = 2_000L;
    public static final int MAX_STALL_DROPS = 3;
    public static final long MAX_TOTAL_STALL_MS = 12_000L;

    public enum Decision {
        NONE,
        DOWNGRADE_STARTUP_STALL,
        DOWNGRADE_REBUFFER_STALL,
        MONITORING_FINISHED
    }

    private boolean active = false;
    private boolean triggered = false;
    private boolean userPaused = false;
    private boolean audioActive = false;
    private boolean hasStableAudioStarted = false;
    private boolean currentStopCounted = false;

    private long mountTimeMs = 0L;
    private long pauseStartedMs = -1L;
    private long audioActiveSinceMs = -1L;
    private long currentStopStartMs = -1L;
    private long accumulatedStallMs = 0L;
    private int stallDropCount = 0;

    public void reset() {
        active = false;
        triggered = false;
        userPaused = false;
        audioActive = false;
        hasStableAudioStarted = false;
        currentStopCounted = false;
        mountTimeMs = 0L;
        pauseStartedMs = -1L;
        audioActiveSinceMs = -1L;
        currentStopStartMs = -1L;
        accumulatedStallMs = 0L;
        stallDropCount = 0;
    }

    public void start(long nowMs, boolean initialAudioActive) {
        reset();
        active = true;
        mountTimeMs = nowMs;
        if (initialAudioActive) {
            audioActive = true;
            audioActiveSinceMs = nowMs;
        }
    }

    public boolean isActive() {
        return active && !triggered;
    }

    public boolean hasStableAudioStarted() {
        return hasStableAudioStarted;
    }

    public int getStallDropCount() {
        return stallDropCount;
    }

    public long getAccumulatedStallMs() {
        return accumulatedStallMs;
    }

    public void setUserPaused(boolean paused, long nowMs) {
        if (!active || triggered || userPaused == paused) {
            return;
        }
        if (paused) {
            if (audioActive && !hasStableAudioStarted && audioActiveSinceMs >= 0L
                    && (nowMs - audioActiveSinceMs) >= STABLE_AUDIO_MIN_MS) {
                hasStableAudioStarted = true;
            }
            userPaused = true;
            pauseStartedMs = nowMs;
            currentStopStartMs = -1L;
            currentStopCounted = false;
        } else {
            userPaused = false;
            if (pauseStartedMs >= 0L && nowMs > pauseStartedMs) {
                mountTimeMs += (nowMs - pauseStartedMs);
            }
            pauseStartedMs = -1L;
            currentStopCounted = false;
            if (audioActive) {
                audioActiveSinceMs = nowMs;
                currentStopStartMs = -1L;
            } else {
                audioActiveSinceMs = -1L;
                currentStopStartMs = hasStableAudioStarted ? nowMs : -1L;
            }
        }
    }

    public Decision onAudioStateChanged(boolean isAudioActive, long nowMs) {
        if (!active || triggered) {
            return Decision.NONE;
        }
        if (audioActive == isAudioActive) {
            return evaluate(nowMs);
        }
        if (isAudioActive) {
            audioActive = true;
            audioActiveSinceMs = nowMs;
            if (!userPaused && hasStableAudioStarted && currentStopStartMs >= 0L) {
                long stopDur = Math.max(0L, nowMs - currentStopStartMs);
                if (stopDur >= MIN_DROP_DURATION_MS) {
                    accumulatedStallMs += stopDur;
                    if (!currentStopCounted) {
                        stallDropCount++;
                    }
                }
            }
            currentStopStartMs = -1L;
            currentStopCounted = false;
        } else {
            if (!userPaused && audioActiveSinceMs >= 0L && (nowMs - audioActiveSinceMs) >= STABLE_AUDIO_MIN_MS) {
                hasStableAudioStarted = true;
            }
            audioActive = false;
            audioActiveSinceMs = -1L;
            if (!userPaused && hasStableAudioStarted) {
                currentStopStartMs = nowMs;
                currentStopCounted = false;
            }
        }
        return evaluate(nowMs);
    }

    public Decision evaluate(long nowMs) {
        if (!active || triggered || userPaused) {
            return Decision.NONE;
        }

        if (audioActive && !hasStableAudioStarted && audioActiveSinceMs >= 0L
                && (nowMs - audioActiveSinceMs) >= STABLE_AUDIO_MIN_MS) {
            hasStableAudioStarted = true;
        }

        long elapsedSinceMount = Math.max(0L, nowMs - mountTimeMs);

        if (!hasStableAudioStarted) {
            boolean waitingForStartupStability = audioActive
                    && elapsedSinceMount < (STARTUP_TIMEOUT_MS + STABLE_AUDIO_MIN_MS);
            if (elapsedSinceMount >= STARTUP_TIMEOUT_MS && !waitingForStartupStability) {
                triggered = true;
                active = false;
                return Decision.DOWNGRADE_STARTUP_STALL;
            }
            return Decision.NONE;
        }

        long inFlightStallMs = 0L;
        if (!audioActive && currentStopStartMs >= 0L) {
            long stopDur = Math.max(0L, nowMs - currentStopStartMs);
            if (stopDur >= MIN_DROP_DURATION_MS) {
                inFlightStallMs = stopDur;
                if (!currentStopCounted) {
                    stallDropCount++;
                    currentStopCounted = true;
                }
            }
        }

        long totalStallMs = accumulatedStallMs + inFlightStallMs;
        if (stallDropCount >= MAX_STALL_DROPS || totalStallMs >= MAX_TOTAL_STALL_MS) {
            triggered = true;
            active = false;
            return Decision.DOWNGRADE_REBUFFER_STALL;
        }

        if (elapsedSinceMount >= MONITOR_WINDOW_MS) {
            active = false;
            return Decision.MONITORING_FINISHED;
        }
        return Decision.NONE;
    }
}
