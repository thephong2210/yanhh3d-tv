package com.yanhh3d.tv.data;

import org.junit.Test;

import static org.junit.Assert.*;

public class ServerHealthTrackerTest {

    @Test
    public void tracksCooldownLatencyBonusAndDecay() {
        ServerHealthTracker t = new ServerHealthTracker();
        long base = 1_000_000L;

        assertFalse(t.isCoolingDownAt("vip4ktm_v2", base));
        assertEquals(0, t.scoreAdjustmentAt("vip4ktm_v2", base));

        t.recordFailureAt("vip4ktm_v2", base);
        assertFalse(t.isCoolingDownAt("vip4ktm_v2", base + 1000L));
        assertTrue(t.scoreAdjustmentAt("vip4ktm_v2", base + 1000L) < 0);

        t.recordFailureAt("vip4ktm_v2", base + 2000L);
        assertTrue(t.isCoolingDownAt("vip4ktm_v2", base + 3000L));
        assertTrue(t.scoreAdjustmentAt("vip4ktm_v2", base + 3000L) <= -ServerHealthTracker.COOLDOWN_PENALTY);

        // Decays cleanly after cooldown window
        assertFalse(t.isCoolingDownAt("vip4ktm_v2", base + ServerHealthTracker.COOLDOWN_MS + 5000L));
        assertEquals(0, t.scoreAdjustmentAt("vip4ktm_v2", base + ServerHealthTracker.COOLDOWN_MS + 5000L));

        // Fast success clears failures and grants bonus
        t.recordSuccess("pro_tm", 350L);
        assertEquals(ServerHealthTracker.FAST_LATENCY_BONUS, t.scoreAdjustment("pro_tm"));
        assertTrue(t.formatSummary().contains("pro_tm"));
    }
}
