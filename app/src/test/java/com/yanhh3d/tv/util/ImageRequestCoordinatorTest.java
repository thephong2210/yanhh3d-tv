package com.yanhh3d.tv.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class ImageRequestCoordinatorTest {

    private static final class FakeView {
        Object tag;
        FakeBitmap image;
        int clearCount = 0;
        final List<FakeBitmap> delivered = new ArrayList<>();
    }

    private static final class FakeBitmap {
        final String id;
        volatile boolean recycled = false;

        FakeBitmap(String id) {
            this.id = id;
        }
    }

    private static final class InMemoryCache implements ImageLoader.CacheAdapter<FakeBitmap> {
        final Map<String, ImageLoader.CachedEntry<FakeBitmap>> map = new HashMap<>();

        @Override
        public synchronized ImageLoader.CachedEntry<FakeBitmap> get(String url) {
            return map.get(url);
        }

        @Override
        public synchronized void put(String url, ImageLoader.CachedEntry<FakeBitmap> entry) {
            map.put(url, entry);
        }

        @Override
        public boolean isValid(FakeBitmap bitmap) {
            return bitmap != null && !bitmap.recycled;
        }
    }

    private static ImageLoader.ViewTarget<FakeView, FakeBitmap> fakeTarget() {
        return new ImageLoader.ViewTarget<FakeView, FakeBitmap>() {
            @Override
            public Object getTag(FakeView view) {
                return view.tag;
            }

            @Override
            public void setTag(FakeView view, Object tag) {
                view.tag = tag;
            }

            @Override
            public void prepareForRequest(FakeView view) {
            }

            @Override
            public void clearImage(FakeView view) {
                view.clearCount++;
                view.image = null;
            }

            @Override
            public void setImageImmediate(FakeView view, FakeBitmap bitmap) {
                view.image = bitmap;
            }

            @Override
            public void setImageDelivered(FakeView view, FakeBitmap bitmap) {
                view.image = bitmap;
                view.delivered.add(bitmap);
            }
        };
    }

    private static void drainQueue(List<Runnable> queue) {
        while (!queue.isEmpty()) {
            queue.remove(0).run();
        }
    }

    @Test
    public void coalescesConcurrentRequestsAndFiltersRecycledViewTags() throws Exception {
        InMemoryCache cache = new InMemoryCache();
        ExecutorService exec = Executors.newFixedThreadPool(4);
        List<Runnable> mainQueue = new ArrayList<>();
        AtomicInteger fetches = new AtomicInteger(0);
        CountDownLatch fetchStarted = new CountDownLatch(1);
        CountDownLatch allowFinish = new CountDownLatch(1);
        FakeBitmap bmp = new FakeBitmap("poster-380");

        try {
            ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> coord =
                    new ImageLoader.ImageRequestCoordinator<>(
                            cache,
                            fakeTarget(),
                            exec,
                            action -> {
                                synchronized (mainQueue) {
                                    mainQueue.add(action);
                                }
                            },
                            (url, maxDimPx) -> {
                                fetches.incrementAndGet();
                                fetchStarted.countDown();
                                try {
                                    assertTrue(allowFinish.await(3, TimeUnit.SECONDS));
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                                return new ImageLoader.DecodedAsset<>(bmp, false);
                            });

            String url = "https://img.example.com/poster.jpg";
            List<FakeView> views = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                FakeView v = new FakeView();
                views.add(v);
                coord.load(v, url, 380);
            }
            assertTrue(fetchStarted.await(3, TimeUnit.SECONDS));
            assertEquals(1, fetches.get());
            assertEquals(1, coord.getInFlightCount());

            // Simulate RecyclerView recycling view[2] to a different URL while request is in flight
            views.get(2).tag = "https://img.example.com/other.jpg@380";

            allowFinish.countDown();
            long deadline = System.currentTimeMillis() + 3000L;
            while (coord.getInFlightCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L);
            }
            assertEquals(0, coord.getInFlightCount());

            // Wait briefly for main-thread dispatch enqueue
            deadline = System.currentTimeMillis() + 3000L;
            while (System.currentTimeMillis() < deadline) {
                synchronized (mainQueue) {
                    if (!mainQueue.isEmpty()) break;
                }
                Thread.sleep(10L);
            }
            synchronized (mainQueue) {
                drainQueue(mainQueue);
            }

            assertEquals(1, fetches.get());
            for (int i = 0; i < views.size(); i++) {
                if (i == 2) {
                    assertNull("Stale recycled view must not receive old bitmap", views.get(i).image);
                } else {
                    assertSame(bmp, views.get(i).image);
                }
            }
        } finally {
            exec.shutdownNow();
        }
    }

    @Test
    public void cleansUpInFlightOnFailureAndRejectedExecution() {
        InMemoryCache cache = new InMemoryCache();
        List<Runnable> mainQueue = new ArrayList<>();
        AtomicInteger attempts = new AtomicInteger(0);
        FakeBitmap recovered = new FakeBitmap("recovered");

        ExecutorService syncExec = Executors.newSingleThreadExecutor();
        try {
            ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> coord =
                    new ImageLoader.ImageRequestCoordinator<>(
                            cache,
                            fakeTarget(),
                            syncExec,
                            mainQueue::add,
                            (url, maxDimPx) -> {
                                int n = attempts.incrementAndGet();
                                if (n == 1) {
                                    throw new RuntimeException("boom");
                                }
                                if (n == 2) {
                                    return new ImageLoader.DecodedAsset<>(null, false);
                                }
                                return new ImageLoader.DecodedAsset<>(recovered, true);
                            });

            String url = "https://img.example.com/flaky.jpg";
            FakeView v = new FakeView();

            coord.load(v, url, 360);
            waitForIdle(coord);
            assertEquals(0, coord.getInFlightCount());
            assertNull(v.image);

            coord.load(v, url, 360);
            waitForIdle(coord);
            assertEquals(0, coord.getInFlightCount());
            assertNull(v.image);

            coord.load(v, url, 360);
            waitForIdle(coord);
            assertEquals(0, coord.getInFlightCount());
            drainQueue(mainQueue);
            assertSame(recovered, v.image);
            assertEquals(3, attempts.get());
        } finally {
            syncExec.shutdownNow();
        }

        // RejectedExecutionException must also release inFlight immediately
        ExecutorService closedExec = Executors.newSingleThreadExecutor();
        closedExec.shutdownNow();
        ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> rejectedCoord =
                new ImageLoader.ImageRequestCoordinator<>(
                        new InMemoryCache(),
                        fakeTarget(),
                        closedExec,
                        Runnable::run,
                        (url, maxDimPx) -> {
                            throw new AssertionError("Should not execute on shut-down executor");
                        });
        FakeView rv = new FakeView();
        rejectedCoord.load(rv, "https://img.example.com/x.jpg", 360);
        assertEquals(0, rejectedCoord.getInFlightCount());
    }

    @Test
    public void fullResolutionCachingAndProgressiveUpgradePreventDowngrade() throws Exception {
        InMemoryCache cache = new InMemoryCache();
        List<Runnable> mainQueue = new ArrayList<>();
        AtomicInteger fetches = new AtomicInteger(0);
        FakeBitmap smallFullRes = new FakeBitmap("orig-280x280");
        FakeBitmap lowRes300 = new FakeBitmap("downscaled-300");
        FakeBitmap hiRes720 = new FakeBitmap("hd-720");

        ExecutorService directExec = new java.util.concurrent.AbstractExecutorService() {
            private volatile boolean shutdown = false;
            @Override public void shutdown() { shutdown = true; }
            @Override public List<Runnable> shutdownNow() { shutdown = true; return java.util.Collections.emptyList(); }
            @Override public boolean isShutdown() { return shutdown; }
            @Override public boolean isTerminated() { return shutdown; }
            @Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
            @Override public void execute(Runnable command) {
                if (shutdown) throw new RejectedExecutionException();
                command.run();
            }
        };

        // Case A: fullResolution=true cached at 300 is reused for 720 with 0 extra fetches
        ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> coordFull =
                new ImageLoader.ImageRequestCoordinator<>(
                        cache,
                        fakeTarget(),
                        directExec,
                        mainQueue::add,
                        (url, maxDimPx) -> {
                            fetches.incrementAndGet();
                            return new ImageLoader.DecodedAsset<>(smallFullRes, true);
                        });
        FakeView v1 = new FakeView();
        String fullUrl = "https://img.example.com/small.jpg";
        coordFull.load(v1, fullUrl, 300);
        drainQueue(mainQueue);
        assertSame(smallFullRes, v1.image);
        assertEquals(1, fetches.get());

        FakeView v2 = new FakeView();
        coordFull.load(v2, fullUrl, 720);
        assertSame(smallFullRes, v2.image);
        assertEquals("fullResolution cache must prevent refetching higher maxDimPx", 1, fetches.get());

        // Case B: progressive upgrade from 300 (non-full) to 720 shows placeholder immediately and upgrades cache
        InMemoryCache upCache = new InMemoryCache();
        List<Runnable> upMain = new ArrayList<>();
        AtomicInteger upFetches = new AtomicInteger(0);
        upCache.put("https://img.example.com/big.jpg", new ImageLoader.CachedEntry<>(lowRes300, 300, false));
        ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> coordUp =
                new ImageLoader.ImageRequestCoordinator<>(
                        upCache,
                        fakeTarget(),
                        directExec,
                        upMain::add,
                        (url, maxDimPx) -> {
                            upFetches.incrementAndGet();
                            return new ImageLoader.DecodedAsset<>(hiRes720, false);
                        });
        FakeView hero = new FakeView();
        coordUp.load(hero, "https://img.example.com/big.jpg", 720);
        assertSame("Must show smaller cached bitmap immediately as placeholder", lowRes300, hero.image);
        assertEquals(1, upFetches.get());
        drainQueue(upMain);
        assertSame(hiRes720, hero.image);
        assertEquals(720, upCache.get("https://img.example.com/big.jpg").maxDimPx);

        // Case C: invalid / empty URL clears tag and image with 0 fetches
        FakeView invalid = new FakeView();
        invalid.image = hiRes720;
        invalid.tag = "https://img.example.com/big.jpg@720";
        coordUp.load(invalid, "javascript:alert(1)", 360);
        assertEquals("", invalid.tag);
        assertNull(invalid.image);
        assertEquals(1, upFetches.get());

        // Case D: null cached bitmap does not crash; late lower-res fetch never overwrites higher-res cache
        assertNotNull(upCache.get("https://img.example.com/big.jpg"));
        ExecutorService raceExec = Executors.newFixedThreadPool(2);
        try {
            InMemoryCache raceCache = new InMemoryCache();
            List<Runnable> raceMain = new ArrayList<>();
            CountDownLatch lowStarted = new CountDownLatch(1);
            CountDownLatch allowLowFinish = new CountDownLatch(1);
            CountDownLatch highDone = new CountDownLatch(1);
            ImageLoader.ImageRequestCoordinator<FakeView, FakeBitmap> raceCoord =
                    new ImageLoader.ImageRequestCoordinator<>(
                            raceCache,
                            fakeTarget(),
                            raceExec,
                            action -> {
                                synchronized (raceMain) { raceMain.add(action); }
                            },
                            (url, maxDimPx) -> {
                                if (maxDimPx == 300) {
                                    lowStarted.countDown();
                                    try {
                                        assertTrue(allowLowFinish.await(3, TimeUnit.SECONDS));
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    }
                                    return new ImageLoader.DecodedAsset<>(lowRes300, false);
                                }
                                try {
                                    return new ImageLoader.DecodedAsset<>(hiRes720, false);
                                } finally {
                                    highDone.countDown();
                                }
                            });
            String raceUrl = "https://img.example.com/race.jpg";
            raceCoord.load(new FakeView(), raceUrl, 300);
            assertTrue(lowStarted.await(3, TimeUnit.SECONDS));
            raceCoord.load(new FakeView(), raceUrl, 720);
            assertTrue(highDone.await(3, TimeUnit.SECONDS));
            allowLowFinish.countDown();
            waitForIdle(raceCoord);
            assertSame("Late lower-res fetch must not overwrite higher-res cache entry",
                    hiRes720, raceCache.get(raceUrl).bitmap);
        } finally {
            raceExec.shutdownNow();
        }
    }

    private static void waitForIdle(ImageLoader.ImageRequestCoordinator<?, ?> coord) {
        long deadline = System.currentTimeMillis() + 3000L;
        while (coord.getInFlightCount() > 0 && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        assertEquals(0, coord.getInFlightCount());
    }
}
