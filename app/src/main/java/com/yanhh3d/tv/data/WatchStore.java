package com.yanhh3d.tv.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.WatchHistoryItem;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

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
    private static final String KEY_RECENT_SEARCHES = "recent_searches";
    private static final int MAX_HISTORY = 30;
    private static final int MAX_FAVORITES = 60;
    private static final int MAX_RECENT_SEARCHES = 8;

    public static final int VIDEO_FIT_CONTAIN = 0;
    public static final int VIDEO_FIT_COVER = 1;
    public static final int VIDEO_FIT_STRETCH = 2;

    private static final float[] SPEED_STEPS = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};

    private final SharedPreferences prefs;

    public WatchStore(Context context) {
        this(context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE));
    }

    public WatchStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public boolean isPreferDubbed() {
        return prefs.getBoolean(KEY_PREF_DUBBED, true);
    }

    public boolean isPrefer4k() {
        return prefs.getBoolean(KEY_PREF_4K, true);
    }

    public String getPreferredServerType() {
        migrateLegacyServerPreferenceIfNeeded();
        return prefs.getString(KEY_PREF_SERVER, "vip4ktm_v2");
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
        if (serverType == null) {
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
        int idx = 1; // default 1.0f
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (Math.abs(cur - SPEED_STEPS[i]) < 0.01f) {
                idx = i;
                break;
            }
        }
        // Cycle forward: 1.0 -> 1.25 -> 1.5 -> 2.0 -> 0.75 -> 1.0
        float next = SPEED_STEPS[(idx + 1) % SPEED_STEPS.length];
        setPlaybackSpeed(next);
        return next;
    }

    public static String formatPlaybackSpeed(float speed) {
        if (Math.abs(speed - 1.0f) < 0.01f) return "1.0x";
        if (Math.abs(speed - 2.0f) < 0.01f) return "2.0x";
        if (Math.abs(speed - 1.5f) < 0.01f) return "1.5x";
        return String.format(java.util.Locale.US, "%.2fx", speed);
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

    public List<String> getRecentSearches() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(KEY_RECENT_SEARCHES, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String q = arr.optString(i, "").trim();
                if (!q.isEmpty()) {
                    out.add(q);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public void addRecentSearch(String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) {
            return;
        }
        List<String> updated = new ArrayList<>();
        updated.add(q);
        for (String existing : getRecentSearches()) {
            if (!existing.equalsIgnoreCase(q)) {
                updated.add(existing);
            }
            if (updated.size() >= MAX_RECENT_SEARCHES) {
                break;
            }
        }
        JSONArray arr = new JSONArray();
        for (String item : updated) {
            arr.put(item);
        }
        prefs.edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply();
    }

    public void clearRecentSearches() {
        prefs.edit().putString(KEY_RECENT_SEARCHES, "[]").apply();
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

    public void saveHistory(WatchHistoryItem item) {
        if (item == null || item.seriesUrl.isEmpty()) {
            return;
        }
        List<WatchHistoryItem> current = getHistory();
        WatchHistoryItem merged = item;
        if (item.positionMs <= 0L && item.durationMs <= 0L) {
            for (WatchHistoryItem old : current) {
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
        for (WatchHistoryItem old : current) {
            if (!old.seriesUrl.equals(merged.seriesUrl)) {
                updated.add(old);
            }
            if (updated.size() >= MAX_HISTORY) {
                break;
            }
        }
        persistHistory(updated);
    }

    public void updateHistoryProgress(String seriesUrl, String epSlug, long positionMs, long durationMs) {
        if (seriesUrl == null || seriesUrl.isEmpty() || epSlug == null || epSlug.isEmpty()) {
            return;
        }
        if (positionMs <= 0L && durationMs <= 0L) {
            return;
        }
        List<WatchHistoryItem> current = getHistory();
        boolean changed = false;
        List<WatchHistoryItem> updated = new ArrayList<>(current.size());
        for (WatchHistoryItem h : current) {
            if (!changed && seriesUrl.equals(h.seriesUrl) && epSlug.equals(h.epSlug)) {
                updated.add(new WatchHistoryItem(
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
                ));
                changed = true;
            } else {
                updated.add(h);
            }
        }
        if (changed) {
            persistHistory(updated);
        }
    }

    public void removeHistory(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return;
        }
        List<WatchHistoryItem> updated = new ArrayList<>();
        boolean removed = false;
        for (WatchHistoryItem h : getHistory()) {
            if (seriesUrl.equals(h.seriesUrl)) {
                removed = true;
            } else {
                updated.add(h);
            }
        }
        if (removed) {
            persistHistory(updated);
        }
    }

    public void clearHistory() {
        prefs.edit().putString(KEY_HISTORY, "[]").apply();
    }

    private void persistHistory(List<WatchHistoryItem> updated) {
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
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply();
    }

    public WatchHistoryItem findHistoryForSeries(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return null;
        }
        for (WatchHistoryItem item : getHistory()) {
            if (seriesUrl.equals(item.seriesUrl)) {
                return item;
            }
        }
        return null;
    }

    public List<WatchHistoryItem> getHistory() {
        List<WatchHistoryItem> list = new ArrayList<>();
        String raw = prefs.getString(KEY_HISTORY, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                list.add(new WatchHistoryItem(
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
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public List<MovieItem> getHistoryAsMovies() {
        List<MovieItem> out = new ArrayList<>();
        for (WatchHistoryItem h : getHistory()) {
            String badge = h.isCompleted() ? ("Đã xong " + h.epTitle) : ("Tiếp " + h.epTitle);
            String subBadge = isFavorite(h.seriesUrl) ? "Yêu thích" : "";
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

    public boolean isFavorite(String seriesUrl) {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            return false;
        }
        for (MovieItem m : getFavorites()) {
            if (seriesUrl.equals(m.url)) {
                return true;
            }
        }
        return false;
    }

    public boolean toggleFavorite(MovieItem item) {
        if (item == null || item.url.isEmpty()) {
            return false;
        }
        List<MovieItem> current = getFavorites();
        boolean removed = false;
        List<MovieItem> updated = new ArrayList<>();
        for (MovieItem m : current) {
            if (item.url.equals(m.url)) {
                removed = true;
            } else {
                updated.add(m);
            }
        }
        if (!removed) {
            updated.add(0, item);
            if (updated.size() > MAX_FAVORITES) {
                updated = updated.subList(0, MAX_FAVORITES);
            }
        }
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
        prefs.edit().putString(KEY_FAVORITES, arr.toString()).apply();
        return !removed;
    }

    public List<MovieItem> getFavorites() {
        List<MovieItem> list = new ArrayList<>();
        String raw = prefs.getString(KEY_FAVORITES, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                list.add(new MovieItem(
                        o.optString("title"),
                        o.optString("url"),
                        o.optString("posterUrl"),
                        o.optString("badge"),
                        o.optString("subBadge"),
                        0
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }
}
