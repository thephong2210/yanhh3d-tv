package com.yanhh3d.tv.model;

import java.io.Serializable;

public class EpisodeItem implements Serializable {
    public final String postId;
    public final String slug;
    public final String title;
    public final String url;
    public final int number;

    public EpisodeItem(String postId, String slug, String title, String url, int number) {
        this.postId = postId == null ? "" : postId;
        this.slug = slug == null ? "" : slug;
        this.title = title == null ? "" : title;
        this.url = url == null ? "" : url;
        this.number = number;
    }
}
