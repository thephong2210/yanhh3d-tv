package com.yanhh3d.tv.util;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Loopback HTTP/1.1 proxy serving a clean VOD HLS playlist and stripping
 * decoy preambles from streamfree MPEG-TS segments via bounded streaming I/O.
 */
public final class LocalHlsProxyServer {

    private static final int PROBE_TARGET_BYTES = 5120;
    private static final int STREAM_BUFFER_BYTES = 32 * 1024;
    private static final int CLIENT_SOCKET_TIMEOUT_MS = 30_000;
    private static final int MAX_HEADER_LINE_BYTES = 4096;
    private static final int MAX_HEADER_LINES = 64;

    private static final Pattern PLAYLIST_PATH_PATTERN =
            Pattern.compile("^/session/(\\d+)/playlist\\.m3u8(?:\\?.*)?$");
    private static final Pattern SEGMENT_PATH_PATTERN =
            Pattern.compile("^/session/(\\d+)/seg/(\\d+)\\.ts(?:\\?.*)?$");
    private static final Pattern RANGE_HEADER_PATTERN =
            Pattern.compile("^bytes=(\\d+)-(\\d*)$", Pattern.CASE_INSENSITIVE);

    public interface FragmentUrlResolver {
        /**
         * Resolves the upstream CDN URL for {@code segmentIndex}. Implementations may block briefly
         * (e.g. invoking JS flush) and return {@code null} on failure.
         */
        String resolveUrl(int sessionToken, int segmentIndex, boolean forceRefresh);
    }

    public interface StreamFailureListener {
        /**
         * Invoked when a segment cannot be unwrapped into valid 188-byte MPEG-TS packets.
         */
        void onUnwrappedSegmentInvalid(int sessionToken, int segmentIndex, String reason);
    }

    public static final class SegmentSpec {
        public final int index;
        public final double durationSec;
        public final String fallbackUrl;

        public SegmentSpec(int index, double durationSec, String fallbackUrl) {
            this.index = index;
            this.durationSec = durationSec > 0d ? durationSec : 10.0d;
            this.fallbackUrl = fallbackUrl;
        }
    }

    public static final class ManifestSession {
        public final int token;
        public final int targetDurationSec;
        public final List<SegmentSpec> segments;
        public final String playlistBody;
        public final FragmentUrlResolver resolver;
        public final StreamFailureListener failureListener;
        public final String refererHeader;
        public final String originHeader;
        public final String userAgentHeader;

        public ManifestSession(
                int token,
                int targetDurationSec,
                List<SegmentSpec> segments,
                FragmentUrlResolver resolver,
                StreamFailureListener failureListener,
                String refererHeader,
                String originHeader,
                String userAgentHeader) {
            this.token = token;
            this.segments = segments != null
                    ? Collections.unmodifiableList(segments)
                    : Collections.emptyList();
            this.targetDurationSec = computeTargetDuration(targetDurationSec, this.segments);
            this.playlistBody = buildVodPlaylist(token, this.targetDurationSec, this.segments);
            this.resolver = resolver;
            this.failureListener = failureListener;
            this.refererHeader = refererHeader;
            this.originHeader = originHeader;
            this.userAgentHeader = userAgentHeader;
        }
    }

    private final OkHttpClient httpClient;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger threadCounter = new AtomicInteger(0);
    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;
    private volatile ManifestSession activeSession;

    public LocalHlsProxyServer(OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public synchronized int start() throws IOException {
        if (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            return serverSocket.getLocalPort();
        }
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        serverSocket = new ServerSocket(0, 32, loopback);
        int port = serverSocket.getLocalPort();
        running.set(true);
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "hls-proxy-" + threadCounter.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        acceptThread = new Thread(this::acceptLoop, "hls-proxy-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return port;
    }

    public int getPort() {
        ServerSocket s = serverSocket;
        return (s != null && !s.isClosed()) ? s.getLocalPort() : -1;
    }

    public void setActiveSession(ManifestSession session) {
        this.activeSession = session;
    }

    public void clearSessionIfMatches(int token) {
        ManifestSession current = this.activeSession;
        if (current != null && current.token == token) {
            this.activeSession = null;
        }
    }

    public String getPlaylistUrl(int sessionToken) {
        int port = getPort();
        if (port <= 0) {
            return null;
        }
        return "http://127.0.0.1:" + port + "/session/" + sessionToken + "/playlist.m3u8";
    }

    public synchronized void stop() {
        running.set(false);
        activeSession = null;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        acceptThread = null;
    }

    public static int computeTargetDuration(int reportedTargetDuration, List<SegmentSpec> segments) {
        int maxDur = Math.max(1, reportedTargetDuration);
        if (segments != null) {
            for (SegmentSpec seg : segments) {
                if (seg != null && seg.durationSec > 0d) {
                    int ceil = (int) Math.ceil(seg.durationSec);
                    if (ceil > maxDur) {
                        maxDur = ceil;
                    }
                }
            }
        }
        return maxDur;
    }

    public static String buildVodPlaylist(int token, int targetDurationSec, List<SegmentSpec> segments) {
        StringBuilder sb = new StringBuilder(Math.max(128, (segments == null ? 0 : segments.size()) * 44));
        sb.append("#EXTM3U\n");
        sb.append("#EXT-X-VERSION:3\n");
        sb.append("#EXT-X-MEDIA-SEQUENCE:0\n");
        sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n");
        sb.append("#EXT-X-TARGETDURATION:").append(Math.max(1, targetDurationSec)).append('\n');
        if (segments != null) {
            for (int i = 0; i < segments.size(); i++) {
                SegmentSpec seg = segments.get(i);
                double dur = (seg != null && seg.durationSec > 0d) ? seg.durationSec : 10.0d;
                int segIdx = (seg != null) ? seg.index : i;
                sb.append("#EXTINF:")
                        .append(String.format(Locale.US, "%.6f", dur))
                        .append(",\n");
                sb.append("/session/").append(token).append("/seg/").append(segIdx).append(".ts\n");
            }
        }
        sb.append("#EXT-X-ENDLIST\n");
        return sb.toString();
    }

    private void acceptLoop() {
        while (running.get()) {
            ServerSocket srv = serverSocket;
            if (srv == null || srv.isClosed()) {
                break;
            }
            try {
                Socket client = srv.accept();
                ExecutorService pool = executor;
                if (!running.get() || pool == null || pool.isShutdown()) {
                    closeQuietly(client);
                    break;
                }
                pool.execute(() -> handleClient(client));
            } catch (IOException ignored) {
                if (!running.get()) {
                    break;
                }
            }
        }
    }

    private void handleClient(Socket client) {
        try {
            client.setSoTimeout(CLIENT_SOCKET_TIMEOUT_MS);
            client.setTcpNoDelay(true);
            BufferedInputStream in = new BufferedInputStream(client.getInputStream(), 4096);
            BufferedOutputStream out = new BufferedOutputStream(client.getOutputStream(), STREAM_BUFFER_BYTES);

            String requestLine = readHttpLine(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split("\\s+");
            if (parts.length < 2) {
                writeSimpleResponse(out, 400, "Bad Request", "text/plain", new byte[0], true);
                return;
            }
            String method = parts[0].toUpperCase(Locale.US);
            String path = parts[1];
            String rangeHeader = null;
            for (int i = 0; i < MAX_HEADER_LINES; i++) {
                String line = readHttpLine(in);
                if (line == null || line.isEmpty()) {
                    break;
                }
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String name = line.substring(0, colon).trim();
                    if ("Range".equalsIgnoreCase(name)) {
                        rangeHeader = line.substring(colon + 1).trim();
                    }
                }
            }

            boolean headOnly = "HEAD".equals(method);
            if (!"GET".equals(method) && !headOnly) {
                writeSimpleResponse(out, 405, "Method Not Allowed", "text/plain", new byte[0], true);
                return;
            }

            Matcher playlistMatcher = PLAYLIST_PATH_PATTERN.matcher(path);
            if (playlistMatcher.matches()) {
                int token = parseIntSafe(playlistMatcher.group(1), -1);
                ManifestSession session = activeSession;
                if (session == null || session.token != token) {
                    writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
                    return;
                }
                byte[] body = session.playlistBody.getBytes(StandardCharsets.UTF_8);
                writeSimpleResponse(out, 200, "OK", "application/vnd.apple.mpegurl", body, headOnly);
                return;
            }

            Matcher segMatcher = SEGMENT_PATH_PATTERN.matcher(path);
            if (segMatcher.matches()) {
                int token = parseIntSafe(segMatcher.group(1), -1);
                int index = parseIntSafe(segMatcher.group(2), -1);
                ManifestSession session = activeSession;
                if (session == null || session.token != token
                        || index < 0 || index >= session.segments.size()) {
                    writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
                    return;
                }
                serveSegment(session, index, headOnly, rangeHeader, out);
                return;
            }

            writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
        } catch (SocketTimeoutException ignored) {
        } catch (IOException ignored) {
        } finally {
            closeQuietly(client);
        }
    }

    private void serveSegment(
            ManifestSession session,
            int index,
            boolean headOnly,
            String rangeHeader,
            OutputStream out) throws IOException {
        long rangeStart = -1L;
        long rangeEnd = -1L;
        boolean hasRange = false;
        if (rangeHeader != null && !rangeHeader.isEmpty()) {
            Matcher rm = RANGE_HEADER_PATTERN.matcher(rangeHeader);
            if (!rm.matches()) {
                writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                return;
            }
            rangeStart = parseLongSafe(rm.group(1), -1L);
            String endStr = rm.group(2);
            rangeEnd = (endStr == null || endStr.isEmpty()) ? -1L : parseLongSafe(endStr, -1L);
            if (rangeStart < 0 || (rangeEnd >= 0 && rangeEnd < rangeStart)) {
                writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                return;
            }
            hasRange = true;
        }

        SegmentSpec spec = session.segments.get(index);
        String url = resolveSegmentUrl(session, index, spec, false);
        if (url == null || url.isEmpty()) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }

        Response response = executeUpstreamGet(session, url);
        boolean isTransientServerError = response != null
                && (response.code() == 500 || response.code() == 502
                        || response.code() == 503 || response.code() == 504);
        boolean isAuthOrExpiryError = response != null
                && (response.code() == 403 || response.code() == 404 || response.code() == 410);
        if (response == null || isTransientServerError || isAuthOrExpiryError) {
            boolean allowSameUrlRetry = (response == null) || isTransientServerError;
            closeQuietly(response);
            String refreshedUrl = resolveSegmentUrl(session, index, spec, true);
            String retryUrl = (refreshedUrl != null && !refreshedUrl.isEmpty())
                    ? refreshedUrl
                    : (allowSameUrlRetry ? url : null);
            if (retryUrl != null && (allowSameUrlRetry || !retryUrl.equals(url))) {
                response = executeUpstreamGet(session, retryUrl);
            } else {
                response = null;
            }
        }

        if (response == null) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }

        try {
            if (!response.isSuccessful()) {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                return;
            }
            ResponseBody body = response.body();
            if (body == null) {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                return;
            }

            long upstreamLength = body.contentLength();
            InputStream upstreamStream = body.byteStream();
            byte[] probe = new byte[PROBE_TARGET_BYTES];
            int probeLen = readProbeBytes(upstreamStream, probe);
            int tsOff = TsStreamUnwrapper.findTsSyncOffset(probe, probeLen);
            if (tsOff < 0) {
                writeSimpleResponse(out, 422, "Unprocessable Entity", "text/plain", new byte[0], true);
                notifyInvalidSegment(session, index, "no_ts_sync");
                return;
            }

            long cleanTotalLen = (upstreamLength >= 0 && upstreamLength >= tsOff)
                    ? (upstreamLength - tsOff)
                    : -1L;

            if (hasRange) {
                if (cleanTotalLen >= 0 && rangeStart >= cleanTotalLen) {
                    writeRangeNotSatisfiable(out, cleanTotalLen);
                    return;
                }
                long actualEnd = -1L;
                if (cleanTotalLen >= 0) {
                    actualEnd = (rangeEnd < 0 || rangeEnd >= cleanTotalLen)
                            ? (cleanTotalLen - 1)
                            : rangeEnd;
                } else if (rangeEnd >= 0) {
                    actualEnd = rangeEnd;
                }
                long responseLen = (actualEnd >= 0) ? (actualEnd - rangeStart + 1) : -1L;

                StringBuilder hdr = new StringBuilder(160);
                hdr.append("HTTP/1.1 206 Partial Content\r\n");
                hdr.append("Content-Type: video/mp2t\r\n");
                hdr.append("Cache-Control: no-store\r\n");
                hdr.append("Accept-Ranges: bytes\r\n");
                if (cleanTotalLen >= 0 && actualEnd >= 0) {
                    hdr.append("Content-Range: bytes ")
                            .append(rangeStart).append('-').append(actualEnd)
                            .append('/').append(cleanTotalLen).append("\r\n");
                }
                if (responseLen >= 0) {
                    hdr.append("Content-Length: ").append(responseLen).append("\r\n");
                }
                hdr.append("Connection: close\r\n\r\n");
                out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
                if (headOnly) {
                    out.flush();
                    return;
                }
                streamRangeFromUnwrapped(
                        probe, tsOff, probeLen, upstreamStream, out, rangeStart, responseLen);
            } else {
                StringBuilder hdr = new StringBuilder(128);
                hdr.append("HTTP/1.1 200 OK\r\n");
                hdr.append("Content-Type: video/mp2t\r\n");
                hdr.append("Cache-Control: no-store\r\n");
                hdr.append("Accept-Ranges: bytes\r\n");
                if (cleanTotalLen >= 0) {
                    hdr.append("Content-Length: ").append(cleanTotalLen).append("\r\n");
                }
                hdr.append("Connection: close\r\n\r\n");
                out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
                if (headOnly) {
                    out.flush();
                    return;
                }
                if (probeLen > tsOff) {
                    out.write(probe, tsOff, probeLen - tsOff);
                }
                transferRemaining(upstreamStream, out, -1L);
            }
            out.flush();
        } finally {
            closeQuietly(response);
        }
    }

    private String resolveSegmentUrl(
            ManifestSession session,
            int index,
            SegmentSpec spec,
            boolean forceRefresh) {
        if (session.resolver != null) {
            String resolved = session.resolver.resolveUrl(session.token, index, forceRefresh);
            if (resolved != null && !resolved.isEmpty()) {
                return resolved;
            }
        }
        return (!forceRefresh && spec != null) ? spec.fallbackUrl : null;
    }

    private Response executeUpstreamGet(ManifestSession session, String url) {
        try {
            Request.Builder rb = new Request.Builder()
                    .url(url)
                    .get()
                    .header("Accept", "*/*");
            if (session.userAgentHeader != null && !session.userAgentHeader.isEmpty()) {
                rb.header("User-Agent", session.userAgentHeader);
            }
            if (session.refererHeader != null && !session.refererHeader.isEmpty()) {
                rb.header("Referer", session.refererHeader);
            }
            if (session.originHeader != null && !session.originHeader.isEmpty()) {
                rb.header("Origin", session.originHeader);
            }
            return httpClient.newCall(rb.build()).execute();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void notifyInvalidSegment(ManifestSession session, int index, String reason) {
        ManifestSession current = activeSession;
        if (current != null && current.token == session.token && session.failureListener != null) {
            session.failureListener.onUnwrappedSegmentInvalid(session.token, index, reason);
        }
    }

    private static int readProbeBytes(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    private static void streamRangeFromUnwrapped(
            byte[] probe,
            int tsOff,
            int probeLen,
            InputStream upstream,
            OutputStream out,
            long skipBytes,
            long maxWriteBytes) throws IOException {
        long toSkip = skipBytes;
        long remaining = maxWriteBytes; // < 0 means unbounded to EOF

        int probeAvail = Math.max(0, probeLen - tsOff);
        if (probeAvail > 0) {
            if (toSkip >= probeAvail) {
                toSkip -= probeAvail;
            } else {
                int startIdx = tsOff + (int) toSkip;
                int writable = probeLen - startIdx;
                if (remaining >= 0 && writable > remaining) {
                    writable = (int) remaining;
                }
                toSkip = 0;
                if (writable > 0) {
                    out.write(probe, startIdx, writable);
                    if (remaining >= 0) {
                        remaining -= writable;
                    }
                }
            }
        }

        if (remaining == 0) {
            return;
        }

        byte[] buf = new byte[STREAM_BUFFER_BYTES];
        while (toSkip > 0) {
            int step = (int) Math.min(buf.length, toSkip);
            int n = upstream.read(buf, 0, step);
            if (n < 0) {
                return;
            }
            toSkip -= n;
        }

        transferRemaining(upstream, out, remaining, buf);
    }

    private static void transferRemaining(
            InputStream in,
            OutputStream out,
            long maxWriteBytes) throws IOException {
        transferRemaining(in, out, maxWriteBytes, new byte[STREAM_BUFFER_BYTES]);
    }

    private static void transferRemaining(
            InputStream in,
            OutputStream out,
            long maxWriteBytes,
            byte[] buf) throws IOException {
        long remaining = maxWriteBytes;
        while (remaining != 0) {
            int toRead = remaining < 0 ? buf.length : (int) Math.min(buf.length, remaining);
            int n = in.read(buf, 0, toRead);
            if (n < 0) {
                break;
            }
            out.write(buf, 0, n);
            if (remaining > 0) {
                remaining -= n;
            }
        }
    }

    private static void writeSimpleResponse(
            OutputStream out,
            int status,
            String reason,
            String contentType,
            byte[] body,
            boolean headOnly) throws IOException {
        StringBuilder hdr = new StringBuilder(128);
        hdr.append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n");
        hdr.append("Content-Type: ").append(contentType).append("\r\n");
        hdr.append("Cache-Control: no-store\r\n");
        hdr.append("Content-Length: ").append(body.length).append("\r\n");
        hdr.append("Connection: close\r\n\r\n");
        out.write(hdr.toString().getBytes(StandardCharsets.US_ASCII));
        if (!headOnly && body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    private static void writeRangeNotSatisfiable(OutputStream out, long totalLen) throws IOException {
        String hdr = "HTTP/1.1 416 Range Not Satisfiable\r\n"
                + "Content-Range: bytes */" + totalLen + "\r\n"
                + "Content-Length: 0\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private static String readHttpLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                baos.write(b);
                if (baos.size() > MAX_HEADER_LINE_BYTES) {
                    throw new EOFException("Header line too long");
                }
            }
        }
        if (b == -1 && baos.size() == 0) {
            return null;
        }
        return baos.toString(StandardCharsets.US_ASCII.name());
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long parseLongSafe(String s, long fallback) {
        try {
            return Long.parseLong(s);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static void closeQuietly(Response response) {
        if (response != null) {
            response.close();
        }
    }
}
