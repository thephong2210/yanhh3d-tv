package com.yanhh3d.tv.model;

import java.io.Serializable;

public class MovieItem implements Serializable {
    public final String title;
    public final String url;
    public final String posterUrl;
    public final String badge;
    public final String subBadge;
    public final int rank;
    public final int progressPermille;
    public final String metaText;

    public MovieItem(String title, String url, String posterUrl, String badge, String subBadge, int rank) {
        this(title, url, posterUrl, badge, subBadge, rank, 0, "");
    }

    public MovieItem(
            String title,
            String url,
            String posterUrl,
            String badge,
            String subBadge,
            int rank,
            int progressPermille,
            String metaText) {
        this.title = title == null ? "" : title;
        this.url = url == null ? "" : url;
        this.posterUrl = posterUrl == null ? "" : posterUrl;
        this.badge = badge == null ? "" : badge;
        this.subBadge = subBadge == null ? "" : subBadge;
        this.rank = rank;
        this.progressPermille = Math.max(0, Math.min(1000, progressPermille));
        this.metaText = metaText == null ? "" : metaText;
    }
}
