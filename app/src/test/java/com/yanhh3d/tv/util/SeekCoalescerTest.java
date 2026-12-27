package com.yanhh3d.tv.util;

import org.junit.Test;

import static org.junit.Assert.*;

public class SeekCoalescerTest {

    @Test
    public void step_acceleratesAndClampsSafely() {
        SeekCoalescer sc = new SeekCoalescer();
        assertEquals(10_000L, sc.step(0L, 120_000L, true));
        assertEquals(20_000L, sc.step(0L, 120_000L, true));
        assertEquals(30_000L, sc.step(0L, 120_000L, true));
        // 4th tap accelerates to +20s
        assertEquals(50_000L, sc.step(0L, 120_000L, true));
        assertEquals(70_000L, sc.step(0L, 120_000L, true));
        assertEquals(90_000L, sc.step(0L, 120_000L, true));
        // 7th tap accelerates to +30s, clamped to duration - 1000ms
        assertEquals(119_000L, sc.step(0L, 120_000L, true));
        assertEquals(119_000L, sc.getDeltaMs());

        // Reversing direction resets acceleration back to 10s
        assertEquals(109_000L, sc.step(0L, 120_000L, false));
        assertEquals(109_000L, sc.consumeTarget(120_000L));
        assertFalse(sc.hasPendingSeek());
        assertEquals(-1L, sc.consumeTarget(120_000L));
    }

    @Test
    public void step_clampsAtZeroWhenRewindingPastStart() {
        SeekCoalescer sc = new SeekCoalescer();
        assertEquals(0L, sc.step(5_000L, 60_000L, false));
        assertEquals(-5_000L, sc.getDeltaMs());
        assertEquals(0L, sc.consumeTarget(60_000L));
    }
}
