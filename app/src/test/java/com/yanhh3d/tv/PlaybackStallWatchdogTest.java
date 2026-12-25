package com.yanhh3d.tv;

import com.yanhh3d.tv.util.PlaybackStallWatchdog;
import com.yanhh3d.tv.util.PlaybackStallWatchdog.Decision;

import org.junit.Test;

import static org.junit.Assert.*;

public class PlaybackStallWatchdogTest {

    @Test
    public void startupTimeout_triggersAt18SecondsWithoutStableAudio() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(1000L, false);

        assertEquals(Decision.NONE, wd.evaluate(10_000L));
        // Brief 500ms audio blip does not qualify as stable playback
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 12_000L));
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 12_500L));
        assertFalse(wd.hasStableAudioStarted());

        assertEquals(Decision.NONE, wd.evaluate(18_999L));
        assertEquals(Decision.DOWNGRADE_STARTUP_STALL, wd.evaluate(19_000L));
        assertFalse(wd.isActive());
    }

    @Test
    public void audioStartingRightBefore18s_isGivenStabilityWindowBeforeDowngrade() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, false);

        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 17_500L));
        // Still starting at 18s: do not kill immediately
        assertEquals(Decision.NONE, wd.evaluate(18_000L));
        // Continuous audio until 19s proves stable playback
        assertEquals(Decision.NONE, wd.evaluate(19_000L));
        assertTrue(wd.hasStableAudioStarted());
    }

    @Test
    public void smoothPlayback_finishesMonitoringAfter60Seconds() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, true);

        assertEquals(Decision.NONE, wd.evaluate(2_000L));
        assertTrue(wd.hasStableAudioStarted());
        assertEquals(Decision.NONE, wd.evaluate(58_000L));
        assertEquals(Decision.MONITORING_FINISHED, wd.evaluate(60_000L));
        assertFalse(wd.isActive());
    }

    @Test
    public void threeInterruptionsOfAtLeast2Seconds_triggerRebufferDowngrade() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, true);
        assertEquals(Decision.NONE, wd.evaluate(2_000L));
        assertTrue(wd.hasStableAudioStarted());

        // Short 1s hiccup is ignored
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 5_000L));
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 6_000L));
        assertEquals(0, wd.getStallDropCount());

        // Drop 1: 2.5s
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 10_000L));
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 12_500L));
        assertEquals(1, wd.getStallDropCount());

        // Drop 2: 2.0s
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 18_000L));
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 20_000L));
        assertEquals(2, wd.getStallDropCount());

        // Drop 3: hits 2.0s while still stalled -> triggers immediately on poll
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 25_000L));
        assertEquals(Decision.NONE, wd.evaluate(26_500L));
        assertEquals(Decision.DOWNGRADE_REBUFFER_STALL, wd.evaluate(27_000L));
        assertFalse(wd.isActive());
    }

    @Test
    public void totalStallOf12Seconds_triggersRebufferDowngradeEvenWithFewerDrops() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, true);
        assertEquals(Decision.NONE, wd.evaluate(2_000L));

        // 6s stall + resume
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 5_000L));
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 11_000L));
        assertEquals(1, wd.getStallDropCount());
        assertEquals(6_000L, wd.getAccumulatedStallMs());

        // Another 6s stall -> reaches 12s total
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 15_000L));
        assertEquals(Decision.NONE, wd.evaluate(20_500L));
        assertEquals(Decision.DOWNGRADE_REBUFFER_STALL, wd.evaluate(21_000L));
    }

    @Test
    public void userPause_neverTriggersStallOrStartupTimeout() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, false);

        // User pauses at t=5s for 30s
        wd.setUserPaused(true, 5_000L);
        assertEquals(Decision.NONE, wd.evaluate(25_000L));

        // User unpauses at t=35s -> mount clock shifted by +30s
        wd.setUserPaused(false, 35_000L);
        // At t=40s (only 10s of active unpaused wait), must NOT downgrade yet
        assertEquals(Decision.NONE, wd.evaluate(40_000L));

        // Audio starts stably at t=41s -> 43s
        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 41_000L));
        assertEquals(Decision.NONE, wd.evaluate(43_000L));
        assertTrue(wd.hasStableAudioStarted());

        // User pauses during playback for 20s with audio stopped -> must not count as stall
        wd.setUserPaused(true, 45_000L);
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 45_100L));
        assertEquals(Decision.NONE, wd.evaluate(65_000L));
        wd.setUserPaused(false, 65_000L);
        assertEquals(0, wd.getStallDropCount());
        assertEquals(0L, wd.getAccumulatedStallMs());
    }

    @Test
    public void stallImmediatelyAfterUnpause_isDetectedAndCountsToward12Seconds() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, true);
        assertEquals(Decision.NONE, wd.evaluate(2_000L));
        assertTrue(wd.hasStableAudioStarted());

        // User pauses and audio stops during pause
        wd.setUserPaused(true, 5_000L);
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 5_100L));
        assertEquals(Decision.NONE, wd.evaluate(15_000L));

        // User unpauses at 15s, but 4K hangs and audio never resumes
        wd.setUserPaused(false, 15_000L);
        assertEquals(Decision.NONE, wd.evaluate(26_999L));
        assertEquals(Decision.DOWNGRADE_REBUFFER_STALL, wd.evaluate(27_000L));
        assertFalse(wd.isActive());
    }

    @Test
    public void pausedStartupAudio_doesNotMarkStableBeforeUnpause() {
        PlaybackStallWatchdog wd = new PlaybackStallWatchdog();
        wd.start(0L, false);

        assertEquals(Decision.NONE, wd.onAudioStateChanged(true, 1_000L));
        wd.setUserPaused(true, 1_500L);
        // Audio lingers 1.5s after user pause; must not falsely qualify as stable playback
        assertEquals(Decision.NONE, wd.onAudioStateChanged(false, 2_500L));
        assertFalse(wd.hasStableAudioStarted());
    }
}
