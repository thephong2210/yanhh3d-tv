package com.yanhh3d.tv;

import com.yanhh3d.tv.util.LocalHlsProxyServer;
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
    private LocalHlsProxyServer proxy;
    private OkHttpClient client;

    private static final class MockRoute {
        final int statusCode;
        final byte[] body;

        MockRoute(int statusCode, byte[] body) {
            this.statusCode = statusCode;
            this.body = body;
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

        proxy = new LocalHlsProxyServer(client);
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
}
