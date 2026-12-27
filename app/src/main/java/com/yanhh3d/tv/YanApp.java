package com.yanhh3d.tv;

import android.app.Application;

import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

public class YanApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        UiUtils.refreshReducedMotion(this);
        WatchStore store = WatchStore.getInstance(this);
        String customBase = store.getCustomBaseUrl();
        if (!customBase.isEmpty()) {
            YanParser.setBaseUrl(customBase);
        }
        YanRepository.init(this);
        ImageLoader.init(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_COMPLETE) {
            ImageLoader.clearMemoryCache();
            YanRepository.trimMemoryCache();
        } else if (level >= TRIM_MEMORY_RUNNING_MODERATE || level == TRIM_MEMORY_UI_HIDDEN) {
            ImageLoader.trimToHalf();
            YanRepository.trimHtmlMemoryCacheOnly();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clearMemoryCache();
        YanRepository.trimMemoryCache();
    }
}
