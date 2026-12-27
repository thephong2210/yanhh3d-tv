package com.yanhh3d.tv.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.yanhh3d.tv.model.CategoryOption;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.SeriesDetail;
import com.yanhh3d.tv.model.ServerOption;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import okhttp3.Cache;
import okhttp3.CacheControl;
import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class YanRepository {

    public static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 11; Smart TV Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    public static final List<CategoryOption> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            new CategoryOption("moi-cap-nhat", "Mới cập nhật", YanParser.BASE_URL + "/yanhh3d-moi-cap-nhat"),
            new CategoryOption("xem-nhieu", "Xem nhiều", YanParser.BASE_URL + "/top-yanhh3d-xem-nhieu"),
            new CategoryOption("hoan-thanh", "Hoàn thành", YanParser.BASE_URL + "/yanhh3d-hoan-thanh"),
            new CategoryOption("tu-tien", "Tu Tiên", YanParser.BASE_URL + "/tu-tien"),
            new CategoryOption("tien-hiep", "Tiên Hiệp", YanParser.BASE_URL + "/tien-hiep"),
            new CategoryOption("kiem-hiep", "Kiếm Hiệp", YanParser.BASE_URL + "/kiem-hiep"),
            new CategoryOption("xuyen-khong", "Xuyên Không", YanParser.BASE_URL + "/xuyen-khong"),
            new CategoryOption("trung-sinh", "Trùng Sinh", YanParser.BASE_URL + "/trung-sinh"),
            new CategoryOption("co-trang", "Cổ Trang", YanParser.BASE_URL + "/co-trang"),
            new CategoryOption("do-thi", "Đô Thị", YanParser.BASE_URL + "/do-thi"),
            new CategoryOption("hien-dai", "Hiện Đại", YanParser.BASE_URL + "/hien-dai"),
            new CategoryOption("hai-huoc", "Hài Hước", YanParser.BASE_URL + "/hai-huoc")
    ));

    public static final List<CategoryOption> WEEK_DAYS = Collections.unmodifiableList(Arrays.asList(
            new CategoryOption("thu-2", "Thứ Hai", ""),
            new CategoryOption("thu-3", "Thứ Ba", ""),
            new CategoryOption("thu-4", "Thứ Tư", ""),
            new CategoryOption("thu-5", "Thứ Năm", ""),
            new CategoryOption("thu-6", "Thứ Sáu", ""),
            new CategoryOption("thu-7", "Thứ Bảy", ""),
            new CategoryOption("chu-nhat", "Chủ Nhật", "")
    ));

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    public interface HomeCallback {
        void onResult(HomeData data, boolean fromOfflineCache);
        void onError(String message);
    }

    public static class PageResult {
        public final List<MovieItem> items;
        public final boolean hasNext;

        public PageResult(List<MovieItem> items, boolean hasNext) {
            this.items = items == null ? Collections.emptyList() : items;
            this.hasNext = hasNext;
        }
    }

    public static class EmbedResult {
        public final String iframeUrl;
        public final String serverType;
        public final String serverLabel;
        public final List<ServerOption> servers;
        public final List<String> attemptedTypes;

        public EmbedResult(String iframeUrl, String serverType, String serverLabel, List<ServerOption> servers) {
            this(iframeUrl, serverType, serverLabel, servers, Collections.singletonList(serverType));
        }

        public EmbedResult(
                String iframeUrl,
                String serverType,
                String serverLabel,
                List<ServerOption> servers,
                List<String> attemptedTypes) {
            this.iframeUrl = iframeUrl;
            this.serverType = serverType;
            this.serverLabel = serverLabel;
            this.servers = servers == null ? Collections.emptyList() : servers;
            this.attemptedTypes = attemptedTypes == null ? Collections.emptyList() : attemptedTypes;
        }
    }

    public static final long HTTP_DISK_CACHE_BYTES = 6L * 1024L * 1024L;
    public static final long IMAGE_DISK_CACHE_BYTES = 24L * 1024L * 1024L;
    public static final int MAX_MEMORY_CACHE_ENTRIES = 12;
    public static final int MAX_EMBED_CACHE_ENTRIES = 24;
    public static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_SNAPSHOT_BYTES = 1024 * 1024;

    static final class ResponseTooLargeException extends IOException {
        ResponseTooLargeException(String message) {
            super(message);
        }
    }

    private static final class ExposedByteArrayOutputStream extends ByteArrayOutputStream {
        ExposedByteArrayOutputStream(int size) {
            super(size);
        }

        byte[] rawBuffer() {
            return buf;
        }
    }

    static String readResponseBodyBounded(ResponseBody body, int maxBytes) throws IOException {
        if (body == null) {
            return "";
        }
        try (ResponseBody closeable = body) {
            long declaredLen = closeable.contentLength();
            if (declaredLen > maxBytes) {
                throw new ResponseTooLargeException(
                        "Phản hồi máy chủ vượt quá giới hạn an toàn (" + maxBytes + " bytes)");
            }
            MediaType contentType = closeable.contentType();
            Charset charset = contentType != null ? contentType.charset(StandardCharsets.UTF_8) : StandardCharsets.UTF_8;
            if (charset == null) {
                charset = StandardCharsets.UTF_8;
            }
            ExposedByteArrayOutputStream baos = new ExposedByteArrayOutputStream(
                    declaredLen > 0 && declaredLen <= 65_536L ? (int) declaredLen : 8192);
            byte[] buf = new byte[8192];
            long total = 0L;
            try (InputStream in = closeable.byteStream()) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    total += n;
                    if (total > maxBytes) {
                        throw new ResponseTooLargeException(
                                "Phản hồi máy chủ vượt quá giới hạn an toàn (" + maxBytes + " bytes)");
                    }
                    baos.write(buf, 0, n);
                }
            }
            byte[] raw = baos.rawBuffer();
            int len = baos.size();
            int offset = 0;
            if (StandardCharsets.UTF_8.equals(charset)
                    && len >= 3
                    && (raw[0] & 0xFF) == 0xEF
                    && (raw[1] & 0xFF) == 0xBB
                    && (raw[2] & 0xFF) == 0xBF) {
                offset = 3;
            }
            return new String(raw, offset, len - offset, charset);
        }
    }

    private static class CacheEntry {
        final String data;
        final long expiresAt;

        CacheEntry(String data, long expiresAt) {
            this.data = data;
            this.expiresAt = expiresAt;
        }
    }

    private static volatile YanRepository instance;
    private static volatile File httpCacheDir;
    private static volatile File imageCacheDir;
    private static volatile File snapshotDir;

    private volatile OkHttpClient client;
    private volatile OkHttpClient imageClient;
    private volatile OkHttpClient embedClient;
    private volatile OkHttpClient noCacheClient;
    private final ExecutorService executor;
    private final Handler mainHandler;
    private final ServerHealthTracker healthTracker = new ServerHealthTracker();
    private final AtomicReference<RequestHandle> activeLiveSearch = new AtomicReference<>();

    private final Map<String, CacheEntry> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(MAX_MEMORY_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > MAX_MEMORY_CACHE_ENTRIES;
                }
            });

    // Separate tiny cache for validated player.php embed responses (survives mild memory trims)
    private final Map<String, CacheEntry> embedCache = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(MAX_EMBED_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > MAX_EMBED_CACHE_ENTRIES;
                }
            });

    private YanRepository() {
        OkHttpClient.Builder baseBuilder = new OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(18, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true);
        OkHttpClient base = baseBuilder.build();
        this.noCacheClient = base;
        this.embedClient = base.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build();
        this.client = httpCacheDir != null
                ? base.newBuilder().cache(new Cache(httpCacheDir, HTTP_DISK_CACHE_BYTES)).build()
                : base;
        this.imageClient = imageCacheDir != null
                ? base.newBuilder().cache(new Cache(imageCacheDir, IMAGE_DISK_CACHE_BYTES)).build()
                : base;
        this.executor = Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "YanRepoPool");
            t.setDaemon(true);
            return t;
        });
        Handler h = null;
        try {
            Looper main = Looper.getMainLooper();
            if (main != null) {
                h = new Handler(main);
            }
        } catch (Throwable ignored) {
        }
        this.mainHandler = h;
    }

    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        File root = context.getApplicationContext().getCacheDir();
        initCacheDir(new File(root, "http_cache"));
        initImageCacheDir(new File(root, "img_cache"));
        snapshotDir = new File(root, "snapshots");
    }

    public static synchronized void initCacheDir(File dir) {
        if (dir == null) {
            return;
        }
        httpCacheDir = dir;
        if (instance != null && instance.client.cache() == null) {
            instance.client = instance.noCacheClient.newBuilder()
                    .cache(new Cache(dir, HTTP_DISK_CACHE_BYTES))
                    .build();
        }
    }

    public static synchronized void initImageCacheDir(File dir) {
        if (dir == null) {
            return;
        }
        imageCacheDir = dir;
        if (instance != null && instance.imageClient.cache() == null) {
            instance.imageClient = instance.noCacheClient.newBuilder()
                    .cache(new Cache(dir, IMAGE_DISK_CACHE_BYTES))
                    .build();
        }
    }

    public static synchronized void initSnapshotDirForTest(File dir) {
        snapshotDir = dir;
    }

    public static synchronized void resetForTest() {
        YanRepository prev = instance;
        instance = null;
        httpCacheDir = null;
        imageCacheDir = null;
        snapshotDir = null;
        if (prev != null) {
            prev.cache.clear();
            prev.embedCache.clear();
            prev.healthTracker.reset();
            prev.executor.shutdownNow();
        }
        YanParser.setBaseUrl(YanParser.BASE_URL);
    }

    public static synchronized YanRepository getInstance() {
        if (instance == null) {
            instance = new YanRepository();
        }
        return instance;
    }

    public static List<CategoryOption> getDynamicCategories() {
        String base = YanParser.getBaseUrl();
        List<CategoryOption> out = new ArrayList<>(CATEGORIES.size());
        for (CategoryOption c : CATEGORIES) {
            String path = c.url.startsWith(YanParser.BASE_URL)
                    ? c.url.substring(YanParser.BASE_URL.length())
                    : ("/" + c.slug);
            out.add(new CategoryOption(c.slug, c.label, base + path));
        }
        return out;
    }

    public static void trimMemoryCache() {
        YanRepository repo = instance;
        if (repo != null) {
            repo.clearMemoryCache();
        }
    }

    public static void trimHtmlMemoryCacheOnly() {
        YanRepository repo = instance;
        if (repo != null) {
            repo.cache.clear();
        }
    }

    public void clearMemoryCache() {
        cache.clear();
        embedCache.clear();
    }

    public void clearAllCaches() {
        clearMemoryCache();
        healthTracker.reset();
        try {
            Cache c = client.cache();
            if (c != null) c.evictAll();
        } catch (IOException ignored) {
        }
        try {
            Cache ic = imageClient.cache();
            if (ic != null) ic.evictAll();
        } catch (IOException ignored) {
        }
        deleteHomeSnapshot();
    }

    public long getDiskCacheSizeBytes() {
        long total = 0L;
        total += dirSize(httpCacheDir);
        total += dirSize(imageCacheDir);
        total += dirSize(snapshotDir);
        return total;
    }

    private static long dirSize(File dir) {
        if (dir == null || !dir.exists()) return 0L;
        File[] files = dir.listFiles();
        if (files == null) return 0L;
        long sum = 0L;
        for (File f : files) {
            sum += f.isDirectory() ? dirSize(f) : f.length();
        }
        return sum;
    }

    public int getMemoryCacheSize() {
        return cache.size();
    }

    public int getEmbedCacheSize() {
        return embedCache.size();
    }

    public ServerHealthTracker getHealthTracker() {
        return healthTracker;
    }

    void putMemoryCacheForTest(String key, String data, long ttlMs) {
        cache.put(key, new CacheEntry(data, System.currentTimeMillis() + ttlMs));
    }

    public OkHttpClient getHttpClient() {
        return client;
    }

    public OkHttpClient getImageHttpClient() {
        return imageClient;
    }

    public OkHttpClient getSharedHttpClientNoCache() {
        return noCacheClient;
    }

    public void pingSource(Callback<String> cb) {
        executor.execute(() -> {
            long start = System.currentTimeMillis();
            String base = YanParser.getBaseUrl();
            Request req = new Request.Builder()
                    .url(base + "/")
                    .head()
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("User-Agent", USER_AGENT)
                    .build();
            try (Response resp = embedClient.newCall(req).execute()) {
                long ms = Math.max(1L, System.currentTimeMillis() - start);
                postSuccess(cb, "HTTP " + resp.code() + " • " + ms + " ms (" + base + ")");
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public RequestHandle loadHome(boolean forceRefresh, Callback<HomeData> cb) {
        return loadHomeWithSource(forceRefresh, new HomeCallback() {
            @Override
            public void onResult(HomeData data, boolean fromOfflineCache) {
                cb.onSuccess(data);
            }

            @Override
            public void onError(String message) {
                cb.onError(message);
            }
        });
    }

    public RequestHandle loadHomeWithSource(boolean forceRefresh, HomeCallback cb) {
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            String base = YanParser.getBaseUrl();
            try {
                String html = fetchGet(client, base + "/", base + "/", forceRefresh ? 0 : 180_000L, handle, null, cache);
                if (handle.isCancelled()) return;
                HomeData data = YanParser.parseHome(html);
                if (data.updatedItems.isEmpty() && data.heroItems.isEmpty()) {
                    HomeData fallback = tryLoadHomeSnapshot();
                    if (fallback != null) {
                        postHomeResult(cb, fallback, true);
                        return;
                    }
                    postHomeError(cb, "Không tải được danh sách phim từ YanHH3D.");
                    return;
                }
                saveHomeSnapshot(html);
                postHomeResult(cb, data, false);
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                HomeData fallback = tryLoadHomeSnapshot();
                if (fallback != null) {
                    postHomeResult(cb, fallback, true);
                    return;
                }
                postHomeError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    public RequestHandle loadCategoryPage(String baseUrl, int page, Callback<PageResult> cb) {
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            try {
                String targetUrl = page <= 1 ? baseUrl : stripTrailingSlash(baseUrl) + "/page/" + page;
                String html = fetchGet(client, targetUrl, YanParser.getBaseUrl() + "/", 180_000L, handle, null, cache);
                if (handle.isCancelled()) return;
                List<MovieItem> items = YanParser.parseMovieGrid(html);
                boolean hasNext = YanParser.hasNextPage(html, page);
                postSuccess(cb, new PageResult(items, hasNext));
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                postError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    public RequestHandle loadScheduleDay(String dayId, Callback<List<MovieItem>> cb) {
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            try {
                String cacheKey = "sched:" + YanParser.getBaseUrl() + ":" + dayId;
                CacheEntry ce = cache.get(cacheKey);
                if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                    postSuccess(cb, YanParser.parseScheduleResponse(ce.data));
                    return;
                }
                String body = postAjax("yan_ajax_schedule", "day", dayId, handle);
                if (handle.isCancelled()) return;
                List<MovieItem> items = YanParser.parseScheduleResponse(body);
                if (items.isEmpty()) {
                    body = postAjax("yan_schedule_page", "day", dayId, handle);
                    if (handle.isCancelled()) return;
                    items = YanParser.parseScheduleResponse(body);
                }
                if (!YanParser.isErrorPage(body)) {
                    cache.put(cacheKey, new CacheEntry(body, System.currentTimeMillis() + 300_000L));
                }
                postSuccess(cb, items);
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                postError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    public RequestHandle liveSearch(String query, Callback<List<MovieItem>> cb) {
        RequestHandle handle = new RequestHandle();
        RequestHandle prev = activeLiveSearch.getAndSet(handle);
        if (prev != null) {
            prev.cancel();
        }
        executor.execute(() -> {
            try {
                String q = query == null ? "" : query.trim();
                if (q.isEmpty()) {
                    postSuccess(cb, Collections.emptyList());
                    return;
                }
                String base = YanParser.getBaseUrl();
                String body = postAjax("yan_ajax_live_search", "search", q, handle);
                if (handle.isCancelled()) return;
                List<MovieItem> items = YanParser.parseLiveSearch(body);
                if (items.isEmpty()) {
                    String html = fetchGet(
                            client,
                            base + "/?s=" + URLEncoder.encode(q, StandardCharsets.UTF_8.name()),
                            base + "/",
                            60_000L,
                            handle,
                            null,
                            cache);
                    if (handle.isCancelled()) return;
                    items = YanParser.parseMovieGrid(html);
                }
                postSuccess(cb, items);
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                postError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    public RequestHandle fullSearch(String query, int page, Callback<PageResult> cb) {
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            try {
                String q = query == null ? "" : query.trim();
                if (q.isEmpty()) {
                    postSuccess(cb, new PageResult(Collections.emptyList(), false));
                    return;
                }
                String base = YanParser.getBaseUrl();
                String encoded = URLEncoder.encode(q, StandardCharsets.UTF_8.name());
                String url = page <= 1
                        ? base + "/?s=" + encoded
                        : base + "/page/" + page + "/?s=" + encoded;
                String html = fetchGet(client, url, base + "/", 60_000L, handle, null, cache);
                if (handle.isCancelled()) return;
                List<MovieItem> items = YanParser.parseMovieGrid(html);
                boolean hasNext = YanParser.hasNextPage(html, page);
                postSuccess(cb, new PageResult(items, hasNext));
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                postError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    public RequestHandle loadSeriesDetail(String seriesUrl, Callback<SeriesDetail> cb) {
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            try {
                String html = fetchGet(client, seriesUrl, YanParser.getBaseUrl() + "/", 180_000L, handle, null, cache);
                if (handle.isCancelled()) return;
                SeriesDetail detail = YanParser.parseSeriesDetail(html, seriesUrl);
                if (detail.title.isEmpty() && detail.episodes.isEmpty()) {
                    postError(cb, "Không đọc được thông tin phim.");
                    return;
                }
                postSuccess(cb, detail);
            } catch (Exception e) {
                if (handle.isCancelled()) return;
                postError(cb, friendlyError(e));
            }
        });
        return handle;
    }

    static String buildPlayerUrl(String postId, String epSlug, String serverType) throws IOException {
        String utf8 = StandardCharsets.UTF_8.name();
        return YanParser.getBaseUrl() + "/player/player.php?action=dox_ajax_player"
                + "&post_id=" + URLEncoder.encode(postId == null ? "" : postId, utf8)
                + "&chapter_st=" + URLEncoder.encode(epSlug == null ? "" : epSlug, utf8)
                + "&type=" + URLEncoder.encode(serverType == null ? "" : serverType, utf8)
                + "&sv=1";
    }

    public void prefetchEpisodeEmbed(
            String postId,
            String epSlug,
            String episodeUrl,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k,
            List<ServerOption> knownServers) {
        if (epSlug == null || epSlug.isEmpty()) {
            return;
        }
        final List<ServerOption> snapshot = knownServers == null
                ? Collections.emptyList()
                : new ArrayList<>(knownServers);
        executor.execute(() -> {
            try {
                String effectivePostId = postId == null ? "" : postId;
                List<ServerOption> servers = snapshot.isEmpty()
                        ? new ArrayList<>(YanParser.DEFAULT_SERVERS)
                        : snapshot;
                List<ServerOption> candidates = YanParser.buildRemainingCandidateOrder(
                        servers, preferredType, preferDubbed, prefer4k, Collections.emptySet(), healthTracker);
                if (candidates.isEmpty()) {
                    return;
                }
                ServerOption first = candidates.get(0);
                String playerUrl = buildPlayerUrl(effectivePostId, epSlug, first.type);
                CacheEntry ce = embedCache.get(playerUrl);
                if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                    return;
                }
                String referer = (episodeUrl != null && !episodeUrl.isEmpty())
                        ? episodeUrl
                        : (YanParser.getBaseUrl() + "/");
                fetchGet(
                        embedClient,
                        playerUrl,
                        referer,
                        300_000L,
                        null,
                        body -> YanParser.parseIframeSrc(body) != null,
                        embedCache);
            } catch (Exception ignored) {
                // Best-effort warm cache only
            }
        });
    }

    public RequestHandle resolveEpisodeEmbed(
            String postId,
            String epSlug,
            String episodeUrl,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k,
            List<ServerOption> knownServers,
            Callback<EmbedResult> cb) {
        return resolveEpisodeEmbed(
                postId,
                epSlug,
                episodeUrl,
                preferredType,
                preferDubbed,
                prefer4k,
                knownServers,
                Collections.emptySet(),
                cb);
    }

    public RequestHandle resolveEpisodeEmbed(
            String postId,
            String epSlug,
            String episodeUrl,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k,
            List<ServerOption> knownServers,
            Set<String> excludedTypes,
            Callback<EmbedResult> cb) {
        final Set<String> excludedSnapshot = excludedTypes == null
                ? Collections.emptySet()
                : new HashSet<>(excludedTypes);
        RequestHandle handle = new RequestHandle();
        executor.execute(() -> {
            try {
                String effectivePostId = postId == null ? "" : postId;
                List<ServerOption> servers = knownServers == null ? new ArrayList<>() : new ArrayList<>(knownServers);

                if ((effectivePostId.isEmpty() || servers.isEmpty()) && episodeUrl != null && !episodeUrl.isEmpty()) {
                    try {
                        String epHtml = fetchGet(client, episodeUrl, YanParser.getBaseUrl() + "/", 300_000L, handle, null, cache);
                        if (handle.isCancelled()) return;
                        List<ServerOption> parsed = YanParser.parseServers(epHtml);
                        if (!parsed.isEmpty()) {
                            servers = parsed;
                        }
                        if (effectivePostId.isEmpty()) {
                            SeriesDetail tmp = YanParser.parseSeriesDetail(epHtml, episodeUrl);
                            effectivePostId = tmp.postId;
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (handle.isCancelled()) return;

                if (servers.isEmpty()) {
                    servers = new ArrayList<>(YanParser.DEFAULT_SERVERS);
                }

                List<ServerOption> candidates = YanParser.buildRemainingCandidateOrder(
                        servers, preferredType, preferDubbed, prefer4k, excludedSnapshot, healthTracker);

                String referer = (episodeUrl != null && !episodeUrl.isEmpty())
                        ? episodeUrl
                        : (YanParser.getBaseUrl() + "/");
                List<String> attemptedTypes = new ArrayList<>();
                for (ServerOption s : candidates) {
                    if (handle.isCancelled()) return;
                    attemptedTypes.add(s.type);
                    long startMs = System.currentTimeMillis();
                    try {
                        String playerUrl = buildPlayerUrl(effectivePostId, epSlug, s.type);
                        // CRITICAL: Validate iframe src BEFORE caching so not-found.webp never poisons the 5-min cache!
                        String body = fetchGet(
                                embedClient,
                                playerUrl,
                                referer,
                                300_000L,
                                handle,
                                respBody -> YanParser.parseIframeSrc(respBody) != null,
                                embedCache);
                        if (handle.isCancelled()) return;
                        String iframe = YanParser.parseIframeSrc(body);
                        if (iframe != null) {
                            healthTracker.recordSuccess(s.type, System.currentTimeMillis() - startMs);
                            List<ServerOption> merged = new ArrayList<>(servers);
                            boolean known = false;
                            for (ServerOption existing : servers) {
                                if (existing.type.equals(s.type)) {
                                    known = true;
                                    break;
                                }
                            }
                            if (!known) {
                                merged.add(s);
                            }
                            postSuccess(cb, new EmbedResult(iframe, s.type, s.label, merged, attemptedTypes));
                            return;
                        }
                        healthTracker.recordFailure(s.type);
                    } catch (Exception ignored) {
                        if (handle.isCancelled()) return;
                        healthTracker.recordFailure(s.type);
                    }
                }

                if (!handle.isCancelled()) {
                    postError(cb, "Không tìm thấy nguồn phát cho tập này. Hãy thử chọn server khác.");
                }
            } catch (Exception e) {
                if (!handle.isCancelled()) {
                    postError(cb, friendlyError(e));
                }
            }
        });
        return handle;
    }

    private String fetchGet(
            OkHttpClient httpClient,
            String url,
            String referer,
            long ttlMs,
            RequestHandle handle,
            Predicate<String> cacheValidator,
            Map<String, CacheEntry> targetCache) throws IOException {
        if (ttlMs > 0 && targetCache != null) {
            CacheEntry ce = targetCache.get(url);
            if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                return ce.data;
            }
        }
        IOException lastErr = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            if (handle != null && handle.isCancelled()) {
                throw new IOException("Đã hủy yêu cầu");
            }
            Request.Builder reqBuilder = new Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", referer)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8");
            if (ttlMs <= 0) {
                reqBuilder.cacheControl(CacheControl.FORCE_NETWORK);
            }
            Call call = httpClient.newCall(reqBuilder.build());
            if (handle != null) {
                handle.attachCall(call);
            }
            try (Response resp = call.execute()) {
                if (resp.isSuccessful()) {
                    ResponseBody bodyObj = resp.body();
                    String body = bodyObj != null ? readResponseBodyBounded(bodyObj, MAX_RESPONSE_BYTES) : "";
                    if (!YanParser.isErrorPage(body)) {
                        boolean canCache = ttlMs > 0 && targetCache != null
                                && (cacheValidator == null || cacheValidator.test(body));
                        if (canCache) {
                            targetCache.put(url, new CacheEntry(body, System.currentTimeMillis() + ttlMs));
                        }
                        return body;
                    }
                    lastErr = new IOException("HTTP " + resp.code());
                } else {
                    int code = resp.code();
                    lastErr = new IOException("HTTP " + code);
                    // Do not waste retry budget on permanent 4xx errors
                    if (code >= 400 && code < 500 && code != 429) {
                        break;
                    }
                }
            } catch (ResponseTooLargeException e) {
                throw e;
            } catch (IOException e) {
                lastErr = e;
                if (handle != null && handle.isCancelled()) {
                    throw e;
                }
            } finally {
                if (handle != null) {
                    handle.clearCall(call);
                }
            }
            if (attempt == 0) {
                try {
                    Thread.sleep(280L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("Không kết nối được tới máy chủ");
    }

    private String postAjax(String action, String paramKey, String paramValue, RequestHandle handle) throws IOException {
        IOException lastErr = null;
        String base = YanParser.getBaseUrl();
        for (int attempt = 0; attempt < 2; attempt++) {
            if (handle != null && handle.isCancelled()) {
                throw new IOException("Đã hủy yêu cầu");
            }
            RequestBody form = new FormBody.Builder()
                    .add("action", action)
                    .add(paramKey, paramValue)
                    .build();
            Request req = new Request.Builder()
                    .url(base + "/wp-admin/admin-ajax.php")
                    .post(form)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", base + "/")
                    .header("Origin", base)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build();
            Call call = client.newCall(req);
            if (handle != null) {
                handle.attachCall(call);
            }
            try (Response resp = call.execute()) {
                if (resp.isSuccessful()) {
                    ResponseBody bodyObj = resp.body();
                    String body = bodyObj != null ? readResponseBodyBounded(bodyObj, MAX_RESPONSE_BYTES) : "";
                    if (!YanParser.isErrorPage(body)) {
                        return body;
                    }
                    lastErr = new IOException("HTTP " + resp.code());
                } else {
                    int code = resp.code();
                    lastErr = new IOException("HTTP " + code);
                    if (code >= 400 && code < 500 && code != 429) {
                        break;
                    }
                }
            } catch (ResponseTooLargeException e) {
                throw e;
            } catch (IOException e) {
                lastErr = e;
                if (handle != null && handle.isCancelled()) {
                    throw e;
                }
            } finally {
                if (handle != null) {
                    handle.clearCall(call);
                }
            }
            if (attempt == 0) {
                try {
                    Thread.sleep(260L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("Lỗi kết nối AJAX");
    }

    private void saveHomeSnapshot(String html) {
        File dir = snapshotDir;
        if (dir == null || html == null || html.isEmpty()) {
            return;
        }
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_SNAPSHOT_BYTES) {
            return;
        }
        try {
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File tmp = new File(dir, "home_snapshot.tmp");
            File target = new File(dir, "home_snapshot.html");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
            } catch (IOException e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            boolean saved = tmp.renameTo(target);
            if (!saved && target.exists()) {
                File bak = new File(dir, "home_snapshot.bak");
                if (bak.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    bak.delete();
                }
                if (target.renameTo(bak)) {
                    saved = tmp.renameTo(target);
                    if (saved) {
                        //noinspection ResultOfMethodCallIgnored
                        bak.delete();
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        bak.renameTo(target);
                    }
                }
            }
            if (!saved) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    private HomeData tryLoadHomeSnapshot() {
        File dir = snapshotDir;
        if (dir == null) {
            return null;
        }
        File target = new File(dir, "home_snapshot.html");
        if (!target.exists() || target.length() == 0L || target.length() > MAX_SNAPSHOT_BYTES) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(target);
             ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(target.length(), 65536))) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            String html = out.toString(StandardCharsets.UTF_8.name());
            HomeData data = YanParser.parseHome(html);
            return (!data.updatedItems.isEmpty() || !data.heroItems.isEmpty()) ? data : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public void clearHomeSnapshot() {
        deleteHomeSnapshot();
    }

    private void deleteHomeSnapshot() {
        File dir = snapshotDir;
        if (dir == null) return;
        File target = new File(dir, "home_snapshot.html");
        if (target.exists()) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
        }
    }

    private static String stripTrailingSlash(String url) {
        if (url != null && url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static String friendlyError(Exception e) {
        if (e instanceof ResponseTooLargeException) {
            return "Phản hồi máy chủ quá lớn (vượt giới hạn 4 MB). Thử đổi nguồn dự phòng trong Cài đặt.";
        }
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) {
            return "Mất kết nối mạng hoặc máy chủ đang bận.";
        }
        if (msg.contains("HTTP 5")) {
            return "Máy chủ YanHH3D đang quá tải (" + msg + "). Nhấn Thử lại.";
        }
        if (msg.contains("HTTP 403") || msg.contains("HTTP 404")) {
            return "Không truy cập được nguồn phim (" + msg + "). Thử đổi tên miền dự phòng trong Cài đặt.";
        }
        if (msg.contains("timeout") || msg.contains("Timeout")) {
            return "Kết nối quá thời gian chờ. Kiểm tra Wi-Fi TV và thử lại.";
        }
        if (msg.contains("UnknownHost") || msg.contains("Unable to resolve")) {
            return "Không phân giải được tên miền. Kiểm tra mạng hoặc đổi tên miền dự phòng.";
        }
        return "Lỗi tải dữ liệu: " + msg;
    }

    private <T> void postSuccess(Callback<T> cb, T data) {
        if (mainHandler != null) {
            mainHandler.post(() -> cb.onSuccess(data));
        } else {
            cb.onSuccess(data);
        }
    }

    private <T> void postError(Callback<T> cb, String message) {
        if (mainHandler != null) {
            mainHandler.post(() -> cb.onError(message));
        } else {
            cb.onError(message);
        }
    }

    private void postHomeResult(HomeCallback cb, HomeData data, boolean fromCache) {
        if (mainHandler != null) {
            mainHandler.post(() -> cb.onResult(data, fromCache));
        } else {
            cb.onResult(data, fromCache);
        }
    }

    private void postHomeError(HomeCallback cb, String message) {
        if (mainHandler != null) {
            mainHandler.post(() -> cb.onError(message));
        } else {
            cb.onError(message);
        }
    }
}
