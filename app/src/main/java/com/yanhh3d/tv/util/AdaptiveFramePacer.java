package com.yanhh3d.tv.util;

/**
 * Smooths MediaCodec video release timestamps when the platform Display refresh rate
 * disagrees with the actual panel VSYNC period (e.g. Display reports 60 Hz while TV
 * hardware VSYNC runs at 50 Hz / 20 ms, causing ExoPlayer's VideoFrameReleaseHelper to
 * introduce 33.3 ms / 50 ms quantization judder that beats into 20 ms / 60 ms stutter).
 *
 * <p>Uses zero per-frame allocations on the playback hot path.
 */
public final class AdaptiveFramePacer {

    private static final long MS_TO_NS = 1_000_000L;
    private static final long MAX_CONSECUTIVE_PTS_DELTA_US = 250_000L;
    private static final long REANCHOR_DRIFT_THRESHOLD_NS = 45L * MS_TO_NS;
    private static final long MAX_TARGET_DEVIATION_NS = 22L * MS_TO_NS;
    private static final long MIN_RENDER_DELTA_NS = 10L * MS_TO_NS;
    private static final long MAX_RENDER_DELTA_NS = 120L * MS_TO_NS;
    private static final long PERIOD_LOCK_RESIDUAL_NS = 2_200_000L;
    private static final long DISPLAY_MATCH_TOLERANCE_NS = 1_500_000L;
    private static final int MIN_DELTAS_FOR_PERIOD_LOCK = 10;
    private static final int SENT_RING_SIZE = 64;

    private static final long[] CANDIDATE_PERIODS_NS = {
            8_333_333L,  // 120.000 Hz
            8_341_667L,  // 119.880 Hz
            16_666_667L, // 60.000 Hz
            16_683_333L, // 59.940 Hz
            20_000_000L, // 50.000 Hz
            20_833_333L, // 48.000 Hz
            41_666_667L, // 24.000 Hz
            41_708_375L  // 23.976 Hz
    };

    private volatile long reportedDisplayPeriodNs;
    private final long[] sentPtsUs = new long[SENT_RING_SIZE];
    private final long[] sentTargetNs = new long[SENT_RING_SIZE];
    private final double[] candidateResidualNs = new double[CANDIDATE_PERIODS_NS.length];

    private int sentRingCursor = 0;
    private boolean anchored = false;
    private long prevPtsUs = Long.MIN_VALUE;
    private float lastSpeed = 1.0f;
    private long smoothBaseNs = 0L;
    private float formatFrameRate = -1f;

    private long prevRenderedNs = Long.MIN_VALUE;
    private int renderedDeltaCount = 0;
    private long measuredHwPeriodNs = -1L;
    private boolean displayMismatchDetected = false;
    private boolean displayMatchConfirmed = false;
    private long phaseOffsetNs = 0L;
    private int validMarginSamples = 0;

    public AdaptiveFramePacer(float reportedDisplayRefreshHz) {
        if (reportedDisplayRefreshHz > 10f && reportedDisplayRefreshHz < 300f) {
            this.reportedDisplayPeriodNs = Math.round(1_000_000_000.0d / reportedDisplayRefreshHz);
        } else {
            this.reportedDisplayPeriodNs = 16_666_667L;
        }
        resetState(false);
    }

    public synchronized void reset() {
        resetState(true);
    }

    private void resetState(boolean keepMeasuredHwTiming) {
        anchored = false;
        prevPtsUs = Long.MIN_VALUE;
        lastSpeed = 1.0f;
        smoothBaseNs = 0L;
        prevRenderedNs = Long.MIN_VALUE;
        for (int i = 0; i < SENT_RING_SIZE; i++) {
            sentPtsUs[i] = Long.MIN_VALUE;
            sentTargetNs[i] = 0L;
        }
        if (!keepMeasuredHwTiming) {
            formatFrameRate = -1f;
            renderedDeltaCount = 0;
            measuredHwPeriodNs = -1L;
            displayMismatchDetected = false;
            displayMatchConfirmed = false;
            phaseOffsetNs = 0L;
            validMarginSamples = 0;
            for (int i = 0; i < candidateResidualNs.length; i++) {
                candidateResidualNs[i] = 4_000_000.0d;
            }
        }
    }

    public synchronized void onFormatFrameRate(float frameRate) {
        this.formatFrameRate = frameRate;
    }

    public synchronized float getFormatFrameRate() {
        return formatFrameRate;
    }

    public synchronized void updateReportedDisplayRefreshHz(float refreshHz) {
        if (refreshHz > 10f && refreshHz < 300f) {
            this.reportedDisplayPeriodNs = Math.round(1_000_000_000.0d / refreshHz);
            if (measuredHwPeriodNs > 0L) {
                if (isPeriodCompatibleWithDisplay(measuredHwPeriodNs, reportedDisplayPeriodNs)) {
                    displayMatchConfirmed = true;
                    displayMismatchDetected = false;
                } else {
                    displayMatchConfirmed = false;
                    displayMismatchDetected = true;
                }
            }
        }
    }

    static boolean isPeriodCompatibleWithDisplay(long hwPeriodNs, long displayPeriodNs) {
        if (hwPeriodNs <= 0L || displayPeriodNs <= 0L) {
            return false;
        }
        long diff = Math.abs(hwPeriodNs - displayPeriodNs);
        if (diff <= DISPLAY_MATCH_TOLERANCE_NS) {
            return true;
        }
        // Handle 120Hz / 48Hz integer multiples (e.g., 24fps or 60fps on 120Hz panel)
        long larger = Math.max(hwPeriodNs, displayPeriodNs);
        long smaller = Math.min(hwPeriodNs, displayPeriodNs);
        long ratio = Math.round((double) larger / smaller);
        if (ratio >= 2L && ratio <= 5L) {
            long multipleErr = Math.abs(larger - (smaller * ratio));
            return multipleErr <= (DISPLAY_MATCH_TOLERANCE_NS * ratio);
        }
        return false;
    }

    public synchronized long getMeasuredHwPeriodNs() {
        return measuredHwPeriodNs;
    }

    public synchronized boolean isMismatchDetected() {
        return displayMismatchDetected;
    }

    public synchronized long getPhaseOffsetNs() {
        return phaseOffsetNs;
    }

    public synchronized int getValidMarginSamples() {
        return validMarginSamples;
    }

    public synchronized void onFrameRendered(long presentationTimeUs, long renderedNanoTimeNs) {
        if (renderedNanoTimeNs <= 0L) {
            return;
        }
        if (prevRenderedNs != Long.MIN_VALUE && renderedNanoTimeNs > prevRenderedNs) {
            long deltaNs = renderedNanoTimeNs - prevRenderedNs;
            if (deltaNs >= MIN_RENDER_DELTA_NS && deltaNs <= MAX_RENDER_DELTA_NS) {
                updatePeriodDetector(deltaNs);
            }
        }
        prevRenderedNs = renderedNanoTimeNs;

        long targetSentNs = lookupSentTarget(presentationTimeUs);
        if (targetSentNs <= 0L) {
            return;
        }
        long marginNs = renderedNanoTimeNs - targetSentNs;
        // Ignore echoed desired timestamps or decode-only callbacks with near-zero/negative margin.
        if (marginNs > 500_000L && marginNs < 65L * MS_TO_NS) {
            validMarginSamples++;
            long periodNs = measuredHwPeriodNs > 0L ? measuredHwPeriodNs : 20_000_000L;
            if (!displayMatchConfirmed) {
                long phaseInPeriod = marginNs % periodNs;
                long idealMargin = periodNs / 2L;
                long phaseError = phaseInPeriod - idealMargin;
                long step = phaseError / 10L;
                long maxPhase = (periodNs / 2L) + (2L * MS_TO_NS);
                long nextOffset = phaseOffsetNs + step;
                if (nextOffset > maxPhase) {
                    nextOffset = maxPhase;
                } else if (nextOffset < -maxPhase) {
                    nextOffset = -maxPhase;
                }
                phaseOffsetNs = nextOffset;
            }
        }
    }

    public synchronized long adjustReleaseTimeNs(
            long presentationTimeUs,
            long exoReleaseTimeNs,
            float playbackSpeed,
            long nowNs) {
        float speed = (playbackSpeed > 0.1f && playbackSpeed < 8.0f) ? playbackSpeed : 1.0f;

        if (!anchored
                || presentationTimeUs <= prevPtsUs
                || (presentationTimeUs - prevPtsUs) > MAX_CONSECUTIVE_PTS_DELTA_US
                || Math.abs(speed - lastSpeed) > 0.01f) {
            anchored = true;
            prevPtsUs = presentationTimeUs;
            lastSpeed = speed;
            smoothBaseNs = exoReleaseTimeNs;
            recordSentTarget(presentationTimeUs, exoReleaseTimeNs);
            return exoReleaseTimeNs;
        }

        long dtPtsUs = presentationTimeUs - prevPtsUs;
        long dtNs = Math.round((dtPtsUs * 1000.0d) / speed);
        long predictedNs = smoothBaseNs + dtNs;
        long errNs = exoReleaseTimeNs - predictedNs;

        if (Math.abs(errNs) > REANCHOR_DRIFT_THRESHOLD_NS) {
            prevPtsUs = presentationTimeUs;
            lastSpeed = speed;
            smoothBaseNs = exoReleaseTimeNs;
            recordSentTarget(presentationTimeUs, exoReleaseTimeNs);
            return exoReleaseTimeNs;
        }

        prevPtsUs = presentationTimeUs;
        lastSpeed = speed;
        // Very low PLL gain cancels ExoPlayer's 60 Hz +/-8.3 ms sawtooth while tracking AV clock drift.
        smoothBaseNs = predictedNs + (errNs / 32L);

        // If hardware VSYNC was positively verified to match the reported display refresh rate,
        // preserve stock ExoPlayer VSYNC alignment.
        if (displayMatchConfirmed) {
            recordSentTarget(presentationTimeUs, exoReleaseTimeNs);
            return exoReleaseTimeNs;
        }

        long targetNs = smoothBaseNs + phaseOffsetNs;
        long minBound = exoReleaseTimeNs - MAX_TARGET_DEVIATION_NS;
        long maxBound = exoReleaseTimeNs + MAX_TARGET_DEVIATION_NS;
        if (targetNs < minBound) {
            targetNs = minBound;
        } else if (targetNs > maxBound) {
            targetNs = maxBound;
        }
        if (exoReleaseTimeNs >= nowNs - (10L * MS_TO_NS) && targetNs < nowNs - (10L * MS_TO_NS)) {
            targetNs = nowNs - (5L * MS_TO_NS);
        }

        recordSentTarget(presentationTimeUs, targetNs);
        return targetNs;
    }

    private void updatePeriodDetector(long deltaNs) {
        renderedDeltaCount++;
        for (int i = 0; i < CANDIDATE_PERIODS_NS.length; i++) {
            long p = CANDIDATE_PERIODS_NS[i];
            long rem = deltaNs % p;
            long err = Math.min(rem, p - rem);
            candidateResidualNs[i] = candidateResidualNs[i] * 0.85d + err * 0.15d;
        }
        if (renderedDeltaCount < MIN_DELTAS_FOR_PERIOD_LOCK) {
            return;
        }
        int bestIdx = 0;
        double bestErr = candidateResidualNs[0];
        for (int i = 1; i < CANDIDATE_PERIODS_NS.length; i++) {
            if (candidateResidualNs[i] < bestErr) {
                bestErr = candidateResidualNs[i];
                bestIdx = i;
            }
        }
        if (bestErr <= PERIOD_LOCK_RESIDUAL_NS) {
            measuredHwPeriodNs = CANDIDATE_PERIODS_NS[bestIdx];
            if (isPeriodCompatibleWithDisplay(measuredHwPeriodNs, reportedDisplayPeriodNs)) {
                displayMatchConfirmed = true;
                displayMismatchDetected = false;
            } else {
                displayMatchConfirmed = false;
                displayMismatchDetected = true;
            }
        }
    }

    private void recordSentTarget(long ptsUs, long targetNs) {
        sentPtsUs[sentRingCursor] = ptsUs;
        sentTargetNs[sentRingCursor] = targetNs;
        sentRingCursor = (sentRingCursor + 1) % SENT_RING_SIZE;
    }

    private long lookupSentTarget(long ptsUs) {
        for (int i = 0; i < SENT_RING_SIZE; i++) {
            int idx = (sentRingCursor - 1 - i + SENT_RING_SIZE) % SENT_RING_SIZE;
            if (sentPtsUs[idx] == ptsUs) {
                return sentTargetNs[idx];
            }
        }
        return -1L;
    }
}
