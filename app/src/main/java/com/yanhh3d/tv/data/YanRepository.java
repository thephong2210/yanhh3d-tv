package com.yanhh3d.tv.data;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.yanhh3d.tv.model.CategoryOption;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.SeriesDetail;
import com.yanhh3d.tv.model.ServerOption;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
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

import okhttp3.Cache;
import okhttp3.CacheControl;
import okhttp3.FormBody;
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

    public static final long HTTP_DISK_CACHE_BYTES = 8L * 1024L * 1024L;
    public static final int MAX_MEMORY_CACHE_ENTRIES = 12;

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

    private volatile OkHttpClient client;
    private final ExecutorService executor;
    private final Handler mainHandler;
    private final Map<String, CacheEntry> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, CacheEntry>(MAX_MEMORY_CACHE_ENTRIES, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > MAX_MEMORY_CACHE_ENTRIES;
                }
            });

    private YanRepository() {
        OkHttpClient.Builder builder = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true);
        if (httpCacheDir != null) {
            builder.cache(new Cache(httpCacheDir, HTTP_DISK_CACHE_BYTES));
        }
        this.client = builder.build();
        this.executor = Executors.newFixedThreadPool(4);
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        initCacheDir(new File(context.getApplicationContext().getCacheDir(), "http_cache"));
    }

    public static synchronized void initCacheDir(File dir) {
        if (dir == null) {
            return;
        }
        httpCacheDir = dir;
        if (instance != null && instance.client.cache() == null) {
            instance.client = instance.client.newBuilder()
                    .cache(new Cache(dir, HTTP_DISK_CACHE_BYTES))
                    .build();
        }
    }

    public static synchronized YanRepository getInstance() {
        if (instance == null) {
            instance = new YanRepository();
        }
        return instance;
    }

    public static void trimMemoryCache() {
        YanRepository repo = instance;
        if (repo != null) {
            repo.clearMemoryCache();
        }
    }

    public void clearMemoryCache() {
        cache.clear();
    }

    public int getMemoryCacheSize() {
        return cache.size();
    }

    void putMemoryCacheForTest(String key, String data, long ttlMs) {
        cache.put(key, new CacheEntry(data, System.currentTimeMillis() + ttlMs));
    }

    public OkHttpClient getHttpClient() {
        return client;
    }

    public void loadHome(boolean forceRefresh, Callback<HomeData> cb) {
        executor.execute(() -> {
            try {
                String html = fetchGet(YanParser.BASE_URL + "/", YanParser.BASE_URL + "/", forceRefresh ? 0 : 180_000L);
                HomeData data = YanParser.parseHome(html);
                if (data.updatedItems.isEmpty() && data.heroItems.isEmpty()) {
                    postError(cb, "Không tải được danh sách phim từ YanHH3D.");
                    return;
                }
                postSuccess(cb, data);
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public void loadCategoryPage(String baseUrl, int page, Callback<PageResult> cb) {
        executor.execute(() -> {
            try {
                String targetUrl = page <= 1 ? baseUrl : stripTrailingSlash(baseUrl) + "/page/" + page;
                String html = fetchGet(targetUrl, YanParser.BASE_URL + "/", 180_000L);
                List<MovieItem> items = YanParser.parseMovieGrid(html);
                boolean hasNext = YanParser.hasNextPage(html, page);
                postSuccess(cb, new PageResult(items, hasNext));
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public void loadScheduleDay(String dayId, Callback<List<MovieItem>> cb) {
        executor.execute(() -> {
            try {
                String cacheKey = "sched:" + dayId;
                CacheEntry ce = cache.get(cacheKey);
                if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                    postSuccess(cb, YanParser.parseScheduleResponse(ce.data));
                    return;
                }
                String body = postAjax("yan_ajax_schedule", "day", dayId);
                List<MovieItem> items = YanParser.parseScheduleResponse(body);
                if (items.isEmpty()) {
                    body = postAjax("yan_schedule_page", "day", dayId);
                    items = YanParser.parseScheduleResponse(body);
                }
                if (!YanParser.isErrorPage(body)) {
                    cache.put(cacheKey, new CacheEntry(body, System.currentTimeMillis() + 300_000L));
                }
                postSuccess(cb, items);
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public void liveSearch(String query, Callback<List<MovieItem>> cb) {
        executor.execute(() -> {
            try {
                String q = query == null ? "" : query.trim();
                if (q.isEmpty()) {
                    postSuccess(cb, Collections.emptyList());
                    return;
                }
                String body = postAjax("yan_ajax_live_search", "search", q);
                List<MovieItem> items = YanParser.parseLiveSearch(body);
                if (items.isEmpty()) {
                    String html = fetchGet(YanParser.BASE_URL + "/?s=" + URLEncoder.encode(q, StandardCharsets.UTF_8.name()),
                            YanParser.BASE_URL + "/", 60_000L);
                    items = YanParser.parseMovieGrid(html);
                }
                postSuccess(cb, items);
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public void fullSearch(String query, int page, Callback<PageResult> cb) {
        executor.execute(() -> {
            try {
                String q = query == null ? "" : query.trim();
                if (q.isEmpty()) {
                    postSuccess(cb, new PageResult(Collections.emptyList(), false));
                    return;
                }
                String encoded = URLEncoder.encode(q, StandardCharsets.UTF_8.name());
                String url = page <= 1
                        ? YanParser.BASE_URL + "/?s=" + encoded
                        : YanParser.BASE_URL + "/page/" + page + "/?s=" + encoded;
                String html = fetchGet(url, YanParser.BASE_URL + "/", 60_000L);
                List<MovieItem> items = YanParser.parseMovieGrid(html);
                boolean hasNext = YanParser.hasNextPage(html, page);
                postSuccess(cb, new PageResult(items, hasNext));
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    public void loadSeriesDetail(String seriesUrl, Callback<SeriesDetail> cb) {
        executor.execute(() -> {
            try {
                String html = fetchGet(seriesUrl, YanParser.BASE_URL + "/", 180_000L);
                SeriesDetail detail = YanParser.parseSeriesDetail(html, seriesUrl);
                if (detail.title.isEmpty() && detail.episodes.isEmpty()) {
                    postError(cb, "Không đọc được thông tin phim.");
                    return;
                }
                postSuccess(cb, detail);
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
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
                List<ServerOption> candidates = YanParser.buildCandidateServerOrder(
                        servers, preferredType, preferDubbed, prefer4k);
                if (candidates.isEmpty()) {
                    return;
                }
                ServerOption first = candidates.get(0);
                String playerUrl = YanParser.BASE_URL + "/player/player.php?action=dox_ajax_player"
                        + "&post_id=" + URLEncoder.encode(effectivePostId, "UTF-8")
                        + "&chapter_st=" + URLEncoder.encode(epSlug, "UTF-8")
                        + "&type=" + URLEncoder.encode(first.type, "UTF-8")
                        + "&sv=1";
                CacheEntry ce = cache.get(playerUrl);
                if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                    return;
                }
                String referer = (episodeUrl != null && !episodeUrl.isEmpty())
                        ? episodeUrl
                        : (YanParser.BASE_URL + "/");
                Request req = new Request.Builder()
                        .url(playerUrl)
                        .header("User-Agent", USER_AGENT)
                        .header("Referer", referer)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .build();
                try (Response resp = client.newCall(req).execute()) {
                    ResponseBody bodyObj = resp.body();
                    String body = bodyObj != null ? bodyObj.string() : "";
                    if (resp.isSuccessful() && !YanParser.isErrorPage(body) && YanParser.parseIframeSrc(body) != null) {
                        cache.put(playerUrl, new CacheEntry(body, System.currentTimeMillis() + 300_000L));
                    }
                }
            } catch (Exception ignored) {
                // Best-effort warm cache only
            }
        });
    }

    public void resolveEpisodeEmbed(
            String postId,
            String epSlug,
            String episodeUrl,
            String preferredType,
            boolean preferDubbed,
            boolean prefer4k,
            List<ServerOption> knownServers,
            Callback<EmbedResult> cb) {
        resolveEpisodeEmbed(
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

    public void resolveEpisodeEmbed(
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
        executor.execute(() -> {
            try {
                String effectivePostId = postId == null ? "" : postId;
                List<ServerOption> servers = knownServers == null ? new ArrayList<>() : new ArrayList<>(knownServers);

                // If postId is missing or server list wasn't scraped from watch page, inspect watch page once
                if ((effectivePostId.isEmpty() || servers.isEmpty()) && episodeUrl != null && !episodeUrl.isEmpty()) {
                    try {
                        String epHtml = fetchGet(episodeUrl, YanParser.BASE_URL + "/", 300_000L);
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

                if (servers.isEmpty()) {
                    servers = new ArrayList<>(YanParser.DEFAULT_SERVERS);
                }

                List<ServerOption> candidates = YanParser.buildRemainingCandidateOrder(
                        servers, preferredType, preferDubbed, prefer4k, excludedSnapshot);

                String referer = (episodeUrl != null && !episodeUrl.isEmpty()) ? episodeUrl : (YanParser.BASE_URL + "/");
                List<String> attemptedTypes = new ArrayList<>();
                for (ServerOption s : candidates) {
                    attemptedTypes.add(s.type);
                    String playerUrl = YanParser.BASE_URL + "/player/player.php?action=dox_ajax_player"
                            + "&post_id=" + URLEncoder.encode(effectivePostId, "UTF-8")
                            + "&chapter_st=" + URLEncoder.encode(epSlug, "UTF-8")
                            + "&type=" + URLEncoder.encode(s.type, "UTF-8")
                            + "&sv=1";
                    try {
                        String body = fetchGet(playerUrl, referer, 300_000L);
                        String iframe = YanParser.parseIframeSrc(body);
                        if (iframe != null) {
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
                    } catch (Exception ignored) {
                        // Try next server option
                    }
                }

                postError(cb, "Không tìm thấy nguồn phát cho tập này. Hãy thử chọn server khác.");
            } catch (Exception e) {
                postError(cb, friendlyError(e));
            }
        });
    }

    private String fetchGet(String url, String referer, long ttlMs) throws IOException {
        if (ttlMs > 0) {
            CacheEntry ce = cache.get(url);
            if (ce != null && System.currentTimeMillis() < ce.expiresAt) {
                return ce.data;
            }
        }
        IOException lastErr = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            Request.Builder reqBuilder = new Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", referer)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8");
            if (ttlMs <= 0) {
                reqBuilder.cacheControl(CacheControl.FORCE_NETWORK);
            }
            Request req = reqBuilder.build();
            try (Response resp = client.newCall(req).execute()) {
                ResponseBody bodyObj = resp.body();
                String body = bodyObj != null ? bodyObj.string() : "";
                if (resp.isSuccessful() && !YanParser.isErrorPage(body)) {
                    if (ttlMs > 0) {
                        cache.put(url, new CacheEntry(body, System.currentTimeMillis() + ttlMs));
                    }
                    return body;
                }
                lastErr = new IOException("HTTP " + resp.code());
            } catch (IOException e) {
                lastErr = e;
            }
            try {
                Thread.sleep(350L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw lastErr != null ? lastErr : new IOException("Không kết nối được tới máy chủ");
    }

    private String postAjax(String action, String paramKey, String paramValue) throws IOException {
        IOException lastErr = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            RequestBody form = new FormBody.Builder()
                    .add("action", action)
                    .add(paramKey, paramValue)
                    .build();
            Request req = new Request.Builder()
                    .url(YanParser.BASE_URL + "/wp-admin/admin-ajax.php")
                    .post(form)
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", YanParser.BASE_URL + "/")
                    .header("Origin", YanParser.BASE_URL)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .build();
            try (Response resp = client.newCall(req).execute()) {
                ResponseBody bodyObj = resp.body();
                String body = bodyObj != null ? bodyObj.string() : "";
                if (resp.isSuccessful() && !YanParser.isErrorPage(body)) {
                    return body;
                }
                lastErr = new IOException("HTTP " + resp.code());
            } catch (IOException e) {
                lastErr = e;
            }
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw lastErr != null ? lastErr : new IOException("Lỗi kết nối AJAX");
    }

    private static String stripTrailingSlash(String url) {
        if (url != null && url.endsWith("/")) {
            return url.substring(0, url.length() - 1);
        }
        return url;
    }

    private static String friendlyError(Exception e) {
        String msg = e.getMessage();
        if (msg == null || msg.isEmpty()) {
            return "Mất kết nối mạng hoặc máy chủ đang bận.";
        }
        if (msg.contains("HTTP 5")) {
            return "Máy chủ YanHH3D đang quá tải (" + msg + "). Nhấn Thử lại.";
        }
        if (msg.contains("timeout") || msg.contains("Timeout")) {
            return "Kết nối quá thời gian chờ. Kiểm tra Wi-Fi TV và thử lại.";
        }
        return "Lỗi tải dữ liệu: " + msg;
    }

    private <T> void postSuccess(Callback<T> cb, T data) {
        mainHandler.post(() -> cb.onSuccess(data));
    }

    private <T> void postError(Callback<T> cb, String message) {
        mainHandler.post(() -> cb.onError(message));
    }
}
