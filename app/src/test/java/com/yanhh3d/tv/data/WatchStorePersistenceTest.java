package com.yanhh3d.tv.data;

import android.content.SharedPreferences;

import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.WatchHistoryItem;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class WatchStorePersistenceTest {

    private static final class InMemoryPrefs implements SharedPreferences {
        final Map<String, Object> data = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(data); }
        @Override public String getString(String key, String defValue) {
            Object v = data.get(key);
            return v instanceof String ? (String) v : defValue;
        }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) {
            Object v = data.get(key);
            return v instanceof Set ? (Set<String>) v : defValues;
        }
        @Override public int getInt(String key, int defValue) {
            Object v = data.get(key);
            return v instanceof Integer ? (Integer) v : defValue;
        }
        @Override public long getLong(String key, long defValue) {
            Object v = data.get(key);
            return v instanceof Long ? (Long) v : defValue;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = data.get(key);
            return v instanceof Float ? (Float) v : defValue;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = data.get(key);
            return v instanceof Boolean ? (Boolean) v : defValue;
        }
        @Override public boolean contains(String key) { return data.containsKey(key); }
        @Override public Editor edit() { return new MemEditor(); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {}

        private final class MemEditor implements Editor {
            private final Map<String, Object> pending = new HashMap<>();
            private final Set<String> removals = new java.util.HashSet<>();
            private boolean clearAll = false;

            @Override public Editor putString(String key, String value) { pending.put(key, value); return this; }
            @Override public Editor putStringSet(String key, Set<String> values) { pending.put(key, values); return this; }
            @Override public Editor putInt(String key, int value) { pending.put(key, value); return this; }
            @Override public Editor putLong(String key, long value) { pending.put(key, value); return this; }
            @Override public Editor putFloat(String key, float value) { pending.put(key, value); return this; }
            @Override public Editor putBoolean(String key, boolean value) { pending.put(key, value); return this; }
            @Override public Editor remove(String key) { removals.add(key); return this; }
            @Override public Editor clear() { clearAll = true; return this; }
            @Override public boolean commit() { apply(); return true; }
            @Override public void apply() {
                synchronized (data) {
                    if (clearAll) data.clear();
                    for (String r : removals) data.remove(r);
                    data.putAll(pending);
                }
            }
        }
    }

    @Test
    public void historyProgressWatchedFavoritesAndBackupRoundTrip() {
        InMemoryPrefs prefs = new InMemoryPrefs();
        WatchStore store = new WatchStore(prefs);

        // Save history & preserve progress when re-saving same episode with 0ms
        store.saveHistory(new WatchHistoryItem(
                "101", "https://yanhh3d.ee/tien-nghich", "Tiên Nghịch", "https://img/tn.jpg",
                "tap-1", "Tập 1", "https://yanhh3d.ee/tien-nghich/tap-1", "vip4ktm_v2", 1000L, 120_000L, 1_200_000L));
        store.saveHistory(new WatchHistoryItem(
                "101", "https://yanhh3d.ee/tien-nghich", "Tiên Nghịch", "https://img/tn.jpg",
                "tap-1", "Tập 1", "https://yanhh3d.ee/tien-nghich/tap-1", "vip4ktm_v2", 2000L, 0L, 0L));
        WatchHistoryItem found = store.findHistoryForSeries("https://yanhh3d.ee/tien-nghich");
        assertNotNull(found);
        assertEquals(120_000L, found.positionMs);

        // Completing episode automatically marks watched
        store.updateHistoryProgress("https://yanhh3d.ee/tien-nghich", "tap-1", 1_180_000L, 1_200_000L);
        assertTrue(store.isEpisodeWatched("https://yanhh3d.ee/tien-nghich", "tap-1"));
        assertFalse(store.isEpisodeWatched("https://yanhh3d.ee/tien-nghich", "tap-2"));

        // Per-series intro skip & audio boost
        assertEquals(WatchStore.DEFAULT_INTRO_SKIP_SEC, store.getIntroSkipSeconds("https://yanhh3d.ee/tien-nghich"));
        store.setIntroSkipSeconds("https://yanhh3d.ee/tien-nghich", 95);
        assertEquals(95, store.getIntroSkipSeconds("https://yanhh3d.ee/tien-nghich"));
        assertEquals(3, store.cycleAudioBoostDb());
        assertEquals(6, store.cycleAudioBoostDb());
        assertEquals(0, store.cycleAudioBoostDb());

        // Favorites & O(1) subBadge integration in getHistoryAsMovies
        assertTrue(store.toggleFavorite(new MovieItem("Tiên Nghịch", "https://yanhh3d.ee/tien-nghich", "https://img/tn.jpg", "4K", "", 0)));
        assertTrue(store.isFavorite("https://yanhh3d.ee/tien-nghich"));
        assertEquals("Yêu thích", store.getHistoryAsMovies().get(0).subBadge);

        // Recent searches dedup & min length 2
        store.addRecentSearch("a");
        store.addRecentSearch("Tiên Nghịch");
        store.addRecentSearch("Phàm Nhân");
        store.addRecentSearch("tiên nghịch");
        assertEquals(2, store.getRecentSearches().size());
        assertEquals("tiên nghịch", store.getRecentSearches().get(0));

        // Custom base URL sanitization
        assertEquals("https://mirror.example.com", WatchStore.sanitizeBaseUrl("mirror.example.com/"));
        assertEquals("https://mirror.example.com", WatchStore.sanitizeBaseUrl("HTTPS://MIRROR.EXAMPLE.COM/"));
        assertEquals("https://127.0.0.1:8080", WatchStore.sanitizeBaseUrl("https://127.0.0.1:8080/"));
        assertEquals("", WatchStore.sanitizeBaseUrl("bad url with spaces"));
        assertEquals("", WatchStore.sanitizeBaseUrl("ftp://mirror.example.com"));
        assertEquals("", WatchStore.sanitizeBaseUrl("javascript:alert(1.2)"));
        assertEquals("", WatchStore.sanitizeBaseUrl("https://user:pass@mirror.example.com"));
        assertEquals("", WatchStore.sanitizeBaseUrl("https://mirror.example.com?q=1"));
        assertEquals("", WatchStore.sanitizeBaseUrl("https://mirror.example.com#frag"));

        // Backup export & import into fresh store
        store.flushPendingWrites();
        String backup = store.exportBackupJson();
        WatchStore fresh = new WatchStore(new InMemoryPrefs());
        int restored = fresh.importBackupJson(backup);
        assertTrue(restored >= 2);
        assertTrue(fresh.isFavorite("https://yanhh3d.ee/tien-nghich"));
        assertTrue(fresh.isEpisodeWatched("https://yanhh3d.ee/tien-nghich", "tap-1"));
        assertEquals(95, fresh.getIntroSkipSeconds("https://yanhh3d.ee/tien-nghich"));
        assertEquals(-1, fresh.importBackupJson("{not valid json"));
        fresh.flushPendingWrites();
    }

    @Test
    public void capsHistoryAtMaxAndRecoversFromCorruptJson() {
        InMemoryPrefs prefs = new InMemoryPrefs();
        prefs.data.put("watch_history", "{corrupt");
        prefs.data.put("favorites", "null");
        WatchStore store = new WatchStore(prefs);
        assertEquals(Collections.emptyList(), store.getHistory());
        assertEquals(Collections.emptyList(), store.getFavorites());

        for (int i = 0; i < WatchStore.MAX_HISTORY + 10; i++) {
            store.saveHistory(new WatchHistoryItem(
                    String.valueOf(i), "https://yanhh3d.ee/s-" + i, "Series " + i, "",
                    "tap-1", "Tập 1", "https://yanhh3d.ee/s-" + i + "/tap-1", "vip4ktm_v2", i));
        }
        assertEquals(WatchStore.MAX_HISTORY, store.getHistory().size());
        store.flushPendingWrites();
    }

    @Test
    public void importBackup_keepsNewerHistoryRestoresRecentSearchesAndCapsSeries() throws Exception {
        InMemoryPrefs localPrefs = new InMemoryPrefs();
        WatchStore local = new WatchStore(localPrefs);
        local.saveHistory(new WatchHistoryItem(
                "1", "https://yanhh3d.ee/show-a", "Show A", "", "tap-5", "Tập 5",
                "https://yanhh3d.ee/show-a/tap-5", "vip4ktm_v2", 5000L, 300_000L, 1_200_000L));
        local.addRecentSearch("Local Query");
        local.flushPendingWrites();

        StringBuilder watchedSb = new StringBuilder("{");
        StringBuilder introSb = new StringBuilder("{");
        for (int i = 0; i < WatchStore.MAX_WATCHED_SERIES + 20; i++) {
            if (i > 0) {
                watchedSb.append(',');
                introSb.append(',');
            }
            watchedSb.append("\"https://yanhh3d.ee/w-").append(i).append("\":[\"tap-1\"]");
            introSb.append("\"https://yanhh3d.ee/i-").append(i).append("\":90");
        }
        watchedSb.append('}');
        introSb.append('}');

        String backupJson = "{"
                + "\"version\":2,"
                + "\"customBaseUrl\":\"https://mirror.example.com/\","
                + "\"preferDubbed\":false,"
                + "\"prefer4k\":false,"
                + "\"preferredServer\":\"pro\","
                + "\"audioBoostDb\":6,"
                + "\"history\":["
                + "{\"postId\":\"1\",\"seriesUrl\":\"https://yanhh3d.ee/show-a\",\"title\":\"Show A Older\",\"epSlug\":\"tap-2\",\"epTitle\":\"Tập 2\",\"updatedAt\":2000,\"positionMs\":50000,\"durationMs\":1200000},"
                + "{\"postId\":\"2\",\"seriesUrl\":\"https://yanhh3d.ee/show-b\",\"title\":\"Show B Newest\",\"epSlug\":\"tap-1\",\"epTitle\":\"Tập 1\",\"updatedAt\":9000,\"positionMs\":10000,\"durationMs\":1200000}"
                + "],"
                + "\"recentSearches\":[\"a\",\"Backup One\",\"local query\",\"Backup Two\"],"
                + "\"watchedEpisodes\":" + watchedSb + ","
                + "\"introSkips\":" + introSb
                + "}";

        // Inject blank keys that must be ignored during import
        org.json.JSONObject withBlanks = new org.json.JSONObject(backupJson);
        withBlanks.getJSONObject("watchedEpisodes").put("   ", new org.json.JSONArray("[\"tap-1\"]"));
        withBlanks.getJSONObject("introSkips").put("", 90);

        // Must reflect imported preferences IMMEDIATELY without calling flushPendingWrites()
        int count = local.importBackupJson(withBlanks.toString());
        assertEquals(1, count);
        assertEquals("https://mirror.example.com", local.getCustomBaseUrl());
        assertFalse(local.isPreferDubbed());
        assertFalse(local.isPrefer4k());
        assertEquals("pro", local.getPreferredServerType());
        assertEquals(6, local.getAudioBoostDb());
        local.flushPendingWrites();

        // Newer local entry for show-a must NOT be overwritten by older backup entry, and show-b sorts first
        assertEquals("https://yanhh3d.ee/show-b", local.getHistory().get(0).seriesUrl);
        assertEquals("tap-5", local.findHistoryForSeries("https://yanhh3d.ee/show-a").epSlug);

        // Recent searches restored, min length 2, case-insensitive dedup
        assertEquals(3, local.getRecentSearches().size());
        assertEquals("Backup One", local.getRecentSearches().get(0));
        assertEquals("local query", local.getRecentSearches().get(1));
        assertEquals("Backup Two", local.getRecentSearches().get(2));

        // Enforces MAX_WATCHED_SERIES cap on persisted watchedEpisodes and introSkips maps, excluding blank keys
        org.json.JSONObject savedWatched = new org.json.JSONObject(localPrefs.getString("watched_episodes_v2", "{}"));
        org.json.JSONObject savedIntros = new org.json.JSONObject(localPrefs.getString("intro_skip_seconds_v2", "{}"));
        assertEquals(WatchStore.MAX_WATCHED_SERIES, savedWatched.length());
        assertEquals(WatchStore.MAX_WATCHED_SERIES, savedIntros.length());
        assertFalse(savedWatched.has("   "));
        assertFalse(savedIntros.has(""));
    }

    @Test
    public void backupAtomicWrite_handlesCreateOverwriteFallbackRollbackAndBoundedRead() throws Exception {
        java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("yanhh3d-backup-test");
        try {
            java.io.File target = tempDir.resolve("yanhh3d_backup.json").toFile();
            java.io.File tmp = tempDir.resolve("yanhh3d_backup.json.tmp").toFile();
            java.io.File bak = tempDir.resolve("yanhh3d_backup.json.bak").toFile();

            // 1. Export snapshot counts match real serialized state
            WatchStore store = new WatchStore(new InMemoryPrefs());
            store.saveHistory(new WatchHistoryItem(
                    "1", "https://yanhh3d.ee/s1", "Tiên Nghịch", "", "tap-1", "Tập 1",
                    "https://yanhh3d.ee/s1/tap-1", "vip4ktm_v2", 1000L));
            store.toggleFavorite(new MovieItem("Tiên Nghịch", "https://yanhh3d.ee/s1", "", "4K", "", 0));
            WatchStore.BackupSnapshot snap = store.exportBackupSnapshot();
            assertEquals(1, snap.historyCount);
            assertEquals(1, snap.favoriteCount);
            assertNotEquals("{}", snap.json.trim());
            store.flushPendingWrites();

            // 2. Fresh create + UTF-8 Vietnamese round-trip
            WatchStore.writeBackupFileAtomically(target, snap.json);
            assertTrue(target.exists());
            assertFalse(tmp.exists());
            assertFalse(bak.exists());
            String readBack = WatchStore.readBackupFileBounded(target, WatchStore.MAX_BACKUP_BYTES);
            assertEquals(snap.json, readBack);
            assertTrue(readBack.contains("Tiên Nghịch"));

            // 3. Forced .bak fallback succeeds and cleans up .bak & .tmp
            String updatedJson = "{\"version\":2,\"note\":\"updated\"}";
            java.util.concurrent.atomic.AtomicBoolean firstTmpToTarget = new java.util.concurrent.atomic.AtomicBoolean(true);
            WatchStore.writeBackupFileAtomically(target, updatedJson, (src, dst) -> {
                if (firstTmpToTarget.get() && src.getName().endsWith(".tmp") && dst.equals(target)) {
                    firstTmpToTarget.set(false);
                    return false; // simulate filesystem refusing atomic overwrite
                }
                return src.renameTo(dst);
            });
            assertEquals(updatedJson, WatchStore.readBackupFileBounded(target, WatchStore.MAX_BACKUP_BYTES));
            assertFalse(tmp.exists());
            assertFalse(bak.exists());

            // 4. Rollback restores original backup file when .tmp -> target fails after .target -> .bak
            java.util.concurrent.atomic.AtomicBoolean threw = new java.util.concurrent.atomic.AtomicBoolean(false);
            try {
                WatchStore.writeBackupFileAtomically(target, "{\"version\":2,\"note\":\"broken\"}", (src, dst) -> {
                    if (src.getName().endsWith(".tmp") && dst.equals(target)) {
                        return false;
                    }
                    return src.renameTo(dst);
                });
            } catch (java.io.IOException expected) {
                threw.set(true);
            }
            assertTrue("Expected IOException when replace fails", threw.get());
            assertEquals(updatedJson, WatchStore.readBackupFileBounded(target, WatchStore.MAX_BACKUP_BYTES));
            assertFalse(tmp.exists());
            assertFalse(bak.exists());

            // 5. Cleanup of .tmp when target -> .bak rename fails
            threw.set(false);
            try {
                WatchStore.writeBackupFileAtomically(target, "{\"version\":2,\"note\":\"nope\"}", (src, dst) -> false);
            } catch (java.io.IOException expected) {
                threw.set(true);
            }
            assertTrue(threw.get());
            assertEquals(updatedJson, WatchStore.readBackupFileBounded(target, WatchStore.MAX_BACKUP_BYTES));
            assertFalse(tmp.exists());

            // 6. Reject blank / "{}" / null target
            try {
                WatchStore.writeBackupFileAtomically(target, "{}");
                fail("Expected IllegalArgumentException for empty object");
            } catch (IllegalArgumentException ignored) {
            }
            try {
                WatchStore.writeBackupFileAtomically(target, "   ");
                fail("Expected IllegalArgumentException for blank json");
            } catch (IllegalArgumentException ignored) {
            }
            try {
                WatchStore.writeBackupFileAtomically(null, updatedJson);
                fail("Expected IllegalArgumentException for null target");
            } catch (IllegalArgumentException ignored) {
            }

            // 7. readBackupFileBounded enforces missing, empty, exact-limit, and over-limit checks
            java.io.File missing = tempDir.resolve("missing.json").toFile();
            try {
                WatchStore.readBackupFileBounded(missing, 1024);
                fail("Expected IOException for missing file");
            } catch (java.io.IOException ignored) {
            }
            java.io.File emptyFile = tempDir.resolve("empty.json").toFile();
            assertTrue(emptyFile.createNewFile());
            try {
                WatchStore.readBackupFileBounded(emptyFile, 1024);
                fail("Expected IOException for empty file");
            } catch (java.io.IOException ignored) {
            }
            int exactLen = updatedJson.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            assertEquals(updatedJson, WatchStore.readBackupFileBounded(target, exactLen));
            try {
                WatchStore.readBackupFileBounded(target, exactLen - 1);
                fail("Expected IOException for oversized file");
            } catch (java.io.IOException ignored) {
            }
            try {
                WatchStore.readBackupFileBounded(tempDir.toFile(), 1024);
                fail("Expected IOException for directory");
            } catch (java.io.IOException ignored) {
            }

            // 8. Rollback failure error message preserves .bak filename
            java.io.File rbTarget = tempDir.resolve("rb.json").toFile();
            java.io.File rbBak = tempDir.resolve("rb.json.bak").toFile();
            WatchStore.writeBackupFileAtomically(rbTarget, updatedJson);
            try {
                WatchStore.writeBackupFileAtomically(rbTarget, "{\"version\":2,\"note\":\"x\"}", (src, dst) -> {
                    if (dst.equals(rbTarget)) return false; // fail both .tmp->target AND .bak->target
                    return src.renameTo(dst);
                });
                fail("Expected IOException when rollback also fails");
            } catch (java.io.IOException e) {
                assertTrue("Expected message to mention .bak, got: " + e.getMessage(),
                        e.getMessage() != null && e.getMessage().contains("rb.json.bak"));
            }
            assertTrue(rbBak.exists());
            //noinspection ResultOfMethodCallIgnored
            rbBak.delete();

            // 9. Reject empty object & unknown-key JSON; normalize audioBoostDb & independent audio prefs
            WatchStore schemaStore = new WatchStore(new InMemoryPrefs());
            assertEquals(-1, schemaStore.importBackupJson("{}"));
            assertEquals(-1, schemaStore.importBackupJson("{\"unrelated\":123}"));
            assertEquals(0, schemaStore.importBackupJson("{\"preferDubbed\":false,\"preferredServer\":\"tiktik\",\"audioBoostDb\":999}"));
            assertFalse(schemaStore.isPreferDubbed());
            assertEquals("pro", schemaStore.getPreferredServerType());
            assertEquals(0, schemaStore.getAudioBoostDb());
        } finally {
            java.io.File[] children = tempDir.toFile().listFiles();
            if (children != null) {
                for (java.io.File c : children) {
                    //noinspection ResultOfMethodCallIgnored
                    c.delete();
                }
            }
            java.nio.file.Files.deleteIfExists(tempDir);
        }
    }

    @Test
    public void importBackup_isSerializedWithConcurrentSavesAndNeverClobbered() {
        InMemoryPrefs prefs = new InMemoryPrefs();
        WatchStore store = new WatchStore(prefs);
        for (int i = 0; i < 40; i++) {
            store.saveHistory(new WatchHistoryItem(
                    String.valueOf(i), "https://yanhh3d.ee/s-" + i, "Show " + i, "",
                    "tap-1", "Tập 1", "https://yanhh3d.ee/s-" + i + "/tap-1", "vip4ktm_v2", 1000L + i));
        }
        String backup = "{\"version\":2,\"history\":[{\"postId\":\"999\",\"seriesUrl\":\"https://yanhh3d.ee/restored\","
                + "\"title\":\"Restored Show\",\"epSlug\":\"tap-9\",\"epTitle\":\"Tập 9\",\"updatedAt\":999999}]}";
        assertEquals(1, store.importBackupJson(backup));
        store.flushPendingWrites();

        WatchStore reloaded = new WatchStore(prefs);
        assertNotNull("Imported entry must survive queued prior writes",
                reloaded.findHistoryForSeries("https://yanhh3d.ee/restored"));
    }

    @Test
    public void exportBackupJson_throwsIllegalStateExceptionOnPrefFailure() {
        // Match real Android SharedPreferencesImpl behavior, which throws ClassCastException on mismatched type
        SharedPreferences corruptPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) {
                if ("pref_dubbed".equals(k)) {
                    throw new ClassCastException("java.lang.String cannot be cast to java.lang.Boolean");
                }
                return delegate.getBoolean(k, d);
            }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public Editor edit() { return delegate.edit(); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        };
        WatchStore store = new WatchStore(corruptPrefs);
        try {
            store.exportBackupJson();
            fail("Expected IllegalStateException when preferences read fails");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getCause() instanceof ClassCastException);
        }

        // Also cover ensureHistoryLoaded() throwing ClassCastException on watch_history key
        java.util.concurrent.atomic.AtomicBoolean throwOnHistory = new java.util.concurrent.atomic.AtomicBoolean(true);
        SharedPreferences corruptHistoryPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) {
                if ("watch_history".equals(k) && throwOnHistory.get()) {
                    throw new ClassCastException("java.lang.Integer cannot be cast to java.lang.String");
                }
                return delegate.getString(k, d);
            }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public Editor edit() { return delegate.edit(); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        };
        WatchStore historyCorruptStore = new WatchStore(corruptHistoryPrefs);
        try {
            historyCorruptStore.exportBackupJson();
            fail("Expected IllegalStateException when watch_history read fails");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getCause() instanceof ClassCastException);
        }
        // Cache must NOT have been poisoned as empty list when prefs.getString threw
        throwOnHistory.set(false);
        historyCorruptStore.saveHistory(new WatchHistoryItem(
                "1", "https://yanhh3d.ee/recovered", "Recovered", "",
                "tap-1", "Tập 1", "https://yanhh3d.ee/recovered/tap-1", "vip4ktm_v2", 100L));
        historyCorruptStore.flushPendingWrites();
        assertTrue(historyCorruptStore.exportBackupJson().contains("Recovered"));
    }

    @Test
    public void importBackupJson_handlesCommitFailureExceptionTimeoutAndInterrupt() {
        final String backup = "{\"version\":2,\"history\":[{\"postId\":\"777\","
                + "\"seriesUrl\":\"https://yanhh3d.ee/tmp-import\",\"title\":\"Tmp Show\","
                + "\"epSlug\":\"tap-1\",\"epTitle\":\"Tập 1\",\"updatedAt\":5000}]}";

        // 1. commit() returns false -> returns -1 and rolls back RAM cache
        SharedPreferences falseCommitPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                final Editor real = delegate.edit();
                return new Editor() {
                    @Override public Editor putString(String k, String v) { real.putString(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { real.putStringSet(k, v); return this; }
                    @Override public Editor putInt(String k, int v) { real.putInt(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { real.putLong(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { real.putFloat(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { real.putBoolean(k, v); return this; }
                    @Override public Editor remove(String k) { real.remove(k); return this; }
                    @Override public Editor clear() { real.clear(); return this; }
                    @Override public void apply() { real.apply(); }
                    @Override public boolean commit() { return false; }
                };
            }
        };
        WatchStore falseStore = new WatchStore(falseCommitPrefs);
        assertEquals(-1, falseStore.importBackupJson(backup));
        assertNull("Unpersisted import must be rolled back from memory cache",
                falseStore.findHistoryForSeries("https://yanhh3d.ee/tmp-import"));

        // 2. commit() throws RuntimeException (ExecutionException) -> returns -1 and rolls back RAM cache
        SharedPreferences throwingPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                final Editor real = delegate.edit();
                return new Editor() {
                    @Override public Editor putString(String k, String v) { real.putString(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { real.putStringSet(k, v); return this; }
                    @Override public Editor putInt(String k, int v) { real.putInt(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { real.putLong(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { real.putFloat(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { real.putBoolean(k, v); return this; }
                    @Override public Editor remove(String k) { real.remove(k); return this; }
                    @Override public Editor clear() { real.clear(); return this; }
                    @Override public void apply() { real.apply(); }
                    @Override public boolean commit() { throw new RuntimeException("disk I/O error"); }
                };
            }
        };
        WatchStore throwStore = new WatchStore(throwingPrefs);
        assertEquals(-1, throwStore.importBackupJson(backup));
        assertNull("Failed commit import must be rolled back from memory cache",
                throwStore.findHistoryForSeries("https://yanhh3d.ee/tmp-import"));

        // 3. commit() times out -> returns -1 cleanly (and releases latch afterwards so IO_EXECUTOR stays healthy)
        java.util.concurrent.CountDownLatch unblockCommit = new java.util.concurrent.CountDownLatch(1);
        SharedPreferences slowPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                final Editor real = delegate.edit();
                return new Editor() {
                    @Override public Editor putString(String k, String v) { real.putString(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { real.putStringSet(k, v); return this; }
                    @Override public Editor putInt(String k, int v) { real.putInt(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { real.putLong(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { real.putFloat(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { real.putBoolean(k, v); return this; }
                    @Override public Editor remove(String k) { real.remove(k); return this; }
                    @Override public Editor clear() { real.clear(); return this; }
                    @Override public void apply() { real.apply(); }
                    @Override public boolean commit() {
                        try {
                            unblockCommit.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        return real.commit();
                    }
                };
            }
        };
        WatchStore slowStore = new WatchStore(slowPrefs);
        try {
            assertEquals(-1, slowStore.importBackupJson(backup, 50L));
        } finally {
            unblockCommit.countDown();
            slowStore.flushPendingWrites();
        }

        // 4. Interrupted while awaiting commitFuture.get -> returns -1 and restores interrupt status
        java.util.concurrent.CountDownLatch unblockInterruptCommit = new java.util.concurrent.CountDownLatch(1);
        SharedPreferences blockingInterruptPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                final Editor real = delegate.edit();
                return new Editor() {
                    @Override public Editor putString(String k, String v) { real.putString(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { real.putStringSet(k, v); return this; }
                    @Override public Editor putInt(String k, int v) { real.putInt(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { real.putLong(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { real.putFloat(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { real.putBoolean(k, v); return this; }
                    @Override public Editor remove(String k) { real.remove(k); return this; }
                    @Override public Editor clear() { real.clear(); return this; }
                    @Override public void apply() { real.apply(); }
                    @Override public boolean commit() {
                        try {
                            unblockInterruptCommit.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        return real.commit();
                    }
                };
            }
        };
        WatchStore interruptStore = new WatchStore(blockingInterruptPrefs);
        try {
            Thread.currentThread().interrupt();
            assertEquals(-1, interruptStore.importBackupJson(backup));
            assertTrue("Expected interrupt flag to be restored", Thread.currentThread().isInterrupted());
        } finally {
            // Clear interrupt flag and release latch so JUnit runner and IO_EXECUTOR stay clean
            Thread.interrupted();
            unblockInterruptCommit.countDown();
            interruptStore.flushPendingWrites();
        }

        // 5. importBackupDetailed returns typed statuses and rolls back when prefs.edit() throws after cache mutation
        assertEquals(WatchStore.ImportStatus.INVALID_FORMAT, falseStore.importBackupDetailed("not-json").status);
        assertEquals(WatchStore.ImportStatus.IO_FAILURE, falseStore.importBackupDetailed(backup).status);
        assertEquals(WatchStore.ImportStatus.IO_FAILURE, throwStore.importBackupDetailed(backup).status);

        java.util.concurrent.atomic.AtomicBoolean failEdit = new java.util.concurrent.atomic.AtomicBoolean(false);
        SharedPreferences editThrowPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                if (failEdit.get()) {
                    throw new RuntimeException("edit failed");
                }
                return delegate.edit();
            }
        };
        WatchStore editThrowStore = new WatchStore(editThrowPrefs);
        failEdit.set(true);
        assertEquals(WatchStore.ImportStatus.IO_FAILURE, editThrowStore.importBackupDetailed(backup).status);
        assertNull("RAM cache must roll back if prefs.edit() throws after cache mutation",
                editThrowStore.findHistoryForSeries("https://yanhh3d.ee/tmp-import"));

        // 6. Queued commit cancelled on TIMEOUT never executes and rolls back RAM cache immediately
        java.util.concurrent.atomic.AtomicBoolean blockNextApply = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.concurrent.CountDownLatch executorBlocked = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseExecutor = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean importCommitRan = new java.util.concurrent.atomic.AtomicBoolean(false);
        SharedPreferences queuedPrefs = new SharedPreferences() {
            final InMemoryPrefs delegate = new InMemoryPrefs();
            @Override public Map<String, ?> getAll() { return delegate.getAll(); }
            @Override public String getString(String k, String d) { return delegate.getString(k, d); }
            @Override public Set<String> getStringSet(String k, Set<String> d) { return delegate.getStringSet(k, d); }
            @Override public int getInt(String k, int d) { return delegate.getInt(k, d); }
            @Override public long getLong(String k, long d) { return delegate.getLong(k, d); }
            @Override public float getFloat(String k, float d) { return delegate.getFloat(k, d); }
            @Override public boolean getBoolean(String k, boolean d) { return delegate.getBoolean(k, d); }
            @Override public boolean contains(String k) { return delegate.contains(k); }
            @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
            @Override public Editor edit() {
                final Editor real = delegate.edit();
                return new Editor() {
                    @Override public Editor putString(String k, String v) { real.putString(k, v); return this; }
                    @Override public Editor putStringSet(String k, Set<String> v) { real.putStringSet(k, v); return this; }
                    @Override public Editor putInt(String k, int v) { real.putInt(k, v); return this; }
                    @Override public Editor putLong(String k, long v) { real.putLong(k, v); return this; }
                    @Override public Editor putFloat(String k, float v) { real.putFloat(k, v); return this; }
                    @Override public Editor putBoolean(String k, boolean v) { real.putBoolean(k, v); return this; }
                    @Override public Editor remove(String k) { real.remove(k); return this; }
                    @Override public Editor clear() { real.clear(); return this; }
                    @Override public void apply() {
                        if (blockNextApply.compareAndSet(true, false)) {
                            executorBlocked.countDown();
                            try {
                                releaseExecutor.await(5, java.util.concurrent.TimeUnit.SECONDS);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        real.apply();
                    }
                    @Override public boolean commit() {
                        importCommitRan.set(true);
                        return real.commit();
                    }
                };
            }
        };
        WatchStore queuedStore = new WatchStore(queuedPrefs);
        blockNextApply.set(true);
        try {
            queuedStore.addRecentSearch("Hold Executor");
            assertTrue(executorBlocked.await(2, java.util.concurrent.TimeUnit.SECONDS));
            WatchStore.ImportResult timeoutRes = queuedStore.importBackupDetailed(backup, 50L);
            assertEquals(WatchStore.ImportStatus.TIMEOUT, timeoutRes.status);
            assertNull("Cancelled queued import must roll back RAM cache",
                    queuedStore.findHistoryForSeries("https://yanhh3d.ee/tmp-import"));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            fail("Test interrupted unexpectedly");
        } finally {
            releaseExecutor.countDown();
            queuedStore.flushPendingWrites();
        }
        assertFalse("Cancelled queued import commit must never execute later", importCommitRan.get());
        assertNull("Uncommitted import must not appear on disk",
                new WatchStore(queuedPrefs).findHistoryForSeries("https://yanhh3d.ee/tmp-import"));
    }
}
