package com.yanhh3d.tv;

import android.app.Application;

import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.util.ImageLoader;

public class YanApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        YanRepository.init(this);
        ImageLoader.init(this);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_MODERATE || level == TRIM_MEMORY_UI_HIDDEN) {
            ImageLoader.clearMemoryCache();
            YanRepository.trimMemoryCache();
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        ImageLoader.clearMemoryCache();
        YanRepository.trimMemoryCache();
    }
}
