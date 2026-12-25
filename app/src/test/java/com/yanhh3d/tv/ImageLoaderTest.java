package com.yanhh3d.tv;

import com.yanhh3d.tv.util.ImageLoader;

import org.junit.Test;

import static org.junit.Assert.*;

public class ImageLoaderTest {

    private static final int MB = 1024 * 1024;

    @Test
    public void computeMaxCacheBytes_capsForLowRamAndNormalDevices() {
        assertEquals(6 * MB, ImageLoader.computeMaxCacheBytes(256L * MB, 256, true));
        assertEquals(6 * MB, ImageLoader.computeMaxCacheBytes(128L * MB, 128, false));
        assertEquals(8 * MB, ImageLoader.computeMaxCacheBytes(192L * MB, 192, false));
        assertEquals(12 * MB, ImageLoader.computeMaxCacheBytes(256L * MB, 256, false));
        assertEquals(12 * MB, ImageLoader.computeMaxCacheBytes(512L * MB, 512, false));

        int smallHeapCap = ImageLoader.computeMaxCacheBytes(32L * MB, 64, true);
        assertTrue(smallHeapCap >= 2 * MB && smallHeapCap <= 6 * MB);
    }

    @Test
    public void clearAndTrimMemoryCache_areSafeEvenBeforeAndAfterInstantiation() {
        ImageLoader.clearMemoryCache();
        ImageLoader.trimToSize(4 * MB);

        ImageLoader loader = ImageLoader.getInstance();
        assertTrue(loader.getMaxCacheBytes() >= 2 * MB);
        assertTrue(loader.getMaxCacheBytes() <= 12 * MB);

        ImageLoader.trimToSize(2 * MB);
        ImageLoader.trimToSize(-100);
        ImageLoader.clearMemoryCache();
    }
}
