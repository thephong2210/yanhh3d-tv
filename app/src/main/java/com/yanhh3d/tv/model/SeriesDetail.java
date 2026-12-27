package com.yanhh3d.tv.model;

import java.util.Collections;
import java.util.List;

public class SeriesDetail {
    public final String postId;
    public final String url;
    public final String title;
    public final String originalTitle;
    public final String posterUrl;
    public final String status;
    public final String duration;
    public final String schedule;
    public final String description;
    public final List<String> genres;
    public final List<EpisodeItem> episodes;
    public final List<ServerOption> servers;
    public final List<MovieItem> relatedMovies;

    public SeriesDetail(
            String postId,
            String url,
            String title,
            String originalTitle,
            String posterUrl,
            String status,
            String duration,
            String schedule,
            String description,
            List<String> genres,
            List<EpisodeItem> episodes,
            List<ServerOption> servers) {
        this(postId, url, title, originalTitle, posterUrl, status, duration, schedule, description,
                genres, episodes, servers, Collections.emptyList());
    }

    public SeriesDetail(
            String postId,
            String url,
            String title,
            String originalTitle,
            String posterUrl,
            String status,
            String duration,
            String schedule,
            String description,
            List<String> genres,
            List<EpisodeItem> episodes,
            List<ServerOption> servers,
            List<MovieItem> relatedMovies) {
        this.postId = postId == null ? "" : postId;
        this.url = url == null ? "" : url;
        this.title = title == null ? "" : title;
        this.originalTitle = originalTitle == null ? "" : originalTitle;
        this.posterUrl = posterUrl == null ? "" : posterUrl;
        this.status = status == null ? "" : status;
        this.duration = duration == null ? "" : duration;
        this.schedule = schedule == null ? "" : schedule;
        this.description = description == null ? "" : description;
        this.genres = genres == null ? Collections.emptyList() : genres;
        this.episodes = episodes == null ? Collections.emptyList() : episodes;
        this.servers = servers == null ? Collections.emptyList() : servers;
        this.relatedMovies = relatedMovies == null ? Collections.emptyList() : relatedMovies;
    }
}
