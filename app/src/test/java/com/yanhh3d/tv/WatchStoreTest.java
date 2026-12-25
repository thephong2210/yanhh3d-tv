package com.yanhh3d.tv;

import android.content.SharedPreferences;

import com.yanhh3d.tv.data.WatchStore;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class WatchStoreTest {

    private static final class InMemoryPrefs implements SharedPreferences {
        private final Map<String, Object> map = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(map); }
        @Override public String getString(String key, String defValue) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : defValue;
        }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = map.get(key);
            return v instanceof Set ? (Set<String>) v : defValues;
        }
        @Override public int getInt(String key, int defValue) {
            Object v = map.get(key);
            return v instanceof Integer ? (Integer) v : defValue;
        }
        @Override public long getLong(String key, long defValue) {
            Object v = map.get(key);
            return v instanceof Long ? (Long) v : defValue;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = map.get(key);
            return v instanceof Float ? (Float) v : defValue;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = map.get(key);
            return v instanceof Boolean ? (Boolean) v : defValue;
        }
        @Override public boolean contains(String key) { return map.containsKey(key); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

        @Override
        public Editor edit() {
            return new Editor() {
                private final Map<String, Object> pending = new HashMap<>();
                private final Set<String> removals = new HashSet<>();
                private boolean clear = false;

                @Override public Editor putString(String k, String v) { pending.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { pending.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { pending.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { pending.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                @Override public Editor remove(String k) { removals.add(k); return this; }
                @Override public Editor clear() { clear = true; return this; }

                @Override
                public boolean commit() {
                    if (clear) map.clear();
                    for (String r : removals) map.remove(r);
                    map.putAll(pending);
                    return true;
                }

                @Override
                public void apply() {
                    commit();
                }
            };
        }
    }

    @Test
    public void defaultsPreserveDubbed4kV2AndEnableAutoDowngradeOnLag() {
        WatchStore store = new WatchStore(new InMemoryPrefs());
        assertTrue(store.isPreferDubbed());
        assertTrue(store.isPrefer4k());
        assertEquals("vip4ktm_v2", store.getPreferredServerType());
        assertTrue(store.isAutoDowngradeOnLag());
        assertEquals("Tự mượt 1080p: Bật", store.getAutoDowngradeLabel());
    }

    @Test
    public void cycleAudioQualityPreference_cyclesThroughAllV2Servers() {
        WatchStore store = new WatchStore(new InMemoryPrefs());
        assertEquals("vip4ktm_v2", store.getPreferredServerType());

        store.cycleAudioQualityPreference();
        assertTrue(store.isPreferDubbed());
        assertFalse(store.isPrefer4k());
        assertEquals("pro_tm", store.getPreferredServerType());

        store.cycleAudioQualityPreference();
        assertFalse(store.isPreferDubbed());
        assertTrue(store.isPrefer4k());
        assertEquals("vip4k_v2", store.getPreferredServerType());

        store.cycleAudioQualityPreference();
        assertFalse(store.isPreferDubbed());
        assertFalse(store.isPrefer4k());
        assertEquals("pro", store.getPreferredServerType());

        store.cycleAudioQualityPreference();
        assertTrue(store.isPreferDubbed());
        assertTrue(store.isPrefer4k());
        assertEquals("vip4ktm_v2", store.getPreferredServerType());
    }

    @Test
    public void legacyV1ServerPreferences_migrateOnceToV2() {
        String[][] pairs = {
                {"vip4ktm", "vip4ktm_v2"},
                {"tiktm", "pro_tm"},
                {"vip4k", "vip4k_v2"},
                {"tiktik", "pro"}
        };
        for (String[] pair : pairs) {
            InMemoryPrefs prefs = new InMemoryPrefs();
            prefs.edit().putString("pref_server", pair[0]).apply();
            WatchStore store = new WatchStore(prefs);
            assertEquals(pair[1], store.getPreferredServerType());
            assertEquals(pair[1], prefs.getString("pref_server", ""));
            assertTrue(prefs.getBoolean("pref_v2_default_migrated", false));
        }

        // After migration flag is set, explicit V1 override is preserved
        InMemoryPrefs alreadyMigrated = new InMemoryPrefs();
        WatchStore migratedStore = new WatchStore(alreadyMigrated);
        migratedStore.setAudioQualityPreference(true, true, "vip4ktm");
        assertEquals("vip4ktm", migratedStore.getPreferredServerType());
    }

    @Test
    public void autoDowngradePreference_togglesAndPersistsIndependently() {
        WatchStore store = new WatchStore(new InMemoryPrefs());

        store.setAutoDowngradeOnLag(false);
        assertFalse(store.isAutoDowngradeOnLag());
        assertEquals("Tự mượt 1080p: Tắt", store.getAutoDowngradeLabel());

        assertTrue(store.toggleAutoDowngradeOnLag());
        assertTrue(store.isAutoDowngradeOnLag());
        assertEquals("Tự mượt 1080p: Bật", store.getAutoDowngradeLabel());

        assertFalse(store.toggleAutoDowngradeOnLag());
        assertFalse(store.isAutoDowngradeOnLag());

        store.cycleAudioQualityPreference();
        assertTrue(store.isPreferDubbed());
        assertFalse(store.isPrefer4k());
        assertEquals("pro_tm", store.getPreferredServerType());
        assertFalse(store.isAutoDowngradeOnLag());
    }

    @Test
    public void autoNextEpisode_defaultsTrueAndTogglesCleanly() {
        WatchStore store = new WatchStore(new InMemoryPrefs());
        assertTrue(store.isAutoNextEpisode());
        assertEquals("Tự chuyển tập: Bật", store.getAutoNextLabel());

        assertFalse(store.toggleAutoNextEpisode());
        assertFalse(store.isAutoNextEpisode());
        assertEquals("Tự chuyển tập: Tắt", store.getAutoNextLabel());

        assertTrue(store.toggleAutoNextEpisode());
        assertTrue(store.isAutoNextEpisode());
    }

    @Test
    public void playbackSpeed_cyclesFormatsAndClampsInvalidValues() {
        WatchStore store = new WatchStore(new InMemoryPrefs());
        assertEquals(1.0f, store.getPlaybackSpeed(), 0.001f);
        assertEquals("1.0x", WatchStore.formatPlaybackSpeed(1.0f));

        assertEquals(1.25f, store.cyclePlaybackSpeed(), 0.001f);
        assertEquals("1.25x", WatchStore.formatPlaybackSpeed(1.25f));
        assertEquals(1.5f, store.cyclePlaybackSpeed(), 0.001f);
        assertEquals("1.5x", WatchStore.formatPlaybackSpeed(1.5f));
        assertEquals(2.0f, store.cyclePlaybackSpeed(), 0.001f);
        assertEquals("2.0x", WatchStore.formatPlaybackSpeed(2.0f));
        assertEquals(0.75f, store.cyclePlaybackSpeed(), 0.001f);
        assertEquals("0.75x", WatchStore.formatPlaybackSpeed(0.75f));
        assertEquals(1.0f, store.cyclePlaybackSpeed(), 0.001f);

        store.setPlaybackSpeed(9.9f);
        assertEquals(1.0f, store.getPlaybackSpeed(), 0.001f);
    }

    @Test
    public void videoFitMode_cyclesLabelsAndClampsInvalidValues() {
        WatchStore store = new WatchStore(new InMemoryPrefs());
        assertEquals(WatchStore.VIDEO_FIT_CONTAIN, store.getVideoFitMode());
        assertEquals("Vừa khung", WatchStore.getVideoFitLabel(WatchStore.VIDEO_FIT_CONTAIN));

        assertEquals(WatchStore.VIDEO_FIT_COVER, store.cycleVideoFitMode());
        assertEquals("Cắt đầy", WatchStore.getVideoFitLabel(WatchStore.VIDEO_FIT_COVER));

        assertEquals(WatchStore.VIDEO_FIT_STRETCH, store.cycleVideoFitMode());
        assertEquals("Giãn đầy", WatchStore.getVideoFitLabel(WatchStore.VIDEO_FIT_STRETCH));

        assertEquals(WatchStore.VIDEO_FIT_CONTAIN, store.cycleVideoFitMode());

        store.setVideoFitMode(99);
        assertEquals(WatchStore.VIDEO_FIT_CONTAIN, store.getVideoFitMode());
    }

    @Test
    public void watchHistoryItem_progressCompletionAndResumeRules() {
        com.yanhh3d.tv.model.WatchHistoryItem fresh = new com.yanhh3d.tv.model.WatchHistoryItem(
                "1", "https://yanhh3d.ee/a", "A", "", "tap-1", "Tập 1", "", "vip4ktm_v2", 1L, 0L, 1200_000L);
        assertFalse(fresh.isCompleted());
        assertFalse(fresh.hasResumablePosition());
        assertEquals(0, fresh.getProgressPermille());

        com.yanhh3d.tv.model.WatchHistoryItem mid = new com.yanhh3d.tv.model.WatchHistoryItem(
                "1", "https://yanhh3d.ee/a", "A", "", "tap-1", "Tập 1", "", "vip4ktm_v2", 1L, 600_000L, 1200_000L);
        assertFalse(mid.isCompleted());
        assertTrue(mid.hasResumablePosition());
        assertEquals(500, mid.getProgressPermille());

        com.yanhh3d.tv.model.WatchHistoryItem done = new com.yanhh3d.tv.model.WatchHistoryItem(
                "1", "https://yanhh3d.ee/a", "A", "", "tap-1", "Tập 1", "", "vip4ktm_v2", 1L, 1150_000L, 1200_000L);
        assertTrue(done.isCompleted());
        assertFalse(done.hasResumablePosition());
        assertEquals(1000, done.getProgressPermille());
    }

    @Test
    public void uiUtilsFormatClockMs_formatsMinutesAndHours() {
        assertEquals("00:00", com.yanhh3d.tv.util.UiUtils.formatClockMs(0L));
        assertEquals("00:00", com.yanhh3d.tv.util.UiUtils.formatClockMs(-5000L));
        assertEquals("14:32", com.yanhh3d.tv.util.UiUtils.formatClockMs(872_000L));
        assertEquals("1:05:09", com.yanhh3d.tv.util.UiUtils.formatClockMs(3909_000L));
    }

    @Test
    public void movieItem_clampsProgressPermilleAndDefaultsGracefully() {
        com.yanhh3d.tv.model.MovieItem legacy = new com.yanhh3d.tv.model.MovieItem("T", "u", "p", "b", "s", 1);
        assertEquals(0, legacy.progressPermille);
        assertEquals("", legacy.metaText);

        com.yanhh3d.tv.model.MovieItem over = new com.yanhh3d.tv.model.MovieItem("T", "u", "p", "b", "s", 1, 1500, "Tập 5");
        assertEquals(1000, over.progressPermille);
        com.yanhh3d.tv.model.MovieItem under = new com.yanhh3d.tv.model.MovieItem("T", "u", "p", "b", "s", 1, -20, null);
        assertEquals(0, under.progressPermille);
        assertEquals("", under.metaText);
    }
}
