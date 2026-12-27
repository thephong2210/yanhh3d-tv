package com.yanhh3d.tv.util;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Hardened loopback HTTP/1.1 proxy serving a clean VOD HLS playlist (including AES-128 key proxying)
 * and stripping decoy preambles from streamfree MPEG-TS segments via bounded streaming I/O.
 */
public final class LocalHlsProxyServer {

    private static final int PROBE_TARGET_BYTES = TsStreamUnwrapper.MAX_PROBE_OFFSET;
    private static final int STREAM_BUFFER_BYTES = 32 * 1024;
    private static final int CLIENT_SOCKET_TIMEOUT_MS = 30_000;
    private static final int MAX_HEADER_LINE_BYTES = 4096;
    private static final int MAX_HEADER_LINES = 64;
    private static final int MAX_TOTAL_HEADER_BYTES = 32 * 1024;
    private static final int MAX_KEY_BYTES = 256;
    private static final int MAX_ACCEPT_ERRORS = 16;
    private static final int MAX_UPSTREAM_REDIRECTS = 5;

    private static final class HeaderTooLargeException extends IOException {
        HeaderTooLargeException(String message) {
            super(message);
        }
    }

    private static final class MalformedHeaderLineException extends IOException {
        MalformedHeaderLineException(String message) {
            super(message);
        }
    }

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static final Pattern PLAYLIST_PATH_PATTERN =
            Pattern.compile("^/session/(\\d+)/playlist\\.m3u8(?:\\?.*)?$");
    private static final Pattern SEGMENT_PATH_PATTERN =
            Pattern.compile("^/session/(\\d+)/seg/(\\d+)\\.ts(?:\\?.*)?$");
    private static final Pattern KEY_PATH_PATTERN =
            Pattern.compile("^/session/(\\d+)/key/(\\d+)(?:\\?.*)?$");
    private static final Pattern RANGE_HEADER_PATTERN =
            Pattern.compile("^bytes=(\\d*)-(\\d*)$", Pattern.CASE_INSENSITIVE);

    public interface FragmentUrlResolver {
        String resolveUrl(int sessionToken, int segmentIndex, boolean forceRefresh);
    }

    public interface StreamFailureListener {
        void onUnwrappedSegmentInvalid(int sessionToken, int segmentIndex, String reason);
    }

    public static final class SegmentSpec {
        public final int index;
        public final double durationSec;
        public final String fallbackUrl;
        public final String keyMethod;
        public final String keyUri;
        public final String keyIvHex;
        public final boolean discontinuity;

        public SegmentSpec(int index, double durationSec, String fallbackUrl) {
            this(index, durationSec, fallbackUrl, null, null, null, false);
        }

        public SegmentSpec(
                int index,
                double durationSec,
                String fallbackUrl,
                String keyMethod,
                String keyUri,
                String keyIvHex,
                boolean discontinuity) {
            this.index = index;
            this.durationSec = durationSec > 0d ? durationSec : 10.0d;
            this.fallbackUrl = fallbackUrl;
            this.keyMethod = keyMethod == null ? "" : keyMethod.trim().toUpperCase(Locale.ROOT);
            this.keyUri = keyUri == null ? "" : keyUri.trim();
            this.keyIvHex = keyIvHex == null ? "" : keyIvHex.trim();
            this.discontinuity = discontinuity;
        }
    }

    public static final class ManifestSession {
        public final int token;
        public final int targetDurationSec;
        public final List<SegmentSpec> segments;
        public final String playlistBody;
        public final Map<Integer, String> keyUrlById;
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
            Map<Integer, String> keys = new LinkedHashMap<>();
            this.playlistBody = buildVodPlaylist(token, this.targetDurationSec, this.segments, keys);
            this.keyUrlById = Collections.unmodifiableMap(keys);
            this.resolver = resolver;
            this.failureListener = failureListener;
            this.refererHeader = refererHeader;
            this.originHeader = originHeader;
            this.userAgentHeader = userAgentHeader;
        }
    }

    public static int generateSessionToken() {
        return 100_000 + SECURE_RANDOM.nextInt(Integer.MAX_VALUE - 100_001);
    }

    private final OkHttpClient httpClient;
    private final boolean allowLoopbackUpstream;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger threadCounter = new AtomicInteger(0);
    private ServerSocket serverSocket;
    private ExecutorService executor;
    private Thread acceptThread;
    private volatile ManifestSession activeSession;
    private volatile int boundPort = -1;

    public LocalHlsProxyServer(OkHttpClient httpClient) {
        this(httpClient, false);
    }

    private static final class BlockedUpstreamHostException extends UnknownHostException {
        BlockedUpstreamHostException(String message) {
            super(message);
        }
    }

    private enum UpstreamStatus {
        OK,
        BLOCKED_UNSAFE,
        NON_RETRYABLE,
        TRANSIENT
    }

    private static final class UpstreamResult {
        final Response response;
        final UpstreamStatus status;

        UpstreamResult(Response response, UpstreamStatus status) {
            this.response = response;
            this.status = status;
        }
    }

    LocalHlsProxyServer(OkHttpClient httpClient, boolean allowLoopbackUpstreamForTest) {
        final Dns baseDns = httpClient.dns();
        this.allowLoopbackUpstream = allowLoopbackUpstreamForTest;
        this.httpClient = httpClient.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .dns(hostname -> {
                    if (allowLoopbackUpstream && isLoopbackHostname(hostname)) {
                        return baseDns.lookup(hostname);
                    }
                    List<InetAddress> addrs = baseDns.lookup(hostname);
                    if (addrs == null || addrs.isEmpty()) {
                        throw new UnknownHostException(hostname);
                    }
                    for (InetAddress addr : addrs) {
                        if (!isPublicGlobalAddress(addr)) {
                            throw new BlockedUpstreamHostException("Blocked non-public address: " + hostname);
                        }
                    }
                    return addrs;
                })
                .build();
    }

    public synchronized int start() throws IOException {
        if (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            return boundPort;
        }
        InetAddress loopback = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        serverSocket = new ServerSocket(0, 32, loopback);
        int port = serverSocket.getLocalPort();
        boundPort = port;
        running.set(true);
        executor = new ThreadPoolExecutor(
                2,
                10,
                30L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32),
                r -> {
                    Thread t = new Thread(r, "hls-proxy-" + threadCounter.incrementAndGet());
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.AbortPolicy());
        acceptThread = new Thread(this::acceptLoop, "hls-proxy-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return port;
    }

    public synchronized int getPort() {
        if (!running.get() || serverSocket == null || serverSocket.isClosed()) {
            return -1;
        }
        return boundPort;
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
        boundPort = -1;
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
        return buildVodPlaylist(token, targetDurationSec, segments, new LinkedHashMap<>());
    }

    private static String buildVodPlaylist(
            int token,
            int targetDurationSec,
            List<SegmentSpec> segments,
            Map<Integer, String> keyUrlOut) {
        StringBuilder sb = new StringBuilder(Math.max(128, (segments == null ? 0 : segments.size()) * 48));
        sb.append("#EXTM3U\n");
        sb.append("#EXT-X-VERSION:3\n");
        sb.append("#EXT-X-MEDIA-SEQUENCE:0\n");
        sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n");
        sb.append("#EXT-X-TARGETDURATION:").append(Math.max(1, targetDurationSec)).append('\n');

        String lastKeySignature = "";
        Map<String, Integer> keyIdByUrl = new LinkedHashMap<>();
        int nextKeyId = 0;

        if (segments != null) {
            for (int i = 0; i < segments.size(); i++) {
                SegmentSpec seg = segments.get(i);
                if (seg != null && seg.discontinuity && i > 0) {
                    sb.append("#EXT-X-DISCONTINUITY\n");
                }
                if (seg != null && "AES-128".equals(seg.keyMethod) && !seg.keyUri.isEmpty()) {
                    String sig = seg.keyMethod + "|" + seg.keyUri + "|" + seg.keyIvHex;
                    if (!sig.equals(lastKeySignature)) {
                        Integer keyId = keyIdByUrl.get(seg.keyUri);
                        if (keyId == null) {
                            keyId = nextKeyId++;
                            keyIdByUrl.put(seg.keyUri, keyId);
                            keyUrlOut.put(keyId, seg.keyUri);
                        }
                        sb.append("#EXT-X-KEY:METHOD=AES-128,URI=\"/session/")
                                .append(token).append("/key/").append(keyId).append("\"");
                        if (isSafeIvHex(seg.keyIvHex)) {
                            sb.append(",IV=").append(seg.keyIvHex);
                        }
                        sb.append('\n');
                        lastKeySignature = sig;
                    }
                } else if (!lastKeySignature.isEmpty()) {
                    sb.append("#EXT-X-KEY:METHOD=NONE\n");
                    lastKeySignature = "";
                }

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

    public static boolean isAllowedHostHeader(String hostHeader, int expectedPort) {
        if (hostHeader == null || expectedPort <= 0) {
            return true; // HTTP/1.0 callers without Host header are ignored safely on loopback socket
        }
        String h = hostHeader.trim().toLowerCase(Locale.ROOT);
        if (h.isEmpty()) {
            return false;
        }
        return h.equals("127.0.0.1:" + expectedPort)
                || h.equals("localhost:" + expectedPort)
                || h.equals("127.0.0.1")
                || h.equals("localhost");
    }

    private static boolean isLoopbackHostname(String host) {
        return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host);
    }

    private static boolean isSafeIvHex(String iv) {
        if (iv == null || iv.isEmpty() || iv.length() > 66) {
            return false;
        }
        return iv.matches("^0[xX][0-9a-fA-F]+$");
    }

    static boolean isPublicGlobalAddress(InetAddress addr) {
        if (addr == null
                || addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()) {
            return false;
        }
        byte[] raw = addr.getAddress();
        if (addr instanceof Inet4Address && raw.length == 4) {
            return isPublicGlobalIpv4(raw[0] & 0xFF, raw[1] & 0xFF, raw[2] & 0xFF, raw[3] & 0xFF);
        }
        if (addr instanceof Inet6Address && raw.length == 16) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            int b2 = raw[2] & 0xFF;
            int b3 = raw[3] & 0xFF;
            // Unique Local Addresses fc00::/7
            if ((b0 & 0xFE) == 0xFC) return false;
            // Link-local fe80::/10
            if (b0 == 0xFE && (b1 & 0xC0) == 0x80) return false;
            // Documentation 2001:db8::/32
            if (b0 == 0x20 && b1 == 0x01 && b2 == 0x0D && b3 == 0xB8) return false;
            // Teredo tunneling 2001:0000::/32
            if (b0 == 0x20 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) return false;
            // 6to4 2002::/16 embedding a non-public IPv4 address in bytes 2..5
            if (b0 == 0x20 && b1 == 0x02) {
                if (!isPublicGlobalIpv4(b2, b3, raw[4] & 0xFF, raw[5] & 0xFF)) {
                    return false;
                }
            }
            // Deprecated IPv4-compatible ::/96
            boolean firstTenZero = true;
            for (int i = 0; i < 10; i++) {
                if (raw[i] != 0) {
                    firstTenZero = false;
                    break;
                }
            }
            if (firstTenZero && raw[10] == 0 && raw[11] == 0) {
                return false;
            }
            // IPv4-mapped IPv6 ::ffff:0:0/96
            if (firstTenZero && (raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF) {
                return isPublicGlobalIpv4(raw[12] & 0xFF, raw[13] & 0xFF, raw[14] & 0xFF, raw[15] & 0xFF);
            }
            // NAT64 local-use prefix 64:ff9b:1::/48 (RFC 8215)
            if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B && raw[4] == 0x00 && raw[5] == 0x01) {
                return false;
            }
            // NAT64 well-known prefix 64:ff9b::/96
            if (b0 == 0x00 && b1 == 0x64 && b2 == 0xFF && b3 == 0x9B) {
                boolean midZero = true;
                for (int i = 4; i < 12; i++) {
                    if (raw[i] != 0) {
                        midZero = false;
                        break;
                    }
                }
                if (midZero) {
                    return isPublicGlobalIpv4(raw[12] & 0xFF, raw[13] & 0xFF, raw[14] & 0xFF, raw[15] & 0xFF);
                }
            }
        }
        return true;
    }

    private static boolean isPublicGlobalIpv4(int b0, int b1, int b2, int b3) {
        if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) return false;
        if (b0 == 100 && (b1 & 0xC0) == 64) return false; // CGNAT 100.64.0.0/10
        if (b0 == 169 && b1 == 254) return false; // Link-local / metadata
        if (b0 == 172 && b1 >= 16 && b1 <= 31) return false; // RFC1918
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return false; // IETF protocol / TEST-NET-1
        if (b0 == 192 && b1 == 168) return false; // RFC1918
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return false; // Benchmarking 198.18.0.0/15
        if (b0 == 198 && b1 == 51 && b2 == 100) return false; // TEST-NET-2
        if (b0 == 203 && b1 == 0 && b2 == 113) return false; // TEST-NET-3
        return true;
    }

    private static boolean isNumericOrHexLabel(String label) {
        if (label == null || label.isEmpty()) {
            return false;
        }
        if (label.length() >= 2 && label.charAt(0) == '0'
                && (label.charAt(1) == 'x' || label.charAt(1) == 'X')) {
            for (int i = 2; i < label.length(); i++) {
                char c = label.charAt(i);
                boolean isHex = (c >= '0' && c <= '9')
                        || (c >= 'a' && c <= 'f')
                        || (c >= 'A' && c <= 'F');
                if (!isHex) {
                    return false;
                }
            }
            return true;
        }
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static int parseCanonicalIpv4Octet(String label) {
        if (label == null || label.isEmpty() || label.length() > 3) {
            return -1;
        }
        if (label.length() > 1 && label.charAt(0) == '0') {
            return -1; // reject ambiguous octal/leading-zero octets (e.g. 0177)
        }
        int val = 0;
        for (int i = 0; i < label.length(); i++) {
            char c = label.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            val = val * 10 + (c - '0');
        }
        return val <= 255 ? val : -1;
    }

    /**
     * Validates literal IPv4 (including rejecting non-canonical octal/hex/integer/short forms per WHATWG §3.5)
     * and literal IPv6 hosts without performing DNS.
     * Returns {@code Boolean.TRUE} if safe public literal, {@code Boolean.FALSE} if unsafe/ambiguous literal,
     * or {@code null} if {@code host} is a regular DNS hostname.
     */
    private static Boolean evaluateLiteralIpHost(String host) {
        if (host == null || host.isEmpty()) {
            return Boolean.FALSE;
        }
        String h = host;
        if (h.startsWith("[") && h.endsWith("]") && h.length() > 2) {
            h = h.substring(1, h.length() - 1);
        }
        if (h.indexOf(':') >= 0) {
            if (h.indexOf('%') >= 0) {
                return Boolean.FALSE; // reject scoped/zone-id IPv6 literals
            }
            try {
                return isPublicGlobalAddress(InetAddress.getByName(h));
            } catch (Exception e) {
                return Boolean.FALSE;
            }
        }
        boolean hasTrailingDot = h.endsWith(".");
        String trimmed = h;
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return Boolean.FALSE;
        }
        int lastDot = trimmed.lastIndexOf('.');
        String lastLabel = lastDot >= 0 ? trimmed.substring(lastDot + 1) : trimmed;
        if (!isNumericOrHexLabel(lastLabel)) {
            return null; // regular domain name; defer to DNS check
        }
        if (hasTrailingDot) {
            return Boolean.FALSE;
        }
        String[] parts = trimmed.split("\\.", -1);
        if (parts.length != 4) {
            return Boolean.FALSE; // integer/short/oversized numeric IPv4 literal
        }
        int b0 = parseCanonicalIpv4Octet(parts[0]);
        int b1 = parseCanonicalIpv4Octet(parts[1]);
        int b2 = parseCanonicalIpv4Octet(parts[2]);
        int b3 = parseCanonicalIpv4Octet(parts[3]);
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) {
            return Boolean.FALSE; // octal/hex/leading-zero/out-of-range octet
        }
        return isPublicGlobalIpv4(b0, b1, b2, b3);
    }

    private static boolean isSafeParsedTargetWithoutDns(HttpUrl parsed, boolean allowLoopback) {
        if (parsed == null) {
            return false;
        }
        String scheme = parsed.scheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            return false;
        }
        String host = parsed.host();
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (allowLoopback && isLoopbackHostname(host)) {
            return true;
        }
        Boolean literalDecision = evaluateLiteralIpHost(host);
        if (literalDecision != null) {
            return literalDecision;
        }
        // Hostnames are validated in OkHttp's Dns hook (single lookup, prevents DNS-rebinding TOCTOU)
        return true;
    }

    public static boolean isSafeUpstreamUrl(String url, boolean allowLoopback) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        HttpUrl parsed = HttpUrl.parse(url.trim());
        if (parsed == null) {
            return false;
        }
        String scheme = parsed.scheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            return false;
        }
        String host = parsed.host();
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (allowLoopback && isLoopbackHostname(host)) {
            return true;
        }
        Boolean literalDecision = evaluateLiteralIpHost(host);
        if (literalDecision != null) {
            return literalDecision;
        }
        try {
            InetAddress[] addrs = InetAddress.getAllByName(host);
            for (InetAddress addr : addrs) {
                if (!isPublicGlobalAddress(addr)) {
                    return false;
                }
            }
        } catch (Exception e) {
            return false;
        }
        return true;
    }

    private void acceptLoop() {
        int consecutiveErrors = 0;
        while (running.get()) {
            ServerSocket srv = serverSocket;
            if (srv == null || srv.isClosed()) {
                break;
            }
            try {
                Socket client = srv.accept();
                consecutiveErrors = 0;
                ExecutorService pool = executor;
                if (!running.get() || pool == null || pool.isShutdown()) {
                    closeQuietly(client);
                    break;
                }
                try {
                    pool.execute(() -> handleClient(client));
                } catch (RejectedExecutionException rejected) {
                    closeQuietly(client);
                }
            } catch (IOException ignored) {
                if (!running.get()) {
                    break;
                }
                consecutiveErrors++;
                if (consecutiveErrors >= MAX_ACCEPT_ERRORS) {
                    break;
                }
                try {
                    Thread.sleep(Math.min(500L, 40L * consecutiveErrors));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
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

            String requestLine;
            String rangeHeader = null;
            String hostHeader = null;
            String method;
            String path;
            try {
                requestLine = readHttpLine(in);
                if (requestLine == null || requestLine.isEmpty()) {
                    return;
                }
                int totalHeaderBytes = requestLine.length() + 2;
                if (totalHeaderBytes > MAX_TOTAL_HEADER_BYTES) {
                    throw new HeaderTooLargeException("Total headers too large");
                }
                String[] parts = requestLine.split("\\s+");
                if (parts.length < 2) {
                    writeSimpleResponse(out, 400, "Bad Request", "text/plain", new byte[0], true);
                    return;
                }
                method = parts[0].toUpperCase(Locale.US);
                path = parts[1];
                for (int i = 0; ; i++) {
                    String line = readHttpLine(in);
                    if (line == null || line.isEmpty()) {
                        break;
                    }
                    if (i >= MAX_HEADER_LINES) {
                        throw new HeaderTooLargeException("Too many header lines");
                    }
                    totalHeaderBytes += line.length() + 2;
                    if (totalHeaderBytes > MAX_TOTAL_HEADER_BYTES) {
                        throw new HeaderTooLargeException("Total headers too large");
                    }
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        String name = line.substring(0, colon).trim();
                        String val = line.substring(colon + 1).trim();
                        if ("Range".equalsIgnoreCase(name)) {
                            rangeHeader = val;
                        } else if ("Host".equalsIgnoreCase(name)) {
                            // RFC 9112 §3.2: reject duplicate Host headers to prevent Host validation bypass
                            if (hostHeader != null) {
                                writeSimpleResponse(out, 400, "Bad Request", "text/plain", new byte[0], true);
                                return;
                            }
                            hostHeader = val;
                        }
                    }
                }
            } catch (HeaderTooLargeException tooLarge) {
                writeSimpleResponse(out, 431, "Request Header Fields Too Large", "text/plain", new byte[0], true);
                return;
            } catch (MalformedHeaderLineException malformed) {
                writeSimpleResponse(out, 400, "Bad Request", "text/plain", new byte[0], true);
                return;
            }

            if (hostHeader != null && !isAllowedHostHeader(hostHeader, getPort())) {
                writeSimpleResponse(out, 403, "Forbidden", "text/plain", new byte[0], true);
                return;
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

            Matcher keyMatcher = KEY_PATH_PATTERN.matcher(path);
            if (keyMatcher.matches()) {
                int token = parseIntSafe(keyMatcher.group(1), -1);
                int keyId = parseIntSafe(keyMatcher.group(2), -1);
                ManifestSession session = activeSession;
                if (session == null || session.token != token || !session.keyUrlById.containsKey(keyId)) {
                    writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
                    return;
                }
                serveKey(session, session.keyUrlById.get(keyId), headOnly, out);
                return;
            }

            Matcher segMatcher = SEGMENT_PATH_PATTERN.matcher(path);
            if (segMatcher.matches()) {
                int token = parseIntSafe(segMatcher.group(1), -1);
                int index = parseIntSafe(segMatcher.group(2), -1);
                ManifestSession session = activeSession;
                SegmentSpec spec = findSegmentSpec(session, index);
                if (session == null || session.token != token || spec == null) {
                    writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
                    return;
                }
                serveSegment(session, index, spec, headOnly, rangeHeader, out);
                return;
            }

            writeSimpleResponse(out, 404, "Not Found", "text/plain", new byte[0], true);
        } catch (SocketTimeoutException ignored) {
        } catch (IOException ignored) {
        } finally {
            closeQuietly(client);
        }
    }

    private static SegmentSpec findSegmentSpec(ManifestSession session, int index) {
        if (session == null || index < 0) {
            return null;
        }
        if (index < session.segments.size()) {
            SegmentSpec direct = session.segments.get(index);
            if (direct != null && direct.index == index) {
                return direct;
            }
        }
        for (SegmentSpec s : session.segments) {
            if (s != null && s.index == index) {
                return s;
            }
        }
        return null;
    }

    private void serveKey(ManifestSession session, String keyUrl, boolean headOnly, OutputStream out) throws IOException {
        UpstreamResult first = executeUpstreamGet(session, keyUrl);
        if (first.status == UpstreamStatus.BLOCKED_UNSAFE) {
            writeSimpleResponse(out, 403, "Forbidden", "text/plain", new byte[0], true);
            return;
        }
        if (first.status == UpstreamStatus.NON_RETRYABLE) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }
        Response response = first.response;
        if (response == null || isTransientStatus(response.code())) {
            closeQuietly(response);
            try {
                Thread.sleep(150L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            UpstreamResult retry = executeUpstreamGet(session, keyUrl);
            if (retry.status == UpstreamStatus.BLOCKED_UNSAFE) {
                writeSimpleResponse(out, 403, "Forbidden", "text/plain", new byte[0], true);
                return;
            }
            if (retry.status == UpstreamStatus.NON_RETRYABLE) {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                return;
            }
            response = retry.response;
        }
        if (response == null) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }
        try {
            if (!response.isSuccessful() || response.body() == null) {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                return;
            }
            byte[] keyBytes = readBoundedKey(response.body().byteStream(), MAX_KEY_BYTES);
            if (keyBytes == null || keyBytes.length == 0) {
                writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                return;
            }
            writeSimpleResponse(out, 200, "OK", "application/octet-stream", keyBytes, headOnly);
        } finally {
            closeQuietly(response);
        }
    }

    private static boolean isTransientStatus(int code) {
        return code == 500 || code == 502 || code == 503 || code == 504;
    }

    private static byte[] readBoundedKey(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(32);
        byte[] buf = new byte[64];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                return null;
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private void serveSegment(
            ManifestSession session,
            int index,
            SegmentSpec spec,
            boolean headOnly,
            String rangeHeader,
            OutputStream out) throws IOException {
        long rangeStart = -1L;
        long rangeEnd = -1L;
        long suffixLength = -1L;
        boolean hasRange = false;
        if (rangeHeader != null && !rangeHeader.isEmpty()) {
            Matcher rm = RANGE_HEADER_PATTERN.matcher(rangeHeader);
            if (!rm.matches()) {
                writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                return;
            }
            String startStr = rm.group(1);
            String endStr = rm.group(2);
            if ((startStr == null || startStr.isEmpty()) && (endStr == null || endStr.isEmpty())) {
                writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                return;
            }
            if (startStr == null || startStr.isEmpty()) {
                suffixLength = parseLongSafe(endStr, -1L);
                if (suffixLength <= 0L) {
                    writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                    return;
                }
            } else {
                rangeStart = parseLongSafe(startStr, -1L);
                rangeEnd = (endStr == null || endStr.isEmpty()) ? -1L : parseLongSafe(endStr, -1L);
                if (rangeStart < 0L || (rangeEnd >= 0L && rangeEnd < rangeStart)) {
                    writeSimpleResponse(out, 416, "Range Not Satisfiable", "text/plain", new byte[0], true);
                    return;
                }
            }
            hasRange = true;
        }

        String url = resolveSegmentUrl(session, index, spec, false);
        if (url == null || url.isEmpty()) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }

        UpstreamResult first = executeUpstreamGet(session, url);
        if (first.status == UpstreamStatus.BLOCKED_UNSAFE) {
            writeSimpleResponse(out, 403, "Forbidden", "text/plain", new byte[0], true);
            return;
        }
        if (first.status == UpstreamStatus.NON_RETRYABLE) {
            writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
            return;
        }
        Response response = first.response;
        boolean isTransientServerError = response != null && isTransientStatus(response.code());
        boolean isAuthOrExpiryError = response != null
                && (response.code() == 403 || response.code() == 404 || response.code() == 410);
        if (response == null || isTransientServerError || isAuthOrExpiryError) {
            boolean allowSameUrlRetry = (response == null) || isTransientServerError;
            closeQuietly(response);
            if (allowSameUrlRetry) {
                try {
                    Thread.sleep(150L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                }
            }
            String refreshedUrl = resolveSegmentUrl(session, index, spec, true);
            String retryUrl = (refreshedUrl != null && !refreshedUrl.isEmpty())
                    ? refreshedUrl
                    : (allowSameUrlRetry ? url : null);
            if (retryUrl != null && (allowSameUrlRetry || !retryUrl.equals(url))) {
                UpstreamResult retry = executeUpstreamGet(session, retryUrl);
                if (retry.status == UpstreamStatus.BLOCKED_UNSAFE) {
                    writeSimpleResponse(out, 403, "Forbidden", "text/plain", new byte[0], true);
                    return;
                }
                if (retry.status == UpstreamStatus.NON_RETRYABLE) {
                    writeSimpleResponse(out, 502, "Bad Gateway", "text/plain", new byte[0], true);
                    return;
                }
                response = retry.response;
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
                // Dispatch failure notification BEFORE flushing 422 so clients observe consistent state
                notifyInvalidSegment(session, index, "no_ts_sync");
                writeSimpleResponse(out, 422, "Unprocessable Entity", "text/plain", new byte[0], true);
                return;
            }

            long cleanTotalLen = (upstreamLength >= 0 && upstreamLength >= tsOff)
                    ? (upstreamLength - tsOff)
                    : -1L;

            // Per RFC 9110 §14.2: when total length is unknown, return 200 OK instead of invalid 206.
            if (hasRange && cleanTotalLen >= 0) {
                if (suffixLength > 0L) {
                    rangeStart = Math.max(0L, cleanTotalLen - suffixLength);
                    rangeEnd = cleanTotalLen - 1L;
                }
                if (rangeStart >= cleanTotalLen) {
                    writeRangeNotSatisfiable(out, cleanTotalLen);
                    return;
                }
                long actualEnd = (rangeEnd < 0 || rangeEnd >= cleanTotalLen)
                        ? (cleanTotalLen - 1)
                        : rangeEnd;
                long responseLen = actualEnd - rangeStart + 1;

                StringBuilder hdr = new StringBuilder(160);
                hdr.append("HTTP/1.1 206 Partial Content\r\n");
                hdr.append("Content-Type: video/mp2t\r\n");
                hdr.append("Cache-Control: no-store\r\n");
                hdr.append("Accept-Ranges: bytes\r\n");
                hdr.append("Content-Range: bytes ")
                        .append(rangeStart).append('-').append(actualEnd)
                        .append('/').append(cleanTotalLen).append("\r\n");
                hdr.append("Content-Length: ").append(responseLen).append("\r\n");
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
                if (cleanTotalLen >= 0) {
                    hdr.append("Accept-Ranges: bytes\r\n");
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

    private static boolean hasBlockedHostCause(Throwable t) {
        Throwable cur = t;
        for (int depth = 0; cur != null && depth < 6; depth++) {
            if (cur instanceof BlockedUpstreamHostException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private UpstreamResult executeUpstreamGet(ManifestSession session, String initialUrl) {
        String currentUrl = initialUrl;
        for (int hop = 0; hop <= MAX_UPSTREAM_REDIRECTS; hop++) {
            HttpUrl parsed = currentUrl == null ? null : HttpUrl.parse(currentUrl.trim());
            if (!isSafeParsedTargetWithoutDns(parsed, allowLoopbackUpstream)) {
                return new UpstreamResult(null, UpstreamStatus.BLOCKED_UNSAFE);
            }
            Response response = null;
            try {
                Request.Builder rb = new Request.Builder()
                        .url(parsed)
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
                response = httpClient.newCall(rb.build()).execute();
                int code = response.code();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String rawLocation = response.header("Location");
                    String location = rawLocation != null ? rawLocation.trim() : null;
                    HttpUrl next = (location != null && !location.isEmpty())
                            ? parsed.resolve(location)
                            : null;
                    closeQuietly(response);
                    if (next == null) {
                        return new UpstreamResult(null, UpstreamStatus.NON_RETRYABLE);
                    }
                    if (!isSafeParsedTargetWithoutDns(next, allowLoopbackUpstream)) {
                        return new UpstreamResult(null, UpstreamStatus.BLOCKED_UNSAFE);
                    }
                    if (hop == MAX_UPSTREAM_REDIRECTS) {
                        return new UpstreamResult(null, UpstreamStatus.NON_RETRYABLE);
                    }
                    currentUrl = next.toString();
                    continue;
                }
                return new UpstreamResult(response, UpstreamStatus.OK);
            } catch (Exception e) {
                closeQuietly(response);
                return new UpstreamResult(
                        null,
                        hasBlockedHostCause(e) ? UpstreamStatus.BLOCKED_UNSAFE : UpstreamStatus.TRANSIENT);
            }
        }
        return new UpstreamResult(null, UpstreamStatus.NON_RETRYABLE);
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
        long remaining = maxWriteBytes;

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
        int rawBytes = 0;
        boolean sawCr = false;
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (++rawBytes > MAX_HEADER_LINE_BYTES + 1) {
                throw new HeaderTooLargeException("Header line too long");
            }
            if (b == '\r') {
                sawCr = true;
            } else {
                if (sawCr) {
                    throw new MalformedHeaderLineException("Embedded CR in header line");
                }
                if (baos.size() >= MAX_HEADER_LINE_BYTES) {
                    throw new HeaderTooLargeException("Header line too long");
                }
                baos.write(b);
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
