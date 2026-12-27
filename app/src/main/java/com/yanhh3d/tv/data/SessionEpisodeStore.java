package com.yanhh3d.tv.data;

import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.ServerOption;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory handoff store for large episode/server lists between DetailActivity and PlayerActivity,
 * avoiding Android's 1 MB Binder TransactionTooLargeException on 500–2000 episode Donghua series.
 */
public final class SessionEpisodeStore {

    public static final int MAX_SESSIONS = 4;
    public static final int SAFE_INTENT_EPISODE_LIMIT = 100;

    public static final class SessionData {
        public final List<EpisodeItem> episodes;
        public final List<ServerOption> servers;

        SessionData(List<EpisodeItem> episodes, List<ServerOption> servers) {
            this.episodes = episodes == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(episodes));
            this.servers = servers == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(servers));
        }
    }

    private static final AtomicLong SEQ = new AtomicLong(1L);
    private static final Map<String, SessionData> STORE = Collections.synchronizedMap(
            new LinkedHashMap<String, SessionData>(MAX_SESSIONS, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, SessionData> eldest) {
                    return size() > MAX_SESSIONS;
                }
            });

    private SessionEpisodeStore() {}

    public static String put(List<EpisodeItem> episodes, List<ServerOption> servers) {
        String token = "ep_sess_" + SEQ.getAndIncrement();
        STORE.put(token, new SessionData(episodes, servers));
        return token;
    }

    public static SessionData get(String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        return STORE.get(token);
    }

    public static void clearForTest() {
        STORE.clear();
    }
}
