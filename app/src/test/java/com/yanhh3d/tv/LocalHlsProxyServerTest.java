package com.yanhh3d.tv;

import com.yanhh3d.tv.util.LocalHlsProxyServer;
import com.yanhh3d.tv.util.LocalHlsProxyTestHelper;
import com.yanhh3d.tv.util.TsStreamUnwrapper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalHlsProxyServerTest {

    private ServerSocket mockUpstream;
    private Thread upstreamThread;
    private volatile boolean upstreamRunning = true;
    private final Map<String, MockRoute> routes = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> pathHits = new ConcurrentHashMap<>();
    private final AtomicInteger keyAttemptCounter = new AtomicInteger(0);
    private volatile byte[] flipKeyBodyOnSecondAttempt = null;
    private LocalHlsProxyServer proxy;
    private OkHttpClient client;

    private static final class MockRoute {
        final int statusCode;
        final byte[] body;
        final String location;

        MockRoute(int statusCode, byte[] body) {
            this(statusCode, body, null);
        }

        MockRoute(int statusCode, byte[] body, String location) {
            this.statusCode = statusCode;
            this.body = body;
            this.location = location;
        }
    }

    @Before
    public void setUp() throws Exception {
        client = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .build();
        mockUpstream = new ServerSocket(0, 16, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        upstreamThread = new Thread(() -> {
            while (upstreamRunning) {
                try {
                    Socket s = mockUpstream.accept();
                    handleMockUpstream(s);
                } catch (IOException ignored) {
                    if (!upstreamRunning) {
                        break;
                    }
                }
            }
        });
        upstreamThread.setDaemon(true);
        upstreamThread.start();

        proxy = LocalHlsProxyTestHelper.createLoopbackProxy(client);
        proxy.start();
    }

    @After
    public void tearDown() throws Exception {
        if (proxy != null) {
            proxy.stop();
        }
        upstreamRunning = false;
        if (mockUpstream != null) {
            mockUpstream.close();
        }
        if (upstreamThread != null) {
            upstreamThread.join(1000L);
        }
    }

    private void handleMockUpstream(Socket s) {
        try (Socket socket = s) {
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream req = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                req.write(b);
                String cur = req.toString(StandardCharsets.US_ASCII.name());
                if (cur.endsWith("\r\n\r\n")) {
                    break;
                }
            }
            String firstLine = req.toString(StandardCharsets.US_ASCII.name()).split("\r\n")[0];
            String[] parts = firstLine.split("\\s+");
            String path = parts.length >= 2 ? parts[1] : "/";
            pathHits.computeIfAbsent(path, k -> new AtomicInteger(0)).incrementAndGet();
            if ("/cdn/key.bin".equals(path) && flipKeyBodyOnSecondAttempt != null
                    && keyAttemptCounter.incrementAndGet() >= 2) {
                routes.put(path, new MockRoute(200, flipKeyBodyOnSecondAttempt));
            }
            MockRoute route = routes.get(path);
            OutputStream out = socket.getOutputStream();
            if (route == null) {
                byte[] empty = new byte[0];
                out.write(("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                out.write(empty);
            } else {
                String hdr = "HTTP/1.1 " + route.statusCode + " OK\r\n"
                        + "Content-Type: application/octet-stream\r\n"
                        + (route.location != null ? ("Location: " + route.location + "\r\n") : "")
                        + "Content-Length: " + route.body.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                out.write(route.body);
            }
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static byte[] buildTsPayload(int packetCount) {
        byte[] ts = new byte[packetCount * TsStreamUnwrapper.TS_PACKET_SIZE];
        for (int p = 0; p < packetCount; p++) {
            int base = p * TsStreamUnwrapper.TS_PACKET_SIZE;
            ts[base] = (byte) TsStreamUnwrapper.TS_SYNC_BYTE;
            ts[base + 1] = 0x41;
            ts[base + 2] = (byte) (p & 0xFF);
            ts[base + 3] = 0x10;
            for (int j = 4; j < TsStreamUnwrapper.TS_PACKET_SIZE; j++) {
                ts[base + j] = (byte) ((p + j) & 0xFF);
            }
        }
        return ts;
    }

    private static byte[] prependPngDecoy(int prefixLen, byte[] ts) {
        byte[] out = new byte[prefixLen + ts.length];
        out[0] = (byte) 0x89;
        out[1] = 'P';
        out[2] = 'N';
        out[3] = 'G';
        out[4] = 0x0D;
        out[5] = 0x0A;
        out[6] = 0x1A;
        out[7] = 0x0A;
        for (int i = 8; i < prefixLen; i++) {
            out[i] = (byte) ((i * 17 + 3) & 0x3F);
        }
        System.arraycopy(ts, 0, out, prefixLen, ts.length);
        return out;
    }

    private String upstreamUrl(String path) {
        return "http://127.0.0.1:" + mockUpstream.getLocalPort() + path;
    }

    @Test
    public void buildsValidVodPlaylistAndServesStrippedAndRawSegments() throws Exception {
        byte[] cleanSeg0 = buildTsPayload(60); // 11,280 bytes (> 5120 probe + streaming)
        byte[] wrappedSeg0 = prependPngDecoy(229, cleanSeg0);
        byte[] cleanSeg1 = buildTsPayload(40); // raw TS off=0

        routes.put("/cdn/seg0.bin", new MockRoute(200, wrappedSeg0));
        routes.put("/cdn/seg1.bin", new MockRoute(200, cleanSeg1));

        List<LocalHlsProxyServer.SegmentSpec> segs = Arrays.asList(
                new LocalHlsProxyServer.SegmentSpec(0, 9.97, upstreamUrl("/cdn/seg0.bin")),
                new LocalHlsProxyServer.SegmentSpec(1, 13.4, upstreamUrl("/cdn/seg1.bin"))
        );
        AtomicBoolean invalidCalled = new AtomicBoolean(false);
        LocalHlsProxyServer.ManifestSession session = new LocalHlsProxyServer.ManifestSession(
                101,
                10,
                segs,
                null,
                (token, idx, reason) -> invalidCalled.set(true),
                "https://streamfree.vip/",
                "https://streamfree.vip",
                "TestUA"
        );
        proxy.setActiveSession(session);

        try (Response resp = client.newCall(new Request.Builder()
                .url(proxy.getPlaylistUrl(101))
                .build()).execute()) {
            assertEquals(200, resp.code());
            String m3u8 = resp.body().string();
            assertTrue(m3u8.contains("#EXT-X-PLAYLIST-TYPE:VOD"));
            assertTrue(m3u8.contains("#EXT-X-TARGETDURATION:14"));
            assertTrue(m3u8.contains("#EXTINF:9.970000,\n/session/101/seg/0.ts"));
            assertTrue(m3u8.contains("#EXTINF:13.400000,\n/session/101/seg/1.ts"));
            assertTrue(m3u8.endsWith("#EXT-X-ENDLIST\n"));
        }

        String seg0Url = "http://127.0.0.1:" + proxy.getPort() + "/session/101/seg/0.ts";
        try (Response resp = client.newCall(new Request.Builder().url(seg0Url).build()).execute()) {
            assertEquals(200, resp.code());
            assertEquals(String.valueOf(cleanSeg0.length), resp.header("Content-Length"));
            assertArrayEquals(cleanSeg0, resp.body().bytes());
        }

        String seg1Url = "http://127.0.0.1:" + proxy.getPort() + "/session/101/seg/1.ts";
        try (Response resp = client.newCall(new Request.Builder().url(seg1Url).build()).execute()) {
            assertEquals(200, resp.code());
            assertEquals(String.valueOf(cleanSeg1.length), resp.header("Content-Length"));
            assertArrayEquals(cleanSeg1, resp.body().bytes());
        }

        // Byte-range across stripped TS stream
        try (Response resp = client.newCall(new Request.Builder()
                .url(seg0Url)
                .header("Range", "bytes=188-375")
                .build()).execute()) {
            assertEquals(206, resp.code());
            assertEquals("bytes 188-375/" + cleanSeg0.length, resp.header("Content-Range"));
            byte[] packet1 = Arrays.copyOfRange(cleanSeg0, 188, 376);
            assertArrayEquals(packet1, resp.body().bytes());
        }
        assertFalse(invalidCalled.get());
    }

    @Test
    public void retriesExpiredUrlAndSignalsFallbackOnEncryptedOrScrambledSegment() throws Exception {
        byte[] cleanSeg = buildTsPayload(15);
        byte[] scrambledSeg = new byte[4096];
        for (int i = 0; i < scrambledSeg.length; i++) {
            scrambledSeg[i] = (byte) ((i * 29 + 1) & 0x3F);
        }

        routes.put("/cdn/expired.bin", new MockRoute(403, new byte[0]));
        routes.put("/cdn/fresh.bin", new MockRoute(200, prependPngDecoy(229, cleanSeg)));
        routes.put("/cdn/scrambled.bin", new MockRoute(200, scrambledSeg));

        AtomicInteger forceCount = new AtomicInteger(0);
        AtomicInteger invalidToken = new AtomicInteger(-1);
        AtomicInteger invalidIndex = new AtomicInteger(-1);

        List<LocalHlsProxyServer.SegmentSpec> segs = Arrays.asList(
                new LocalHlsProxyServer.SegmentSpec(0, 10.0, null),
                new LocalHlsProxyServer.SegmentSpec(1, 10.0, null)
        );
        LocalHlsProxyServer.ManifestSession session = new LocalHlsProxyServer.ManifestSession(
                202,
                10,
                segs,
                (token, idx, forceRefresh) -> {
                    if (idx == 0) {
                        if (forceRefresh) {
                            forceCount.incrementAndGet();
                            return upstreamUrl("/cdn/fresh.bin");
                        }
                        return upstreamUrl("/cdn/expired.bin");
                    }
                    return upstreamUrl("/cdn/scrambled.bin");
                },
                (token, idx, reason) -> {
                    invalidToken.set(token);
                    invalidIndex.set(idx);
                },
                null,
                null,
                null
        );
        proxy.setActiveSession(session);

        // 403 triggers forceRefresh and succeeds with 200
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/202/seg/0.ts")
                .build()).execute()) {
            assertEquals(200, resp.code());
            assertEquals(1, forceCount.get());
            assertArrayEquals(cleanSeg, resp.body().bytes());
        }

        // Scrambled segment returns 422 and fires failure callback
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/202/seg/1.ts")
                .build()).execute()) {
            assertEquals(422, resp.code());
        }
        assertEquals(202, invalidToken.get());
        assertEquals(1, invalidIndex.get());

        // Stale session token returns 404
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/101/seg/0.ts")
                .build()).execute()) {
            assertEquals(404, resp.code());
        }

        // Transient 503 retries same URL even when resolver returns null on refresh
        AtomicInteger seg0Calls = new AtomicInteger(0);
        routes.put("/cdn/flaky.bin", new MockRoute(503, new byte[0]));
        LocalHlsProxyServer.ManifestSession flakySession = new LocalHlsProxyServer.ManifestSession(
                303,
                10,
                Arrays.asList(new LocalHlsProxyServer.SegmentSpec(0, 10.0, upstreamUrl("/cdn/flaky.bin"))),
                (token, idx, forceRefresh) -> {
                    if (seg0Calls.incrementAndGet() >= 2) {
                        routes.put("/cdn/flaky.bin", new MockRoute(200, cleanSeg));
                    }
                    return upstreamUrl("/cdn/flaky.bin");
                },
                null,
                null,
                null,
                null
        );
        proxy.setActiveSession(flakySession);
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/303/seg/0.ts")
                .build()).execute()) {
            assertEquals(200, resp.code());
            assertArrayEquals(cleanSeg, resp.body().bytes());
        }
    }

    @Test
    public void keyRetryBlocksRedirectSsrfAndSupportsSparseSegmentIndex() throws Exception {
        byte[] keyBytes = new byte[16];
        for (int i = 0; i < keyBytes.length; i++) keyBytes[i] = (byte) (i + 1);
        byte[] cleanSeg = buildTsPayload(10);

        routes.put("/cdn/key.bin", new MockRoute(503, new byte[0]));
        routes.put("/cdn/evil-redirect", new MockRoute(302, new byte[0], "http://192.168.1.1/admin"));
        routes.put("/cdn/evil-key-redirect", new MockRoute(302, new byte[0], "http://10.0.0.1/key"));
        routes.put("/cdn/rel-redirect", new MockRoute(302, new byte[0], "/cdn/sparse5.bin"));
        routes.put("/cdn/loop", new MockRoute(302, new byte[0], "/cdn/loop"));
        routes.put("/cdn/sparse5.bin", new MockRoute(200, cleanSeg));

        List<LocalHlsProxyServer.SegmentSpec> segs = Arrays.asList(
                new LocalHlsProxyServer.SegmentSpec(
                        5, 6.0, upstreamUrl("/cdn/sparse5.bin"),
                        "AES-128", upstreamUrl("/cdn/key.bin"), "0x01", false),
                new LocalHlsProxyServer.SegmentSpec(
                        6, 6.0, upstreamUrl("/cdn/evil-redirect"),
                        "AES-128", upstreamUrl("/cdn/evil-key-redirect"), "0x01\n#EXT-X-ENDLIST", false),
                new LocalHlsProxyServer.SegmentSpec(
                        7, 6.0, upstreamUrl("/cdn/rel-redirect")),
                new LocalHlsProxyServer.SegmentSpec(
                        8, 6.0, upstreamUrl("/cdn/loop"))
        );

        LocalHlsProxyServer.ManifestSession session = new LocalHlsProxyServer.ManifestSession(
                404,
                6,
                segs,
                (token, idx, forceRefresh) -> {
                    if (idx == 5) return upstreamUrl("/cdn/sparse5.bin");
                    if (idx == 6) return upstreamUrl("/cdn/evil-redirect");
                    if (idx == 7) return upstreamUrl("/cdn/rel-redirect");
                    return upstreamUrl("/cdn/loop");
                },
                null,
                null,
                null,
                null
        );
        proxy.setActiveSession(session);

        // Malformed IV with newline injection must be omitted from playlist
        assertFalse(session.playlistBody.contains("0x01\n#EXT-X-ENDLIST"));
        assertTrue(session.playlistBody.contains("IV=0x01"));

        // Serve sparse segment index 5
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/seg/5.ts")
                .build()).execute()) {
            assertEquals(200, resp.code());
            assertArrayEquals(cleanSeg, resp.body().bytes());
        }

        // Relative redirect resolves cleanly and returns segment
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/seg/7.ts")
                .build()).execute()) {
            assertEquals(200, resp.code());
            assertArrayEquals(cleanSeg, resp.body().bytes());
        }

        // Redirect loop exceeds max hops and fails safely with 502 WITHOUT retrying the full loop (6 hops, not 12)
        pathHits.remove("/cdn/loop");
        long loopStartMs = System.nanoTime() / 1_000_000L;
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/seg/8.ts")
                .build()).execute()) {
            assertEquals(502, resp.code());
        }
        long loopElapsedMs = (System.nanoTime() / 1_000_000L) - loopStartMs;
        assertEquals(6, pathHits.get("/cdn/loop").get());
        assertTrue("Expected non-retryable redirect loop failure without retry sleep, took " + loopElapsedMs + "ms",
                loopElapsedMs < 1500L);

        // Redirect with missing Location fails immediately with 502 in a single upstream hit
        routes.put("/cdn/no-location", new MockRoute(302, new byte[0], null));
        routes.put("/cdn/final-hop-ssrf-0", new MockRoute(302, new byte[0], "/cdn/final-hop-ssrf-1"));
        routes.put("/cdn/final-hop-ssrf-1", new MockRoute(302, new byte[0], "/cdn/final-hop-ssrf-2"));
        routes.put("/cdn/final-hop-ssrf-2", new MockRoute(302, new byte[0], "/cdn/final-hop-ssrf-3"));
        routes.put("/cdn/final-hop-ssrf-3", new MockRoute(302, new byte[0], "/cdn/final-hop-ssrf-4"));
        routes.put("/cdn/final-hop-ssrf-4", new MockRoute(302, new byte[0], "/cdn/final-hop-ssrf-5"));
        routes.put("/cdn/final-hop-ssrf-5", new MockRoute(302, new byte[0], "http://192.168.1.1/secret"));
        List<LocalHlsProxyServer.SegmentSpec> edgeSegs = Arrays.asList(
                new LocalHlsProxyServer.SegmentSpec(
                        0, 6.0, upstreamUrl("/cdn/no-location"),
                        "AES-128", upstreamUrl("/cdn/no-location"), null, false),
                new LocalHlsProxyServer.SegmentSpec(
                        1, 6.0, upstreamUrl("/cdn/final-hop-ssrf-0"))
        );
        LocalHlsProxyServer.ManifestSession edgeSession = new LocalHlsProxyServer.ManifestSession(
                505, 6, edgeSegs,
                (token, idx, forceRefresh) -> idx == 0
                        ? upstreamUrl("/cdn/no-location")
                        : upstreamUrl("/cdn/final-hop-ssrf-0"),
                null, null, null, null);
        proxy.setActiveSession(edgeSession);

        pathHits.remove("/cdn/no-location");
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/505/seg/0.ts")
                .build()).execute()) {
            assertEquals(502, resp.code());
        }
        assertEquals(1, pathHits.get("/cdn/no-location").get());

        pathHits.remove("/cdn/no-location");
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/505/key/0")
                .build()).execute()) {
            assertEquals(502, resp.code());
        }
        assertEquals(1, pathHits.get("/cdn/no-location").get());

        // Final redirect hop targeting private IP must still return 403 Forbidden (not 502)
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/505/seg/1.ts")
                .build()).execute()) {
            assertEquals(403, resp.code());
        }

        // Single DNS lookup via OkHttp validating Dns hook (zero duplicate lookup before OkHttp),
        // and zero DNS lookup for literal IP SSRF blocking.
        proxy.setActiveSession(session);
        AtomicInteger dnsLookups = new AtomicInteger(0);
        OkHttpClient countingClient = client.newBuilder()
                .dns(hostname -> {
                    dnsLookups.incrementAndGet();
                    return java.util.Collections.singletonList(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
                })
                .build();
        LocalHlsProxyServer strictProxy = new LocalHlsProxyServer(countingClient);
        strictProxy.start();
        try {
            List<LocalHlsProxyServer.SegmentSpec> dnsSegs = Arrays.asList(
                    new LocalHlsProxyServer.SegmentSpec(0, 6.0, "http://rebind.invalid/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(1, 6.0, "http://169.254.169.254/latest/meta-data/"),
                    new LocalHlsProxyServer.SegmentSpec(2, 6.0, "http://[::1]/secret"),
                    new LocalHlsProxyServer.SegmentSpec(3, 6.0, "http://[::ffff:127.0.0.1]/secret")
            );
            strictProxy.setActiveSession(new LocalHlsProxyServer.ManifestSession(
                    606, 6, dnsSegs, null, null, null, null, null));

            try (Response resp = client.newCall(new Request.Builder()
                    .url("http://127.0.0.1:" + strictProxy.getPort() + "/session/606/seg/0.ts")
                    .build()).execute()) {
                assertEquals(403, resp.code());
            }
            assertEquals(1, dnsLookups.get());

            dnsLookups.set(0);
            for (int idx = 1; idx <= 3; idx++) {
                try (Response resp = client.newCall(new Request.Builder()
                        .url("http://127.0.0.1:" + strictProxy.getPort() + "/session/606/seg/" + idx + ".ts")
                        .build()).execute()) {
                    assertEquals(403, resp.code());
                }
            }
            assertEquals(0, dnsLookups.get());
        } finally {
            strictProxy.stop();
        }
        proxy.setActiveSession(session);

        // Key fetch deterministically retries after first 503 and succeeds on 2nd attempt
        keyAttemptCounter.set(0);
        flipKeyBodyOnSecondAttempt = keyBytes;
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/key/0")
                .build()).execute()) {
            assertEquals(200, resp.code());
            assertEquals(2, keyAttemptCounter.get());
            assertArrayEquals(keyBytes, resp.body().bytes());
        } finally {
            flipKeyBodyOnSecondAttempt = null;
        }

        // Redirect to private RFC1918 IP is blocked immediately with 403 and zero retries
        pathHits.remove("/cdn/evil-redirect");
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/seg/6.ts")
                .build()).execute()) {
            assertEquals(403, resp.code());
        }
        assertEquals(1, pathHits.get("/cdn/evil-redirect").get());

        // Key redirect to private RFC1918 IP is blocked immediately with 403 and zero retries
        pathHits.remove("/cdn/evil-key-redirect");
        try (Response resp = client.newCall(new Request.Builder()
                .url("http://127.0.0.1:" + proxy.getPort() + "/session/404/key/1")
                .build()).execute()) {
            assertEquals(403, resp.code());
        }
        assertEquals(1, pathHits.get("/cdn/evil-key-redirect").get());

        // Extended SSRF IP range checks (IPv6 ULA, loopback, IPv4-mapped IPv6, CGNAT, 0/8, benchmark, TEST-NET,
        // NAT64 local-use, 6to4 private IPv4, Teredo, unspecified, and non-canonical IPv4 literals)
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[fd00::1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[::1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[::]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[::ffff:127.0.0.1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[::ffff:192.168.1.1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[64:ff9b::127.0.0.1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[64:ff9b:1::1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[2002:7f00:0001::1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://[2001:0000::1]/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://100.64.0.1/status", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://0.1.2.3/foo", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://198.18.0.1/bench", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://192.0.2.1/test", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://2130706433/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://0x7f000001/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://0177.0.0.1/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://0177.0.0.01/secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://127.0.0.1./secret", false));
        assertFalse(LocalHlsProxyServer.isSafeUpstreamUrl("http://127.1/secret", false));
        assertTrue(LocalHlsProxyServer.isSafeUpstreamUrl("https://93.184.216.34/a.ts", false));
        assertTrue(LocalHlsProxyServer.isAllowedHostHeader(null, 8080));
        assertFalse(LocalHlsProxyServer.isAllowedHostHeader("", 8080));
        assertFalse(LocalHlsProxyServer.isAllowedHostHeader("   ", 8080));

        // Non-canonical IPv4 literals must also be blocked with 403 and zero DNS lookups at runtime
        AtomicInteger nonCanonDns = new AtomicInteger(0);
        OkHttpClient nonCanonClient = client.newBuilder()
                .dns(hostname -> {
                    nonCanonDns.incrementAndGet();
                    return java.util.Collections.singletonList(InetAddress.getByAddress(new byte[]{93, (byte) 184, (byte) 216, 34}));
                })
                .build();
        LocalHlsProxyServer nonCanonProxy = new LocalHlsProxyServer(nonCanonClient);
        nonCanonProxy.start();
        try {
            List<LocalHlsProxyServer.SegmentSpec> ncSegs = Arrays.asList(
                    new LocalHlsProxyServer.SegmentSpec(0, 6.0, "http://2130706433/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(1, 6.0, "http://0x7f000001/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(2, 6.0, "http://0177.0.0.1/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(3, 6.0, "http://127.1/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(4, 6.0, "http://[2002:7f00:0001::1]/seg.ts"),
                    new LocalHlsProxyServer.SegmentSpec(5, 6.0, "http://[64:ff9b:1::1]/seg.ts")
            );
            nonCanonProxy.setActiveSession(new LocalHlsProxyServer.ManifestSession(
                    707, 6, ncSegs, null, null, null, null, null));
            for (int idx = 0; idx < ncSegs.size(); idx++) {
                try (Response resp = client.newCall(new Request.Builder()
                        .url("http://127.0.0.1:" + nonCanonProxy.getPort() + "/session/707/seg/" + idx + ".ts")
                        .build()).execute()) {
                    assertEquals("Expected 403 for non-canonical/private literal index " + idx, 403, resp.code());
                }
            }
            assertEquals("Expected zero DNS lookups for IP literals", 0, nonCanonDns.get());
        } finally {
            nonCanonProxy.stop();
        }
    }

    private String sendRawHttp(int port, String rawRequest) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            out.write(rawRequest.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
                String s = baos.toString(StandardCharsets.US_ASCII.name());
                if (s.contains("\r\n\r\n")) {
                    break;
                }
            }
            return baos.toString(StandardCharsets.US_ASCII.name());
        }
    }

    @Test
    public void excessiveHeaderCountAndOversizedLinesReturn431() throws Exception {
        byte[] cleanSeg = buildTsPayload(4);
        proxy.setActiveSession(new LocalHlsProxyServer.ManifestSession(
                808,
                6,
                java.util.Collections.singletonList(new LocalHlsProxyServer.SegmentSpec(0, 6.0, upstreamUrl("/cdn/h.bin"))),
                null, null, null, null, null));
        routes.put("/cdn/h.bin", new MockRoute(200, cleanSeg));
        int port = proxy.getPort();
        String path = "/session/808/playlist.m3u8";

        // 1. Exactly 64 headers (Host + 63 X-H headers) -> 200 OK
        StringBuilder exactly64 = new StringBuilder();
        exactly64.append("GET ").append(path).append(" HTTP/1.1\r\n");
        exactly64.append("Host: 127.0.0.1:").append(port).append("\r\n");
        for (int i = 1; i < 64; i++) {
            exactly64.append("X-H").append(i).append(": v\r\n");
        }
        exactly64.append("\r\n");
        String resp64 = sendRawHttp(port, exactly64.toString());
        assertTrue("Expected 200 for exactly 64 headers, got: " + resp64,
                resp64.startsWith("HTTP/1.1 200 OK\r\n"));

        // 2. 65 headers (exceeds MAX_HEADER_LINES=64) -> 431 Request Header Fields Too Large
        StringBuilder tooMany65 = new StringBuilder();
        tooMany65.append("GET ").append(path).append(" HTTP/1.1\r\n");
        tooMany65.append("Host: 127.0.0.1:").append(port).append("\r\n");
        for (int i = 1; i < 65; i++) {
            tooMany65.append("X-H").append(i).append(": v\r\n");
        }
        tooMany65.append("\r\n");
        String resp65 = sendRawHttp(port, tooMany65.toString());
        assertTrue("Expected 431 for 65 headers, got: " + resp65,
                resp65.startsWith("HTTP/1.1 431 Request Header Fields Too Large\r\n"));

        // 3. Exact 4096-byte header line -> 200 OK
        String prefix = "X-Pad: ";
        StringBuilder pad4096 = new StringBuilder(prefix);
        while (pad4096.length() < 4096) {
            pad4096.append('a');
        }
        String respExactLine = sendRawHttp(port,
                "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n" + pad4096 + "\r\n\r\n");
        assertTrue("Expected 200 for 4096-byte header line, got: " + respExactLine,
                respExactLine.startsWith("HTTP/1.1 200 OK\r\n"));

        // 4. 4097-byte header line (exceeds MAX_HEADER_LINE_BYTES=4096) -> 431
        String respTooLongHeader = sendRawHttp(port,
                "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n" + pad4096 + "a\r\n\r\n");
        assertTrue("Expected 431 for 4097-byte header line, got: " + respTooLongHeader,
                respTooLongHeader.startsWith("HTTP/1.1 431 Request Header Fields Too Large\r\n"));

        // 5. Oversized request line -> 431
        StringBuilder longPath = new StringBuilder("/session/808/playlist.m3u8?");
        while (longPath.length() < 4100) {
            longPath.append('q');
        }
        String respLongReqLine = sendRawHttp(port,
                "GET " + longPath + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n\r\n");
        assertTrue("Expected 431 for oversized request line, got: " + respLongReqLine,
                respLongReqLine.startsWith("HTTP/1.1 431 Request Header Fields Too Large\r\n"));

        // 6. Carriage-return flood exceeding MAX_HEADER_LINE_BYTES + 1 -> 431
        StringBuilder crFlood = new StringBuilder("GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n");
        for (int i = 0; i < 4200; i++) {
            crFlood.append('\r');
        }
        crFlood.append('\n').append("\r\n");
        String respCrFlood = sendRawHttp(port, crFlood.toString());
        assertTrue("Expected 431 for CR flood, got: " + respCrFlood,
                respCrFlood.startsWith("HTTP/1.1 431 Request Header Fields Too Large\r\n"));
    }

    @Test
    public void duplicateHostBareCrAndTotalHeaderCapAreRejected() throws Exception {
        proxy.setActiveSession(new LocalHlsProxyServer.ManifestSession(
                909,
                6,
                java.util.Collections.singletonList(new LocalHlsProxyServer.SegmentSpec(0, 6.0, upstreamUrl("/cdn/h.bin"))),
                null, null, null, null, null));
        int port = proxy.getPort();
        String path = "/session/909/playlist.m3u8";

        // 1. Duplicate Host header (RFC 9112 §3.2 Host-validation bypass attempt) -> 400 Bad Request
        String dupHostResp = sendRawHttp(port,
                "GET " + path + " HTTP/1.1\r\n"
                        + "Host: evil.example.com\r\n"
                        + "Host: 127.0.0.1:" + port + "\r\n\r\n");
        assertTrue("Expected 400 for duplicate Host headers, got: " + dupHostResp,
                dupHostResp.startsWith("HTTP/1.1 400 Bad Request\r\n"));

        // 2. Bare embedded CR inside header line -> 400 Bad Request
        String bareCrResp = sendRawHttp(port,
                "GET " + path + " HTTP/1.1\r\n"
                        + "Host: 127.0.0.1:" + port + "\r\n"
                        + "X-Smuggle: foo\rbar\r\n\r\n");
        assertTrue("Expected 400 for bare embedded CR, got: " + bareCrResp,
                bareCrResp.startsWith("HTTP/1.1 400 Bad Request\r\n"));

        // 3. Total header block exceeding 32 KiB (9 headers x ~4000 bytes) -> 431
        StringBuilder hugeVal = new StringBuilder();
        while (hugeVal.length() < 3990) {
            hugeVal.append('v');
        }
        StringBuilder totalTooBig = new StringBuilder();
        totalTooBig.append("GET ").append(path).append(" HTTP/1.1\r\n");
        totalTooBig.append("Host: 127.0.0.1:").append(port).append("\r\n");
        for (int i = 0; i < 9; i++) {
            totalTooBig.append("X-B").append(i).append(": ").append(hugeVal).append("\r\n");
        }
        totalTooBig.append("\r\n");
        String totalResp = sendRawHttp(port, totalTooBig.toString());
        assertTrue("Expected 431 when total header block exceeds 32 KiB, got: " + totalResp,
                totalResp.startsWith("HTTP/1.1 431 Request Header Fields Too Large\r\n"));
    }
}
