package com.yanhh3d.tv.data;

import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.ServerOption;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.MediaType;
import okhttp3.ResponseBody;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okio.Buffer;

import static org.junit.Assert.*;

public class YanRepositoryIntegrationTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private MockWebServer server;

    @Before
    public void setUp() throws Exception {
        YanRepository.resetForTest();
        server = new MockWebServer();
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        String base = "http://127.0.0.1:" + server.getPort();
        YanParser.setBaseUrl(base);
        assertEquals(base, YanParser.getBaseUrl());
        YanRepository.initSnapshotDirForTest(tempFolder.newFolder("snapshots"));
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.shutdown();
        }
        YanRepository.resetForTest();
    }

    @Test
    public void resolveEpisodeEmbed_doesNotCacheNotFoundWebpAndFailsOver() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody("<img src='not-found.webp'>"));
        server.enqueue(new MockResponse().setResponseCode(200).setBody("<iframe src='https://streamfree.vip/embed/vt/good'></iframe>"));

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<YanRepository.EmbedResult> resultRef = new AtomicReference<>();
        YanRepository repo = YanRepository.getInstance();
        repo.resolveEpisodeEmbed(
                "123",
                "tap-1",
                YanParser.getBaseUrl() + "/film/tap-1",
                "vip4ktm_v2",
                true,
                true,
                Collections.singletonList(new ServerOption("vip4ktm_v2", "TM 4K V2")),
                new YanRepository.Callback<YanRepository.EmbedResult>() {
                    @Override public void onSuccess(YanRepository.EmbedResult result) {
                        resultRef.set(result);
                        latch.countDown();
                    }
                    @Override public void onError(String message) {
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(10, TimeUnit.SECONDS));
        assertNotNull(resultRef.get());
        assertEquals("https://streamfree.vip/embed/vt/good", resultRef.get().iframeUrl);
        // Only the valid iframe response should be stored in embedCache (never not-found.webp)
        assertEquals(1, repo.getEmbedCacheSize());
        assertTrue(repo.getHealthTracker().scoreAdjustment("vip4ktm_v2") < 0);
    }

    @Test
    public void loadHomeWithSource_savesSnapshotAndFallsBackOfflineOnServerError() throws Exception {
        String sampleHome = "<div class='film_list-wrap'>"
                + "<div class='flw-item'><div class='film-poster'>"
                + "<a class='film-poster-ahref' href='/phim-1' title='Tiên Nghịch'>"
                + "<img src='https://img.example.com/1.jpg' alt='Tiên Nghịch'></a></div>"
                + "<h3 class='film-name'><a>Tiên Nghịch</a></h3></div></div>";
        server.enqueue(new MockResponse().setResponseCode(200).setBody(sampleHome));

        YanRepository repo = YanRepository.getInstance();
        CountDownLatch latch1 = new CountDownLatch(1);
        AtomicBoolean fromCache1 = new AtomicBoolean(true);
        AtomicReference<HomeData> home1 = new AtomicReference<>();
        repo.loadHomeWithSource(true, new YanRepository.HomeCallback() {
            @Override public void onResult(HomeData data, boolean fromOfflineCache) {
                home1.set(data);
                fromCache1.set(fromOfflineCache);
                latch1.countDown();
            }
            @Override public void onError(String message) { latch1.countDown(); }
        });
        assertTrue(latch1.await(10, TimeUnit.SECONDS));
        assertNotNull(home1.get());
        assertFalse(fromCache1.get());
        assertEquals("Tiên Nghịch", home1.get().updatedItems.get(0).title);

        // Next forced refresh hits 404 (not retried!) -> falls back cleanly to offline snapshot!
        server.enqueue(new MockResponse().setResponseCode(404).setBody("Not found"));
        CountDownLatch latch2 = new CountDownLatch(1);
        AtomicBoolean fromCache2 = new AtomicBoolean(false);
        AtomicReference<HomeData> home2 = new AtomicReference<>();
        repo.loadHomeWithSource(true, new YanRepository.HomeCallback() {
            @Override public void onResult(HomeData data, boolean fromOfflineCache) {
                home2.set(data);
                fromCache2.set(fromOfflineCache);
                latch2.countDown();
            }
            @Override public void onError(String message) { latch2.countDown(); }
        });
        assertTrue(latch2.await(10, TimeUnit.SECONDS));
        assertNotNull(home2.get());
        assertTrue(fromCache2.get());
        assertEquals(2, server.getRequestCount()); // 404 was NOT retried!
    }

    @Test
    public void readResponseBodyBounded_enforcesExactLimitBomAndCharset() throws Exception {
        byte[] exact = new byte[128];
        java.util.Arrays.fill(exact, (byte) 'a');
        ResponseBody exactBody = ResponseBody.create(exact, MediaType.get("text/html; charset=utf-8"));
        assertEquals(128, YanRepository.readResponseBodyBounded(exactBody, 128).length());

        // UTF-8 BOM is stripped when present
        byte[] withBom = "\uFEFF<html>ok</html>".getBytes(StandardCharsets.UTF_8);
        assertEquals("<html>ok</html>", YanRepository.readResponseBodyBounded(
                ResponseBody.create(withBom, MediaType.get("text/html; charset=utf-8")), 64));

        // Explicit ISO-8859-1 charset is honored
        byte[] latin1 = "caf\u00e9".getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("caf\u00e9", YanRepository.readResponseBodyBounded(
                ResponseBody.create(latin1, MediaType.get("text/plain; charset=ISO-8859-1")), 64));

        // Declared contentLength > maxBytes fails immediately
        ResponseBody declaredOversized = ResponseBody.create(
                new byte[129], MediaType.get("text/html; charset=utf-8"));
        try {
            YanRepository.readResponseBodyBounded(declaredOversized, 128);
            fail("Expected ResponseTooLargeException for declared oversized body");
        } catch (YanRepository.ResponseTooLargeException expected) {
            assertTrue(expected.getMessage().contains("128"));
        }

        // Unknown contentLength (-1) still enforces streaming cap
        Buffer buf = new Buffer().write(new byte[129]);
        ResponseBody unknownLenBody = ResponseBody.create(buf, MediaType.get("text/html"), -1L);
        try {
            YanRepository.readResponseBodyBounded(unknownLenBody, 128);
            fail("Expected ResponseTooLargeException for unknown-length oversized body");
        } catch (YanRepository.ResponseTooLargeException expected) {
            assertTrue(expected.getMessage().contains("128"));
        }
    }

    @Test
    public void fetchGetAndPostAjax_rejectOversizedResponsesWithoutRetry() throws Exception {
        byte[] oversized = new byte[YanRepository.MAX_RESPONSE_BYTES + 1];
        java.util.Arrays.fill(oversized, (byte) 'x');
        Buffer bodyBuf = new Buffer().write(oversized);
        server.enqueue(new MockResponse().setResponseCode(200).setChunkedBody(bodyBuf, 64 * 1024));

        YanRepository repo = YanRepository.getInstance();
        CountDownLatch getLatch = new CountDownLatch(1);
        AtomicReference<String> getErr = new AtomicReference<>();
        repo.loadHomeWithSource(true, new YanRepository.HomeCallback() {
            @Override public void onResult(HomeData data, boolean fromOfflineCache) {
                getLatch.countDown();
            }
            @Override public void onError(String message) {
                getErr.set(message);
                getLatch.countDown();
            }
        });
        assertTrue(getLatch.await(15, TimeUnit.SECONDS));
        assertNotNull("Expected fetchGet error for oversized chunked body", getErr.get());
        assertEquals("fetchGet must NOT retry oversized response", 1, server.getRequestCount());

        // postAjax path via liveSearch with declared oversized response
        Buffer ajaxBuf = new Buffer().write(oversized);
        server.enqueue(new MockResponse().setResponseCode(200).setBody(ajaxBuf));
        CountDownLatch ajaxLatch = new CountDownLatch(1);
        AtomicReference<String> ajaxErr = new AtomicReference<>();
        repo.liveSearch("tien nghich", new YanRepository.Callback<List<com.yanhh3d.tv.model.MovieItem>>() {
            @Override public void onSuccess(List<com.yanhh3d.tv.model.MovieItem> result) {
                ajaxLatch.countDown();
            }
            @Override public void onError(String message) {
                ajaxErr.set(message);
                ajaxLatch.countDown();
            }
        });
        assertTrue(ajaxLatch.await(15, TimeUnit.SECONDS));
        assertNotNull("Expected postAjax error for oversized body", ajaxErr.get());
        assertEquals("postAjax must NOT retry oversized response", 2, server.getRequestCount());
    }

    @Test
    public void readResponseBodyBounded_closesBodyAndFetchGetRejectsGzipBombWithoutRetry() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean(false);
        ResponseBody trackedOversized = new ResponseBody() {
            @Override public MediaType contentType() { return MediaType.get("text/html; charset=utf-8"); }
            @Override public long contentLength() { return 200L; }
            @Override public okio.BufferedSource source() { return new Buffer(); }
            @Override public void close() { closed.set(true); }
        };
        try {
            YanRepository.readResponseBodyBounded(trackedOversized, 128);
            fail("Expected ResponseTooLargeException");
        } catch (YanRepository.ResponseTooLargeException expected) {
            assertTrue("Expected declared-oversized ResponseBody to be closed", closed.get());
        }

        // Gzip bomb: tiny compressed payload expanding past MAX_RESPONSE_BYTES must fail without retry
        byte[] huge = new byte[YanRepository.MAX_RESPONSE_BYTES + 1024];
        java.util.Arrays.fill(huge, (byte) 'z');
        java.io.ByteArrayOutputStream gzOut = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream gzos = new java.util.zip.GZIPOutputStream(gzOut)) {
            gzos.write(huge);
        }
        byte[] compressed = gzOut.toByteArray();
        assertTrue("Expected compressed gzip bomb to be far smaller than cap", compressed.length < 32 * 1024);

        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Encoding", "gzip")
                .setBody(new Buffer().write(compressed)));

        YanRepository repo = YanRepository.getInstance();
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> err = new AtomicReference<>();
        repo.loadHomeWithSource(true, new YanRepository.HomeCallback() {
            @Override public void onResult(HomeData data, boolean fromOfflineCache) { latch.countDown(); }
            @Override public void onError(String message) {
                err.set(message);
                latch.countDown();
            }
        });
        assertTrue(latch.await(15, TimeUnit.SECONDS));
        assertNotNull("Expected error for gzip bomb", err.get());
        assertTrue("Expected friendly 4 MB error message, got: " + err.get(), err.get().contains("4 MB"));
        assertEquals("Gzip bomb must NOT be retried", 1, server.getRequestCount());
    }
}
