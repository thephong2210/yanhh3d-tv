package com.yanhh3d.tv.data;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks recent server success latency and failure bursts with time decay so
 * dead or overloaded video servers are deprioritized across episode switches.
 */
public class ServerHealthTracker {

    public static final long COOLDOWN_MS = 10L * 60L * 1000L; // 10 minutes
    public static final int FAILURE_PENALTY_EACH = 120;
    public static final int COOLDOWN_PENALTY = 600;
    public static final int FAST_LATENCY_BONUS = 25;

    static final class Stat {
        int consecutiveFailures;
        long lastFailureAtMs;
        long lastSuccessAtMs;
        long emaLatencyMs = -1L;
    }

    private final ConcurrentHashMap<String, Stat> stats = new ConcurrentHashMap<>();

    public void recordSuccess(String serverType, long latencyMs) {
        if (serverType == null || serverType.isEmpty()) {
            return;
        }
        Stat s = stats.computeIfAbsent(serverType, k -> new Stat());
        synchronized (s) {
            s.consecutiveFailures = 0;
            s.lastSuccessAtMs = nowMs();
            long clamped = Math.max(1L, latencyMs);
            s.emaLatencyMs = s.emaLatencyMs < 0L
                    ? clamped
                    : Math.round(s.emaLatencyMs * 0.6 + clamped * 0.4);
        }
    }

    public void recordFailure(String serverType) {
        recordFailureAt(serverType, nowMs());
    }

    void recordFailureAt(String serverType, long timestampMs) {
        if (serverType == null || serverType.isEmpty()) {
            return;
        }
        Stat s = stats.computeIfAbsent(serverType, k -> new Stat());
        synchronized (s) {
            if (s.lastFailureAtMs > 0L && (timestampMs - s.lastFailureAtMs) > COOLDOWN_MS) {
                s.consecutiveFailures = 0;
            }
            s.consecutiveFailures++;
            s.lastFailureAtMs = timestampMs;
        }
    }

    public boolean isCoolingDown(String serverType) {
        return isCoolingDownAt(serverType, nowMs());
    }

    boolean isCoolingDownAt(String serverType, long timestampMs) {
        if (serverType == null || serverType.isEmpty()) {
            return false;
        }
        Stat s = stats.get(serverType);
        if (s == null) {
            return false;
        }
        synchronized (s) {
            return s.consecutiveFailures >= 2
                    && (timestampMs - s.lastFailureAtMs) < COOLDOWN_MS;
        }
    }

    /**
     * Returns a score adjustment (negative when failing/slow, positive when proven fast).
     */
    public int scoreAdjustment(String serverType) {
        return scoreAdjustmentAt(serverType, nowMs());
    }

    int scoreAdjustmentAt(String serverType, long timestampMs) {
        if (serverType == null || serverType.isEmpty()) {
            return 0;
        }
        Stat s = stats.get(serverType);
        if (s == null) {
            return 0;
        }
        synchronized (s) {
            int adj = 0;
            long sinceFail = timestampMs - s.lastFailureAtMs;
            if (s.consecutiveFailures > 0 && sinceFail < COOLDOWN_MS) {
                adj -= Math.min(COOLDOWN_PENALTY, s.consecutiveFailures * FAILURE_PENALTY_EACH);
                if (s.consecutiveFailures >= 2) {
                    adj -= COOLDOWN_PENALTY;
                }
            } else if (s.emaLatencyMs > 0L) {
                if (s.emaLatencyMs <= 900L) {
                    adj += FAST_LATENCY_BONUS;
                } else if (s.emaLatencyMs >= 4000L) {
                    adj -= 40;
                }
            }
            return adj;
        }
    }

    public String formatSummary() {
        if (stats.isEmpty()) {
            return "Chưa có dữ liệu đo server trong phiên này.";
        }
        long now = nowMs();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Stat> e : stats.entrySet()) {
            Stat s = e.getValue();
            if (sb.length() > 0) sb.append('\n');
            synchronized (s) {
                if (s.consecutiveFailures >= 2 && (now - s.lastFailureAtMs) < COOLDOWN_MS) {
                    sb.append(String.format(Locale.US, "• %s: tạm tránh (%d lỗi liên tiếp)", e.getKey(), s.consecutiveFailures));
                } else if (s.emaLatencyMs > 0L) {
                    sb.append(String.format(Locale.US, "• %s: ~%d ms", e.getKey(), s.emaLatencyMs));
                } else {
                    sb.append(String.format(Locale.US, "• %s: %d lỗi gần đây", e.getKey(), s.consecutiveFailures));
                }
            }
        }
        return sb.toString();
    }

    public void reset() {
        stats.clear();
    }

    protected long nowMs() {
        return System.currentTimeMillis();
    }
}
