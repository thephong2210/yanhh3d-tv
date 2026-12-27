package com.yanhh3d.tv.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.WatchHistoryItem;

import org.json.JSONArray;
import org.json.JSONObject;

import okhttp3.HttpUrl;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class WatchStore {

    private static final String PREF_NAME = "yanhh3d_tv_store";
    private static final String KEY_HISTORY = "watch_history";
    private static final String KEY_FAVORITES = "favorites";
    private static final String KEY_PREF_DUBBED = "pref_dubbed";
    private static final String KEY_PREF_4K = "pref_4k";
    private static final String KEY_PREF_SERVER = "pref_server";
    private static final String KEY_PREF_V2_MIGRATED = "pref_v2_default_migrated";
    private static final String KEY_AUTO_DOWNGRADE_ON_LAG = "auto_downgrade_on_lag";
    private static final String KEY_AUTO_NEXT_EP = "auto_next_episode";
    private static final String KEY_PLAYBACK_SPEED = "playback_speed";
    private static final String KEY_VIDEO_FIT_MODE = "video_fit_mode";
    private static final String KEY_AUDIO_BOOST_DB = "audio_boost_db";
    private static final String KEY_RECENT_SEARCHES = "recent_searches";
    private static final String KEY_WATCHED_EPISODES = "watched_episodes_v2";
    private static final String KEY_INTRO_SKIPS = "intro_skip_seconds_v2";
    private static final String KEY_CUSTOM_BASE_URL = "custom_base_url";

    public static final int MAX_HISTORY = 60;
    public static final int MAX_FAVORITES = 120;
    public static final int MAX_RECENT_SEARCHES = 10;
    public static final int MAX_WATCHED_SERIES = 80;
    public static final int MAX_WATCHED_EPS_PER_SERIES = 300;
    public static final int DEFAULT_INTRO_SKIP_SEC = 85;
    public static final int BACKUP_SCHEMA_VERSION = 2;

    public static final int VIDEO_FIT_CONTAIN = 0;
    public static final int VIDEO_FIT_COVER = 1;
    public static final int VIDEO_FIT_STRETCH = 2;

    private static final float[] SPEED_STEPS = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final int[] AUDIO_BOOST_STEPS = {0, 3, 6};
    private static final int[] INTRO_SKIP_STEPS = {60, 85, 95, 110, 120};

    private static volatile WatchStore singleton;
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "WatchStoreIO");
        t.setDaemon(true);
        return t;
    });

    private final SharedPreferences prefs;
    private final Object lock = new Object();

    // Synchronized in-memory caches for zero UI-thread JSON parsing
    private List<WatchHistoryItem> historyCache;
    private List<MovieItem> favoritesCache;
    private Set<String> favoriteUrlSet;
    private List<String> recentSearchesCache;
    private Map<String, Set<String>> watchedEpisodesCache;
    private Map<String, Integer> introSkipCache;
    private long cacheMutationGen;

    public static WatchStore getInstance(Context context) {
        if (singleton == null) {
            synchronized (WatchStore.class) {
                if (singleton == null) {
                    singleton = new WatchStore(context.getApplicationContext());
                }
            }
        }
        return singleton;
    }

    public static void resetSingletonForTest() {
        synchronized (WatchStore.class) {
            singleton = null;
        }
    }

    public WatchStore(Context context) {
        this(context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE));
    }

    public WatchStore(SharedPreferences prefs) {
        this.prefs = prefs;
        migrateLegacyServerPreferenceIfNeeded();
    }

    private void writeAsync(Runnable task) {
        IO_EXECUTOR.execute(() -> {
            try {
                task.run();
            } catch (Throwable ignored) {
            }
        });
    }

    public void flushPendingWrites() {
        try {
            Future<?> f = IO_EXECUTOR.submit(() -> {});
            f.get(3, TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        }
    }

    public boolean isPreferDubbed() {
        return prefs.getBoolean(KEY_PREF_DUBBED, true);
    }

    public boolean isPrefer4k() {
        return prefs.getBoolean(KEY_PREF_4K, true);
    }

    public String getPreferredServerType() {
        String saved = prefs.getString(KEY_PREF_SERVER, "vip4ktm_v2");
        return (saved == null || saved.isEmpty()) ? "vip4ktm_v2" : saved;
    }

    private void migrateLegacyServerPreferenceIfNeeded() {
        if (prefs.getBoolean(KEY_PREF_V2_MIGRATED, false)) {
            return;
        }
        SharedPreferences.Editor editor = prefs.edit().putBoolean(KEY_PREF_V2_MIGRATED, true);
        if (prefs.contains(KEY_PREF_SERVER)) {
            String saved = prefs.getString(KEY_PREF_SERVER, "");
            String upgraded = upgradeLegacyV1Server(saved);
            if (!upgraded.equals(saved)) {
                editor.putString(KEY_PREF_SERVER, upgraded);
            }
        }
        editor.apply();
    }

    private static String upgradeLegacyV1Server(String serverType) {
        if (serverType == null || serverType.isEmpty()) {
            return "vip4ktm_v2";
        }
        switch (serverType) {
            case "vip4ktm":
                return "vip4ktm_v2";
            case "tiktm":
                return "pro_tm";
            case "vip4k":
                return "vip4k_v2";
            case "tiktik":
                return "pro";
            default:
                return serverType;
        }
    }

    public boolean isAutoDowngradeOnLag() {
        return prefs.getBoolean(KEY_AUTO_DOWNGRADE_ON_LAG, true);
    }

    public void setAutoDowngradeOnLag(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_DOWNGRADE_ON_LAG, enabled).apply();
    }

    public boolean toggleAutoDowngradeOnLag() {
        boolean next = !isAutoDowngradeOnLag();
        setAutoDowngradeOnLag(next);
        return next;
    }

    public String getAutoDowngradeLabel() {
        return isAutoDowngradeOnLag() ? "Tự mượt 1080p: Bật" : "Tự mượt 1080p: Tắt";
    }

    public boolean isAutoNextEpisode() {
        return prefs.getBoolean(KEY_AUTO_NEXT_EP, true);
    }

    public void setAutoNextEpisode(boolean enabled) {
        prefs.edit().putBoolean(KEY_AUTO_NEXT_EP, enabled).apply();
    }

    public boolean toggleAutoNextEpisode() {
        boolean next = !isAutoNextEpisode();
        setAutoNextEpisode(next);
        return next;
    }

    public String getAutoNextLabel() {
        return isAutoNextEpisode() ? "Tự chuyển tập: Bật" : "Tự chuyển tập: Tắt";
    }

    public float getPlaybackSpeed() {
        float saved = prefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f);
        for (float step : SPEED_STEPS) {
            if (Math.abs(saved - step) < 0.01f) {
                return step;
            }
        }
        return 1.0f;
    }

    public void setPlaybackSpeed(float speed) {
        float normalized = 1.0f;
        for (float step : SPEED_STEPS) {
            if (Math.abs(speed - step) < 0.01f) {
                normalized = step;
                break;
            }
        }
        prefs.edit().putFloat(KEY_PLAYBACK_SPEED, normalized).apply();
    }

    public float cyclePlaybackSpeed() {
        float cur = getPlaybackSpeed();
        int idx = 1;
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (Math.abs(cur - SPEED_STEPS[i]) < 0.01f) {
                idx = i;
                break;
            }
        }
        float next = SPEED_STEPS[(idx + 1) % SPEED_STEPS.length];
        setPlaybackSpeed(next);
        return next;
    }

    public static String formatPlaybackSpeed(float speed) {
        if (Math.abs(speed - 1.0f) < 0.01f) return "1.0x";
        if (Math.abs(speed - 2.0f) < 0.01f) return "2.0x";
        if (Math.abs(speed - 1.5f) < 0.01f) return "1.5x";
        return String.format(Locale.US, "%.2fx", speed);
    }

    public int getVideoFitMode() {
        int mode = prefs.getInt(KEY_VIDEO_FIT_MODE, VIDEO_FIT_CONTAIN);
        if (mode < VIDEO_FIT_CONTAIN || mode > VIDEO_FIT_STRETCH) {
            return VIDEO_FIT_CONTAIN;
        }
        return mode;
    }

    public void setVideoFitMode(int mode) {
        int clamped = (mode < VIDEO_FIT_CONTAIN || mode > VIDEO_FIT_STRETCH) ? VIDEO_FIT_CONTAIN : mode;
        prefs.edit().putInt(KEY_VIDEO_FIT_MODE, clamped).apply();
    }

    public int cycleVideoFitMode() {
        int next = (getVideoFitMode() + 1) % 3;
        setVideoFitMode(next);
        return next;
    }

    public static String getVideoFitLabel(int mode) {
        switch (mode) {
            case VIDEO_FIT_COVER:
                return "Cắt đầy";
            case VIDEO_FIT_STRETCH:
                return "Giãn đầy";
            default:
                return "Vừa khung";
        }
    }

    private static int normalizeAudioBoostDb(int db) {
        for (int step : AUDIO_BOOST_STEPS) {
            if (step == db) return step;
        }
        return 0;
    }

    public int getAudioBoostDb() {
        return normalizeAudioBoostDb(prefs.getInt(KEY_AUDIO_BOOST_DB, 0));
    }

    public void setAudioBoostDb(int db) {
        prefs.edit().putInt(KEY_AUDIO_BOOST_DB, normalizeAudioBoostDb(db)).apply();
    }

    public int cycleAudioBoostDb() {
        int cur = getAudioBoostDb();
        int idx = 0;
        for (int i = 0; i < AUDIO_BOOST_STEPS.length; i++) {
            if (AUDIO_BOOST_STEPS[i] == cur) {
                idx = i;
                break;
            }
        }
        int next = AUDIO_BOOST_STEPS[(idx + 1) % AUDIO_BOOST_STEPS.length];
        setAudioBoostDb(next);
        return next;
    }

    public static String formatAudioBoostLabel(int db) {
        return db <= 0 ? "Âm lượng: Chuẩn" : ("Âm lượng: +" + db + "dB");
    }

    public int getIntroSkipSeconds(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return DEFAULT_INTRO_SKIP_SEC;
        }
        synchronized (lock) {
            ensureIntroSkipsLoaded();
            Integer sec = introSkipCache.get(seriesUrl);
            return (sec != null && sec >= 15 && sec <= 300) ? sec : DEFAULT_INTRO_SKIP_SEC;
        }
    }

    public void setIntroSkipSeconds(String seriesUrl, int seconds) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return;
        }
        int clamped = Math.max(15, Math.min(300, seconds));
        final String json;
        synchronized (lock) {
            ensureIntroSkipsLoaded();
            introSkipCache.remove(seriesUrl);
            introSkipCache.put(seriesUrl, clamped);
            cacheMutationGen++;
            while (introSkipCache.size() > MAX_WATCHED_SERIES) {
                String oldest = introSkipCache.keySet().iterator().next();
                introSkipCache.remove(oldest);
            }
            json = serializeIntroSkips(introSkipCache);
            writeAsync(() -> prefs.edit().putString(KEY_INTRO_SKIPS, json).apply());
        }
    }

    public int cycleIntroSkipSeconds(String seriesUrl) {
        int cur = getIntroSkipSeconds(seriesUrl);
        int idx = 1;
        for (int i = 0; i < INTRO_SKIP_STEPS.length; i++) {
            if (INTRO_SKIP_STEPS[i] == cur) {
                idx = i;
                break;
            }
        }
        int next = INTRO_SKIP_STEPS[(idx + 1) % INTRO_SKIP_STEPS.length];
        setIntroSkipSeconds(seriesUrl, next);
        return next;
    }

    public String getCustomBaseUrl() {
        String raw = prefs.getString(KEY_CUSTOM_BASE_URL, "");
        return sanitizeBaseUrl(raw);
    }

    public void setCustomBaseUrl(String rawUrl) {
        String clean = sanitizeBaseUrl(rawUrl);
        prefs.edit().putString(KEY_CUSTOM_BASE_URL, clean).apply();
    }

    public static String sanitizeBaseUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String u = rawUrl.trim();
        if (u.isEmpty()) return "";
        for (int i = 0; i < u.length(); i++) {
            char c = u.charAt(i);
            if (c <= 0x20 || c == 0x7F) return "";
        }
        String lower = u.toLowerCase(Locale.ROOT);
        if (lower.contains("://")) {
            if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
                return "";
            }
        } else {
            u = "https://" + u;
        }
        HttpUrl parsed = HttpUrl.parse(u);
        if (parsed == null) return "";
        String scheme = parsed.scheme();
        if (!"https".equals(scheme) && !"http".equals(scheme)) return "";
        if (!parsed.username().isEmpty() || !parsed.password().isEmpty()) return "";
        if (parsed.query() != null || parsed.fragment() != null) return "";
        String host = parsed.host();
        if (host == null || !host.contains(".")) return "";
        int port = parsed.port();
        if (port == HttpUrl.defaultPort(scheme)) {
            return scheme + "://" + host;
        }
        return scheme + "://" + host + ":" + port;
    }

    public List<String> getRecentSearches() {
        synchronized (lock) {
            ensureRecentSearchesLoaded();
            return new ArrayList<>(recentSearchesCache);
        }
    }

    public void addRecentSearch(String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) {
            return;
        }
        final String json;
        synchronized (lock) {
            ensureRecentSearchesLoaded();
            List<String> updated = new ArrayList<>();
            updated.add(q);
            for (String existing : recentSearchesCache) {
                if (!existing.equalsIgnoreCase(q)) {
                    updated.add(existing);
                }
                if (updated.size() >= MAX_RECENT_SEARCHES) {
                    break;
                }
            }
            recentSearchesCache = updated;
            cacheMutationGen++;
            JSONArray arr = new JSONArray();
            for (String item : updated) {
                arr.put(item);
            }
            json = arr.toString();
            writeAsync(() -> prefs.edit().putString(KEY_RECENT_SEARCHES, json).apply());
        }
    }

    public void clearRecentSearches() {
        synchronized (lock) {
            recentSearchesCache = new ArrayList<>();
            cacheMutationGen++;
            writeAsync(() -> prefs.edit().putString(KEY_RECENT_SEARCHES, "[]").apply());
        }
    }

    public void setAudioQualityPreference(boolean preferDubbed, boolean prefer4k, String serverType) {
        prefs.edit()
                .putBoolean(KEY_PREF_DUBBED, preferDubbed)
                .putBoolean(KEY_PREF_4K, prefer4k)
                .putString(KEY_PREF_SERVER, serverType == null ? "" : serverType)
                .putBoolean(KEY_PREF_V2_MIGRATED, true)
                .apply();
    }

    public String getAudioPrefLabel() {
        String audio = isPreferDubbed() ? "Thuyết minh" : "VietSub";
        String qual = isPrefer4k() ? "4K" : "1080p";
        return audio + " " + qual;
    }

    public void cycleAudioQualityPreference() {
        boolean dub = isPreferDubbed();
        boolean uhd = isPrefer4k();
        if (dub && uhd) {
            setAudioQualityPreference(true, false, "pro_tm");
        } else if (dub) {
            setAudioQualityPreference(false, true, "vip4k_v2");
        } else if (uhd) {
            setAudioQualityPreference(false, false, "pro");
        } else {
            setAudioQualityPreference(true, true, "vip4ktm_v2");
        }
    }

    public void markEpisodeWatched(String seriesUrl, String epSlug) {
        if (seriesUrl == null || seriesUrl.isEmpty() || epSlug == null || epSlug.isEmpty()) {
            return;
        }
        final String json;
        synchronized (lock) {
            ensureWatchedLoaded();
            Set<String> eps = watchedEpisodesCache.remove(seriesUrl);
            if (eps == null) {
                eps = new HashSet<>();
            }
            if (eps.contains(epSlug)) {
                watchedEpisodesCache.put(seriesUrl, eps);
                return;
            }
            if (eps.size() >= MAX_WATCHED_EPS_PER_SERIES) {
                // Keep bounded size for 1GB TVs
                String first = eps.iterator().next();
                eps.remove(first);
            }
            eps.add(epSlug);
            watchedEpisodesCache.put(seriesUrl, eps);
            cacheMutationGen++;
            while (watchedEpisodesCache.size() > MAX_WATCHED_SERIES) {
                String oldest = watchedEpisodesCache.keySet().iterator().next();
                watchedEpisodesCache.remove(oldest);
            }
            json = serializeWatchedMap(watchedEpisodesCache);
            writeAsync(() -> prefs.edit().putString(KEY_WATCHED_EPISODES, json).apply());
        }
    }

    public boolean isEpisodeWatched(String seriesUrl, String epSlug) {
        if (seriesUrl == null || seriesUrl.isEmpty() || epSlug == null || epSlug.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            ensureWatchedLoaded();
            Set<String> eps = watchedEpisodesCache.get(seriesUrl);
            return eps != null && eps.contains(epSlug);
        }
    }

    public Set<String> getWatchedEpisodesForSeries(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return Collections.emptySet();
        }
        synchronized (lock) {
            ensureWatchedLoaded();
            Set<String> eps = watchedEpisodesCache.get(seriesUrl);
            return eps == null ? Collections.emptySet() : new HashSet<>(eps);
        }
    }

    public void saveHistory(WatchHistoryItem item) {
        if (item == null || item.seriesUrl.isEmpty()) {
            return;
        }
        final String json;
        final boolean markDone = item.isCompleted();
        synchronized (lock) {
            ensureHistoryLoaded();
            WatchHistoryItem merged = item;
            if (item.positionMs <= 0L && item.durationMs <= 0L) {
                for (WatchHistoryItem old : historyCache) {
                    if (old.seriesUrl.equals(item.seriesUrl) && old.epSlug.equals(item.epSlug)) {
                        merged = new WatchHistoryItem(
                                item.postId,
                                item.seriesUrl,
                                item.title,
                                item.posterUrl,
                                item.epSlug,
                                item.epTitle,
                                item.epUrl,
                                item.serverType,
                                item.updatedAt,
                                old.positionMs,
                                old.durationMs
                        );
                        break;
                    }
                }
            }
            List<WatchHistoryItem> updated = new ArrayList<>();
            updated.add(merged);
            for (WatchHistoryItem old : historyCache) {
                if (!old.seriesUrl.equals(merged.seriesUrl)) {
                    updated.add(old);
                }
                if (updated.size() >= MAX_HISTORY) {
                    break;
                }
            }
            historyCache = updated;
            cacheMutationGen++;
            json = serializeHistory(updated);
            writeAsync(() -> prefs.edit().putString(KEY_HISTORY, json).apply());
        }
        if (markDone) {
            markEpisodeWatched(item.seriesUrl, item.epSlug);
        }
    }

    public void updateHistoryProgress(String seriesUrl, String epSlug, long positionMs, long durationMs) {
        if (seriesUrl == null || seriesUrl.isEmpty() || epSlug == null || epSlug.isEmpty()) {
            return;
        }
        if (positionMs <= 0L && durationMs <= 0L) {
            return;
        }
        final String json;
        final boolean completed;
        synchronized (lock) {
            ensureHistoryLoaded();
            boolean changed = false;
            boolean doneFlag = false;
            List<WatchHistoryItem> updated = new ArrayList<>(historyCache.size());
            for (WatchHistoryItem h : historyCache) {
                if (!changed && seriesUrl.equals(h.seriesUrl) && epSlug.equals(h.epSlug)) {
                    WatchHistoryItem next = new WatchHistoryItem(
                            h.postId,
                            h.seriesUrl,
                            h.title,
                            h.posterUrl,
                            h.epSlug,
                            h.epTitle,
                            h.epUrl,
                            h.serverType,
                            System.currentTimeMillis(),
                            Math.max(0L, positionMs),
                            Math.max(0L, durationMs)
                    );
                    doneFlag = next.isCompleted();
                    updated.add(next);
                    changed = true;
                } else {
                    updated.add(h);
                }
            }
            if (!changed) {
                return;
            }
            historyCache = updated;
            cacheMutationGen++;
            completed = doneFlag;
            json = serializeHistory(updated);
            writeAsync(() -> prefs.edit().putString(KEY_HISTORY, json).apply());
        }
        if (completed) {
            markEpisodeWatched(seriesUrl, epSlug);
        }
    }

    public void removeHistory(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return;
        }
        final String json;
        synchronized (lock) {
            ensureHistoryLoaded();
            List<WatchHistoryItem> updated = new ArrayList<>();
            boolean removed = false;
            for (WatchHistoryItem h : historyCache) {
                if (seriesUrl.equals(h.seriesUrl)) {
                    removed = true;
                } else {
                    updated.add(h);
                }
            }
            if (!removed) {
                return;
            }
            historyCache = updated;
            cacheMutationGen++;
            json = serializeHistory(updated);
            writeAsync(() -> prefs.edit().putString(KEY_HISTORY, json).apply());
        }
    }

    public void clearHistory() {
        synchronized (lock) {
            historyCache = new ArrayList<>();
            cacheMutationGen++;
            writeAsync(() -> prefs.edit().putString(KEY_HISTORY, "[]").apply());
        }
    }

    public WatchHistoryItem findHistoryForSeries(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return null;
        }
        synchronized (lock) {
            ensureHistoryLoaded();
            for (WatchHistoryItem item : historyCache) {
                if (seriesUrl.equals(item.seriesUrl)) {
                    return item;
                }
            }
        }
        return null;
    }

    public List<WatchHistoryItem> getHistory() {
        synchronized (lock) {
            ensureHistoryLoaded();
            return new ArrayList<>(historyCache);
        }
    }

    public List<MovieItem> getHistoryAsMovies() {
        synchronized (lock) {
            ensureHistoryLoaded();
            ensureFavoritesLoaded();
            List<MovieItem> out = new ArrayList<>(historyCache.size());
            for (WatchHistoryItem h : historyCache) {
                String badge = h.isCompleted() ? ("Đã xong " + h.epTitle) : ("Tiếp " + h.epTitle);
                String subBadge = favoriteUrlSet.contains(h.seriesUrl) ? "Yêu thích" : "";
                out.add(new MovieItem(
                        h.title,
                        h.seriesUrl,
                        h.posterUrl,
                        badge,
                        subBadge,
                        0,
                        h.getProgressPermille(),
                        h.epTitle
                ));
            }
            return out;
        }
    }

    public boolean isFavorite(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return false;
        }
        synchronized (lock) {
            ensureFavoritesLoaded();
            return favoriteUrlSet.contains(seriesUrl);
        }
    }

    public boolean toggleFavorite(MovieItem item) {
        if (item == null || item.url.isEmpty()) {
            return false;
        }
        final String json;
        final boolean added;
        synchronized (lock) {
            ensureFavoritesLoaded();
            boolean removed = false;
            List<MovieItem> updated = new ArrayList<>(favoritesCache.size() + 1);
            for (MovieItem m : favoritesCache) {
                if (item.url.equals(m.url)) {
                    removed = true;
                } else {
                    updated.add(m);
                }
            }
            if (!removed) {
                updated.add(0, item);
                if (updated.size() > MAX_FAVORITES) {
                    updated = new ArrayList<>(updated.subList(0, MAX_FAVORITES));
                }
            }
            favoritesCache = updated;
            rebuildFavoriteUrlSet();
            cacheMutationGen++;
            added = !removed;
            json = serializeFavorites(updated);
            writeAsync(() -> prefs.edit().putString(KEY_FAVORITES, json).apply());
        }
        return added;
    }

    public List<MovieItem> getFavorites() {
        synchronized (lock) {
            ensureFavoritesLoaded();
            return new ArrayList<>(favoritesCache);
        }
    }

    public static final int MAX_BACKUP_BYTES = 2 * 1024 * 1024;

    public static final class BackupSnapshot {
        public final String json;
        public final int historyCount;
        public final int favoriteCount;

        BackupSnapshot(String json, int historyCount, int favoriteCount) {
            this.json = json;
            this.historyCount = historyCount;
            this.favoriteCount = favoriteCount;
        }
    }

    interface FileRenamer {
        boolean rename(File src, File dst);
    }

    /**
     * Serializes the current store state into a versioned JSON snapshot.
     * Throws {@link IllegalStateException} with the underlying cause if serialization fails.
     */
    public String exportBackupJson() {
        return exportBackupSnapshot().json;
    }

    public BackupSnapshot exportBackupSnapshot() {
        synchronized (lock) {
            try {
                ensureHistoryLoaded();
                ensureFavoritesLoaded();
                ensureRecentSearchesLoaded();
                ensureWatchedLoaded();
                ensureIntroSkipsLoaded();
                JSONObject root = new JSONObject();
                root.put("version", BACKUP_SCHEMA_VERSION);
                root.put("exportedAt", System.currentTimeMillis());
                root.put("history", new JSONArray(serializeHistory(historyCache)));
                root.put("favorites", new JSONArray(serializeFavorites(favoritesCache)));
                JSONArray recents = new JSONArray();
                for (String q : recentSearchesCache) recents.put(q);
                root.put("recentSearches", recents);
                root.put("watchedEpisodes", new JSONObject(serializeWatchedMap(watchedEpisodesCache)));
                root.put("introSkips", new JSONObject(serializeIntroSkips(introSkipCache)));
                root.put("preferDubbed", isPreferDubbed());
                root.put("prefer4k", isPrefer4k());
                root.put("preferredServer", getPreferredServerType());
                root.put("autoDowngradeOnLag", isAutoDowngradeOnLag());
                root.put("autoNextEpisode", isAutoNextEpisode());
                root.put("audioBoostDb", getAudioBoostDb());
                root.put("customBaseUrl", getCustomBaseUrl());
                return new BackupSnapshot(root.toString(), historyCache.size(), favoritesCache.size());
            } catch (Exception e) {
                throw new IllegalStateException("Không tạo được dữ liệu sao lưu", e);
            }
        }
    }

    /**
     * Writes backup JSON durably via a synced .tmp file, falling back to .bak replacement with rollback
     * on filesystems that reject atomic overwrite.
     */
    public static void writeBackupFileAtomically(File target, String json) throws IOException {
        writeBackupFileAtomically(target, json, File::renameTo);
    }

    static void writeBackupFileAtomically(File target, String json, FileRenamer renamer) throws IOException {
        if (target == null) {
            throw new IllegalArgumentException("Backup target file is null");
        }
        if (json == null || json.trim().isEmpty() || "{}".equals(json.trim())) {
            throw new IllegalArgumentException("Không tạo được dữ liệu sao lưu");
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
            throw new IOException("Không tạo được thư mục sao lưu");
        }
        String baseName = target.getName();
        File tmp = new File(parent, baseName + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw e;
        }
        boolean saved = renamer.rename(tmp, target);
        boolean rollbackFailed = false;
        File bak = new File(parent, baseName + ".bak");
        if (!saved && target.exists()) {
            if (bak.exists()) {
                //noinspection ResultOfMethodCallIgnored
                bak.delete();
            }
            if (renamer.rename(target, bak)) {
                saved = renamer.rename(tmp, target);
                if (saved) {
                    //noinspection ResultOfMethodCallIgnored
                    bak.delete();
                } else {
                    // Roll back original backup file if replacement fails
                    if (!renamer.rename(bak, target)) {
                        rollbackFailed = true;
                    }
                }
            }
        }
        if (!saved) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            if (rollbackFailed) {
                throw new IOException("Không thể ghi đè file sao lưu (bản cũ còn tại " + bak.getName() + ")");
            }
            throw new IOException("Không thể ghi đè file sao lưu");
        }
    }

    public static String readBackupFileBounded(File source, int maxBytes) throws IOException {
        if (source == null || !source.exists()) {
            throw new IOException("Chưa có file sao lưu");
        }
        if (!source.isFile()) {
            throw new IOException("Đường dẫn sao lưu không phải file hợp lệ");
        }
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        if (source.length() > maxBytes) {
            throw new IOException("File sao lưu quá lớn");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(Math.max(source.length(), 1024L), 65536L));
        try (FileInputStream fis = new FileInputStream(source)) {
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = fis.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("File sao lưu quá lớn");
                }
                out.write(buf, 0, n);
            }
        }
        if (out.size() == 0) {
            throw new IOException("File sao lưu rỗng");
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static boolean hasRecognizedBackupKey(JSONObject root) {
        return root.has("version")
                || root.has("history")
                || root.has("favorites")
                || root.has("recentSearches")
                || root.has("watchedEpisodes")
                || root.has("introSkips")
                || root.has("preferDubbed")
                || root.has("prefer4k")
                || root.has("preferredServer")
                || root.has("autoDowngradeOnLag")
                || root.has("autoNextEpisode")
                || root.has("audioBoostDb")
                || root.has("customBaseUrl");
    }

    private static final long DEFAULT_IMPORT_COMMIT_TIMEOUT_MS = 3_000L;

    public enum ImportStatus {
        SUCCESS,
        INVALID_FORMAT,
        IO_FAILURE,
        TIMEOUT,
        INTERRUPTED
    }

    public static final class ImportResult {
        public final ImportStatus status;
        public final int restoredCount;

        ImportResult(ImportStatus status, int restoredCount) {
            this.status = status;
            this.restoredCount = restoredCount;
        }

        public boolean isSuccess() {
            return status == ImportStatus.SUCCESS;
        }
    }

    /**
     * Merges a versioned backup JSON snapshot into the store.
     * Returns the number of restored history + favorite items, or -1 if invalid JSON or persistence fails.
     */
    public int importBackupJson(String json) {
        return importBackupJson(json, DEFAULT_IMPORT_COMMIT_TIMEOUT_MS);
    }

    int importBackupJson(String json, long commitTimeoutMs) {
        ImportResult result = importBackupDetailed(json, commitTimeoutMs);
        return result.isSuccess() ? result.restoredCount : -1;
    }

    public ImportResult importBackupDetailed(String json) {
        return importBackupDetailed(json, DEFAULT_IMPORT_COMMIT_TIMEOUT_MS);
    }

    ImportResult importBackupDetailed(String json, long commitTimeoutMs) {
        if (json == null || json.trim().isEmpty()) {
            return new ImportResult(ImportStatus.INVALID_FORMAT, -1);
        }
        final JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (Exception e) {
            return new ImportResult(ImportStatus.INVALID_FORMAT, -1);
        }
        if (!hasRecognizedBackupKey(root)) {
            return new ImportResult(ImportStatus.INVALID_FORMAT, -1);
        }

        int restoredCount = 0;
        boolean cacheMutated = false;
        long myGen = -1L;
        Future<Boolean> commitFuture = null;
        try {
            final String histJson;
            final String favJson;
            final String recentJson;
            final String watchedJson;
            final String introJson;
            synchronized (lock) {
                ensureHistoryLoaded();
                ensureFavoritesLoaded();
                ensureRecentSearchesLoaded();
                ensureWatchedLoaded();
                ensureIntroSkipsLoaded();

                myGen = ++cacheMutationGen;
                cacheMutated = true;

                JSONArray histArr = root.optJSONArray("history");
                if (histArr != null) {
                    Map<String, WatchHistoryItem> merged = new LinkedHashMap<>();
                    for (WatchHistoryItem old : historyCache) {
                        merged.put(old.seriesUrl, old);
                    }
                    for (int i = 0; i < histArr.length(); i++) {
                        WatchHistoryItem h = parseHistoryItem(histArr.optJSONObject(i));
                        if (h != null && !h.seriesUrl.isEmpty()) {
                            WatchHistoryItem existing = merged.get(h.seriesUrl);
                            if (existing == null || h.updatedAt >= existing.updatedAt) {
                                merged.put(h.seriesUrl, h);
                                restoredCount++;
                            }
                        }
                    }
                    List<WatchHistoryItem> out = new ArrayList<>(merged.values());
                    out.sort((a, b) -> Long.compare(b.updatedAt, a.updatedAt));
                    if (out.size() > MAX_HISTORY) {
                        out = new ArrayList<>(out.subList(0, MAX_HISTORY));
                    }
                    historyCache = out;
                }
                histJson = serializeHistory(historyCache);

                JSONArray favArr = root.optJSONArray("favorites");
                if (favArr != null) {
                    Map<String, MovieItem> merged = new LinkedHashMap<>();
                    for (int i = 0; i < favArr.length(); i++) {
                        MovieItem m = parseMovieItem(favArr.optJSONObject(i));
                        if (m != null && !m.url.isEmpty()) {
                            merged.put(m.url, m);
                            restoredCount++;
                        }
                    }
                    for (MovieItem old : favoritesCache) {
                        if (!merged.containsKey(old.url)) {
                            merged.put(old.url, old);
                        }
                    }
                    List<MovieItem> out = new ArrayList<>(merged.values());
                    if (out.size() > MAX_FAVORITES) {
                        out = new ArrayList<>(out.subList(0, MAX_FAVORITES));
                    }
                    favoritesCache = out;
                    rebuildFavoriteUrlSet();
                }
                favJson = serializeFavorites(favoritesCache);

                JSONArray recentArr = root.optJSONArray("recentSearches");
                if (recentArr != null) {
                    List<String> mergedRecent = new ArrayList<>();
                    Set<String> seenLower = new HashSet<>();
                    for (int i = 0; i < recentArr.length() && mergedRecent.size() < MAX_RECENT_SEARCHES; i++) {
                        String q = recentArr.optString(i, "").trim();
                        if (q.length() >= 2 && seenLower.add(q.toLowerCase(Locale.ROOT))) {
                            mergedRecent.add(q);
                        }
                    }
                    for (String old : recentSearchesCache) {
                        if (mergedRecent.size() >= MAX_RECENT_SEARCHES) break;
                        if (old.length() >= 2 && seenLower.add(old.toLowerCase(Locale.ROOT))) {
                            mergedRecent.add(old);
                        }
                    }
                    recentSearchesCache = mergedRecent;
                }
                JSONArray recentsOut = new JSONArray();
                for (String q : recentSearchesCache) recentsOut.put(q);
                recentJson = recentsOut.toString();

                JSONObject watchedObj = root.optJSONObject("watchedEpisodes");
                if (watchedObj != null) {
                    java.util.Iterator<String> keys = watchedObj.keys();
                    while (keys.hasNext()) {
                        String rawKey = keys.next();
                        String series = rawKey == null ? "" : rawKey.trim();
                        if (series.isEmpty()) continue;
                        JSONArray arr = watchedObj.optJSONArray(rawKey);
                        if (arr == null) continue;
                        Set<String> set = watchedEpisodesCache.remove(series);
                        if (set == null) {
                            set = new HashSet<>();
                        }
                        for (int i = 0; i < arr.length() && set.size() < MAX_WATCHED_EPS_PER_SERIES; i++) {
                            String ep = arr.optString(i, "").trim();
                            if (!ep.isEmpty()) set.add(ep);
                        }
                        if (!set.isEmpty()) {
                            watchedEpisodesCache.put(series, set);
                        }
                    }
                    while (watchedEpisodesCache.size() > MAX_WATCHED_SERIES) {
                        String oldest = watchedEpisodesCache.keySet().iterator().next();
                        watchedEpisodesCache.remove(oldest);
                    }
                }
                watchedJson = serializeWatchedMap(watchedEpisodesCache);

                JSONObject introObj = root.optJSONObject("introSkips");
                if (introObj != null) {
                    java.util.Iterator<String> keys = introObj.keys();
                    while (keys.hasNext()) {
                        String rawKey = keys.next();
                        String series = rawKey == null ? "" : rawKey.trim();
                        if (series.isEmpty()) continue;
                        int sec = introObj.optInt(rawKey, -1);
                        if (sec >= 15 && sec <= 300) {
                            introSkipCache.remove(series);
                            introSkipCache.put(series, sec);
                        }
                    }
                    while (introSkipCache.size() > MAX_WATCHED_SERIES) {
                        String oldest = introSkipCache.keySet().iterator().next();
                        introSkipCache.remove(oldest);
                    }
                }
                introJson = serializeIntroSkips(introSkipCache);

                final SharedPreferences.Editor editor = prefs.edit()
                        .putString(KEY_HISTORY, histJson)
                        .putString(KEY_FAVORITES, favJson)
                        .putString(KEY_RECENT_SEARCHES, recentJson)
                        .putString(KEY_WATCHED_EPISODES, watchedJson)
                        .putString(KEY_INTRO_SKIPS, introJson);
                if (root.has("preferDubbed")) {
                    editor.putBoolean(KEY_PREF_DUBBED, root.optBoolean("preferDubbed", true));
                }
                if (root.has("prefer4k")) {
                    editor.putBoolean(KEY_PREF_4K, root.optBoolean("prefer4k", true));
                }
                if (root.has("preferredServer")) {
                    editor.putString(KEY_PREF_SERVER, upgradeLegacyV1Server(root.optString("preferredServer", "vip4ktm_v2")));
                }
                if (root.has("autoDowngradeOnLag")) {
                    editor.putBoolean(KEY_AUTO_DOWNGRADE_ON_LAG, root.optBoolean("autoDowngradeOnLag", true));
                }
                if (root.has("autoNextEpisode")) {
                    editor.putBoolean(KEY_AUTO_NEXT_EP, root.optBoolean("autoNextEpisode", true));
                }
                if (root.has("audioBoostDb")) {
                    editor.putInt(KEY_AUDIO_BOOST_DB, normalizeAudioBoostDb(root.optInt("audioBoostDb", 0)));
                }
                if (root.has("customBaseUrl")) {
                    editor.putString(KEY_CUSTOM_BASE_URL, sanitizeBaseUrl(root.optString("customBaseUrl", "")));
                }
                // Serialize through IO_EXECUTOR inside lock so no older queued write can overwrite the import.
                // Also roll back stale RAM caches automatically if an already-started commit later fails.
                final long expectedGen = myGen;
                commitFuture = IO_EXECUTOR.submit(() -> {
                    try {
                        boolean ok = editor.commit();
                        if (!ok) {
                            rollbackCachesToDiskIfUnchanged(expectedGen);
                        }
                        return ok;
                    } catch (RuntimeException ex) {
                        rollbackCachesToDiskIfUnchanged(expectedGen);
                        throw ex;
                    }
                });
            }
        } catch (Exception e) {
            if (cacheMutated && commitFuture == null) {
                rollbackCachesToDiskIfUnchanged(myGen);
            }
            return new ImportResult(ImportStatus.IO_FAILURE, -1);
        }

        try {
            Boolean committed = commitFuture.get(Math.max(1L, commitTimeoutMs), TimeUnit.MILLISECONDS);
            if (!Boolean.TRUE.equals(committed)) {
                rollbackCachesToDiskIfUnchanged(myGen);
                return new ImportResult(ImportStatus.IO_FAILURE, -1);
            }
            return new ImportResult(ImportStatus.SUCCESS, restoredCount);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            if (commitFuture.cancel(false)) {
                rollbackCachesToDiskIfUnchanged(myGen);
            }
            return new ImportResult(ImportStatus.INTERRUPTED, -1);
        } catch (ExecutionException ee) {
            rollbackCachesToDiskIfUnchanged(myGen);
            return new ImportResult(ImportStatus.IO_FAILURE, -1);
        } catch (TimeoutException te) {
            if (commitFuture.cancel(false)) {
                rollbackCachesToDiskIfUnchanged(myGen);
            }
            return new ImportResult(ImportStatus.TIMEOUT, -1);
        }
    }

    private void rollbackCachesToDiskIfUnchanged(long expectedGen) {
        synchronized (lock) {
            if (cacheMutationGen != expectedGen) {
                return;
            }
            historyCache = null;
            favoritesCache = null;
            favoriteUrlSet = null;
            recentSearchesCache = null;
            watchedEpisodesCache = null;
            introSkipCache = null;
        }
    }

    private void ensureHistoryLoaded() {
        if (historyCache != null) return;
        String raw = prefs.getString(KEY_HISTORY, "[]");
        List<WatchHistoryItem> loaded = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                WatchHistoryItem h = parseHistoryItem(arr.optJSONObject(i));
                if (h != null && !h.seriesUrl.isEmpty()) {
                    loaded.add(h);
                }
            }
        } catch (Exception ignored) {
        }
        historyCache = loaded;
    }

    private void ensureFavoritesLoaded() {
        if (favoritesCache != null && favoriteUrlSet != null) return;
        String raw = prefs.getString(KEY_FAVORITES, "[]");
        List<MovieItem> loaded = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                MovieItem m = parseMovieItem(arr.optJSONObject(i));
                if (m != null && !m.url.isEmpty()) {
                    loaded.add(m);
                }
            }
        } catch (Exception ignored) {
        }
        favoritesCache = loaded;
        rebuildFavoriteUrlSet();
    }

    private void rebuildFavoriteUrlSet() {
        favoriteUrlSet = new HashSet<>(Math.max(16, favoritesCache.size() * 2));
        for (MovieItem m : favoritesCache) {
            favoriteUrlSet.add(m.url);
        }
    }

    private void ensureRecentSearchesLoaded() {
        if (recentSearchesCache != null) return;
        String raw = prefs.getString(KEY_RECENT_SEARCHES, "[]");
        List<String> loaded = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String q = arr.optString(i, "").trim();
                if (!q.isEmpty()) {
                    loaded.add(q);
                }
            }
        } catch (Exception ignored) {
        }
        recentSearchesCache = loaded;
    }

    private void ensureWatchedLoaded() {
        if (watchedEpisodesCache != null) return;
        String raw = prefs.getString(KEY_WATCHED_EPISODES, "{}");
        Map<String, Set<String>> loaded = new LinkedHashMap<>();
        try {
            JSONObject obj = new JSONObject(raw);
            java.util.Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String series = keys.next();
                JSONArray arr = obj.optJSONArray(series);
                if (arr == null) continue;
                Set<String> set = new HashSet<>();
                for (int i = 0; i < arr.length(); i++) {
                    String ep = arr.optString(i, "").trim();
                    if (!ep.isEmpty()) set.add(ep);
                }
                if (!set.isEmpty()) {
                    loaded.put(series, set);
                }
            }
        } catch (Exception ignored) {
        }
        watchedEpisodesCache = loaded;
    }

    private void ensureIntroSkipsLoaded() {
        if (introSkipCache != null) return;
        String raw = prefs.getString(KEY_INTRO_SKIPS, "{}");
        Map<String, Integer> loaded = new LinkedHashMap<>();
        try {
            JSONObject obj = new JSONObject(raw);
            java.util.Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String series = keys.next();
                int sec = obj.optInt(series, -1);
                if (sec >= 15 && sec <= 300) {
                    loaded.put(series, sec);
                }
            }
        } catch (Exception ignored) {
        }
        introSkipCache = loaded;
    }

    private static WatchHistoryItem parseHistoryItem(JSONObject o) {
        if (o == null) return null;
        return new WatchHistoryItem(
                o.optString("postId"),
                o.optString("seriesUrl"),
                o.optString("title"),
                o.optString("posterUrl"),
                o.optString("epSlug"),
                o.optString("epTitle"),
                o.optString("epUrl"),
                o.optString("serverType"),
                o.optLong("updatedAt", 0L),
                o.optLong("positionMs", 0L),
                o.optLong("durationMs", 0L)
        );
    }

    private static MovieItem parseMovieItem(JSONObject o) {
        if (o == null) return null;
        return new MovieItem(
                o.optString("title"),
                o.optString("url"),
                o.optString("posterUrl"),
                o.optString("badge"),
                o.optString("subBadge"),
                0
        );
    }

    private static String serializeHistory(List<WatchHistoryItem> updated) {
        JSONArray arr = new JSONArray();
        for (WatchHistoryItem h : updated) {
            try {
                JSONObject o = new JSONObject();
                o.put("postId", h.postId);
                o.put("seriesUrl", h.seriesUrl);
                o.put("title", h.title);
                o.put("posterUrl", h.posterUrl);
                o.put("epSlug", h.epSlug);
                o.put("epTitle", h.epTitle);
                o.put("epUrl", h.epUrl);
                o.put("serverType", h.serverType);
                o.put("updatedAt", h.updatedAt);
                o.put("positionMs", h.positionMs);
                o.put("durationMs", h.durationMs);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr.toString();
    }

    private static String serializeFavorites(List<MovieItem> updated) {
        JSONArray arr = new JSONArray();
        for (MovieItem m : updated) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", m.title);
                o.put("url", m.url);
                o.put("posterUrl", m.posterUrl);
                o.put("badge", m.badge);
                o.put("subBadge", m.subBadge);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr.toString();
    }

    private static String serializeWatchedMap(Map<String, Set<String>> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Set<String>> e : map.entrySet()) {
            try {
                JSONArray arr = new JSONArray();
                for (String ep : e.getValue()) {
                    arr.put(ep);
                }
                obj.put(e.getKey(), arr);
            } catch (Exception ignored) {
            }
        }
        return obj.toString();
    }

    private static String serializeIntroSkips(Map<String, Integer> map) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            try {
                obj.put(e.getKey(), e.getValue());
            } catch (Exception ignored) {
            }
        }
        return obj.toString();
    }
}
