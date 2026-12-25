package com.yanhh3d.tv.model;

import java.util.Collections;
import java.util.List;

public class HomeData {
    public final List<MovieItem> heroItems;
    public final List<MovieItem> updatedItems;
    public final List<MovieItem> scheduleItems;
    public final List<MovieItem> topItems;

    public HomeData(
            List<MovieItem> heroItems,
            List<MovieItem> updatedItems,
            List<MovieItem> scheduleItems,
            List<MovieItem> topItems) {
        this.heroItems = heroItems == null ? Collections.emptyList() : heroItems;
        this.updatedItems = updatedItems == null ? Collections.emptyList() : updatedItems;
        this.scheduleItems = scheduleItems == null ? Collections.emptyList() : scheduleItems;
        this.topItems = topItems == null ? Collections.emptyList() : topItems;
    }
}
