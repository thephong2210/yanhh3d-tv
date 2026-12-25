package com.yanhh3d.tv.data;

import org.junit.Test;

import static org.junit.Assert.*;

public class YanRepositoryMemoryCacheTest {

    @Test
    public void memoryCache_capsAt12EntriesAndTrimsToZero() {
        YanRepository repo = YanRepository.getInstance();
        YanRepository.trimMemoryCache();
        assertEquals(0, repo.getMemoryCacheSize());

        for (int i = 0; i < 20; i++) {
            repo.putMemoryCacheForTest("key_" + i, "payload_" + i, 60_000L);
        }
        assertEquals(12, YanRepository.MAX_MEMORY_CACHE_ENTRIES);
        assertEquals(12, repo.getMemoryCacheSize());

        YanRepository.trimMemoryCache();
        assertEquals(0, repo.getMemoryCacheSize());
    }
}
