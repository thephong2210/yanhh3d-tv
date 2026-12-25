package com.yanhh3d.tv.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdaptiveFramePacerTest {

    @Test
    public void cancels60HzQuantizationSawtoothFor25FpsVideo() {
        AdaptiveFramePacer pacer = new AdaptiveFramePacer(60.000004f);

        long baseNow = 50_000_000_000L;
        long vsyncPeriod60Hz = 16_666_667L;
        long vsyncOrigin = baseNow;

        long[] pacedDeltas = new long[49];
        long prevPaced = 0L;

        for (int i = 0; i < 50; i++) {
            long ptsUs = i * 40_000L; // 25 fps
            long idealNs = baseNow + 25_000_000L + (i * 40_000_000L);
            // Simulate ExoPlayer VideoFrameReleaseHelper snapping 40ms frames onto 16.67ms VSYNC grid
            long k = Math.round((idealNs - vsyncOrigin) / (double) vsyncPeriod60Hz);
            long exoSnappedNs = vsyncOrigin + k * vsyncPeriod60Hz - 13_333_333L;
            long nowNs = idealNs - 25_000_000L;

            long out = pacer.adjustReleaseTimeNs(ptsUs, exoSnappedNs, 1.0f, nowNs);
            if (i > 0) {
                pacedDeltas[i - 1] = out - prevPaced;
            }
            prevPaced = out;
        }

        // After brief startup anchor settle, every frame interval must stay tightly around 40.0 ms
        // instead of ExoPlayer's 33.33 ms / 50.00 ms sawtooth.
        for (int i = 5; i < pacedDeltas.length; i++) {
            long deltaNs = pacedDeltas[i];
            assertTrue("Expected ~40ms delta, got " + (deltaNs / 1e6) + "ms at idx " + i,
                    Math.abs(deltaNs - 40_000_000L) < 1_000_000L);
        }
    }

    @Test
    public void detects50HzHardwareVsyncAndCentersPhaseAwayFromBoundary() {
        AdaptiveFramePacer pacer = new AdaptiveFramePacer(60.000004f);

        long t0 = 100_000_000_000L;
        long hwPeriod = 20_000_000L; // 50 Hz panel
        // Start hardware VSYNC right next to t0 + 19ms (dangerous 1ms margin!)
        long hwOrigin = t0 + 19_000_000L;

        for (int i = 0; i < 40; i++) {
            long ptsUs = i * 40_000L;
            long idealNs = t0 + (i * 40_000_000L);
            long nowNs = idealNs - 20_000_000L;
            long targetNs = pacer.adjustReleaseTimeNs(ptsUs, idealNs, 1.0f, nowNs);

            // Simulate SurfaceFlinger latching at the next 20ms HW VSYNC >= targetNs
            long n = (long) Math.ceil((targetNs - hwOrigin) / (double) hwPeriod);
            long actualPresentNs = hwOrigin + n * hwPeriod;
            pacer.onFrameRendered(ptsUs, actualPresentNs);
        }

        assertTrue("Should detect 50Hz vs 60Hz mismatch", pacer.isMismatchDetected());
        assertEquals(20_000_000L, pacer.getMeasuredHwPeriodNs());
        assertTrue("Valid margin samples should accumulate", pacer.getValidMarginSamples() >= 20);

        // Phase should have drifted toward safe center (near -9ms from boundary, ~10ms margin)
        long lastTarget = pacer.adjustReleaseTimeNs(40 * 40_000L, t0 + 40 * 40_000_000L, 1.0f, t0 + 40 * 40_000_000L - 20_000_000L);
        long n = (long) Math.ceil((lastTarget - hwOrigin) / (double) hwPeriod);
        long actual = hwOrigin + n * hwPeriod;
        long finalMargin = actual - lastTarget;
        assertTrue("Final VSYNC margin should be safely centered near 10ms, was " + (finalMargin / 1e6) + "ms",
                finalMargin >= 5_000_000L && finalMargin <= 15_000_000L);
    }

    @Test
    public void preservesExoTimestampsWhen60HzDisplayMatches60HzHardware() {
        AdaptiveFramePacer pacer = new AdaptiveFramePacer(60.0f);
        long t0 = 200_000_000_000L;
        long hwPeriod = 16_666_667L;
        long hwOrigin = t0 + 8_000_000L;

        for (int i = 0; i < 20; i++) {
            long ptsUs = i * 40_000L;
            long k = Math.round((t0 + i * 40_000_000L - hwOrigin) / (double) hwPeriod);
            long exoNs = hwOrigin + k * hwPeriod - 13_333_333L;
            pacer.adjustReleaseTimeNs(ptsUs, exoNs, 1.0f, exoNs - 10_000_000L);
            long actualNs = hwOrigin + k * hwPeriod;
            pacer.onFrameRendered(ptsUs, actualNs);
        }

        assertFalse(pacer.isMismatchDetected());
        assertEquals(16_666_667L, pacer.getMeasuredHwPeriodNs());
        long exoSample = hwOrigin + 60 * hwPeriod - 13_333_333L;
        long out = pacer.adjustReleaseTimeNs(20 * 40_000L, exoSample, 1.0f, exoSample - 10_000_000L);
        assertEquals(exoSample, out);
    }

    @Test
    public void reanchorsCleanlyOnSeekOrPtsJump() {
        AdaptiveFramePacer pacer = new AdaptiveFramePacer(60.0f);
        long t0 = 300_000_000_000L;
        pacer.adjustReleaseTimeNs(0L, t0, 1.0f, t0 - 15_000_000L);
        pacer.adjustReleaseTimeNs(40_000L, t0 + 40_000_000L, 1.0f, t0 + 25_000_000L);

        // Simulate seek forward by 30 seconds
        long tSeek = t0 + 5_000_000_000L;
        long out = pacer.adjustReleaseTimeNs(30_040_000L, tSeek, 1.0f, tSeek - 15_000_000L);
        assertEquals(tSeek, out);
    }
}
