package com.yanhh3d.tv.model;

public class WatchHistoryItem {
    public final String postId;
    public final String seriesUrl;
    public final String title;
    public final String posterUrl;
    public final String epSlug;
    public final String epTitle;
    public final String epUrl;
    public final String serverType;
    public final long updatedAt;
    public final long positionMs;
    public final long durationMs;

    public WatchHistoryItem(
            String postId,
            String seriesUrl,
            String title,
            String posterUrl,
            String epSlug,
            String epTitle,
            String epUrl,
            String serverType,
            long updatedAt) {
        this(postId, seriesUrl, title, posterUrl, epSlug, epTitle, epUrl, serverType, updatedAt, 0L, 0L);
    }

    public WatchHistoryItem(
            String postId,
            String seriesUrl,
            String title,
            String posterUrl,
            String epSlug,
            String epTitle,
            String epUrl,
            String serverType,
            long updatedAt,
            long positionMs,
            long durationMs) {
        this.postId = postId == null ? "" : postId;
        this.seriesUrl = seriesUrl == null ? "" : seriesUrl;
        this.title = title == null ? "" : title;
        this.posterUrl = posterUrl == null ? "" : posterUrl;
        this.epSlug = epSlug == null ? "" : epSlug;
        this.epTitle = epTitle == null ? "" : epTitle;
        this.epUrl = epUrl == null ? "" : epUrl;
        this.serverType = serverType == null ? "" : serverType;
        this.updatedAt = updatedAt;
        this.positionMs = Math.max(0L, positionMs);
        this.durationMs = Math.max(0L, durationMs);
    }

    public boolean isCompleted() {
        return durationMs > 30_000L && positionMs >= (durationMs * 92L) / 100L;
    }

    public boolean hasResumablePosition() {
        return positionMs >= 10_000L
                && !isCompleted()
                && (durationMs <= 0L || positionMs < durationMs - 8_000L);
    }

    public int getProgressPermille() {
        if (durationMs <= 0L || positionMs <= 0L) {
            return 0;
        }
        if (isCompleted()) {
            return 1000;
        }
        return (int) Math.max(1L, Math.min(999L, (positionMs * 1000L) / durationMs));
    }
}
