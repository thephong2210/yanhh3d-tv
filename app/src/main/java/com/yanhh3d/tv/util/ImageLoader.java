package com.yanhh3d.tv.util;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;

import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.CacheControl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class ImageLoader {

    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int LOW_RAM_CAP_BYTES = 6 * 1024 * 1024;
    private static final int CONSTRAINED_CAP_BYTES = 8 * 1024 * 1024;
    private static final int NORMAL_CAP_BYTES = 12 * 1024 * 1024;
    private static final int MIN_CACHE_BYTES = 2 * 1024 * 1024;

    private static volatile ImageLoader instance;
    private static volatile boolean diskCacheInitialized = false;
    private static volatile int configuredMaxCacheBytes = 0;

    private final LruCache<String, Bitmap> memoryCache;
    private final ExecutorService executor;
    private final Handler mainHandler;
    private final Map<String, List<WeakReference<ImageView>>> inFlight = new HashMap<>();
    private volatile int maxCacheBytes;

    private ImageLoader() {
        int budgetBytes = configuredMaxCacheBytes > 0
                ? configuredMaxCacheBytes
                : computeMaxCacheBytes(Runtime.getRuntime().maxMemory(), 0, false);
        this.maxCacheBytes = budgetBytes;
        int maxKb = Math.max(512, budgetBytes / 1024);
        this.memoryCache = new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
        this.executor = Executors.newFixedThreadPool(3);
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static int computeMaxCacheBytes(long maxHeapBytes, int memoryClassMb, boolean isLowRamDevice) {
        long safeHeap = maxHeapBytes > 0 ? maxHeapBytes : (128L * 1024L * 1024L);
        boolean constrained = isLowRamDevice
                || (memoryClassMb > 0 && memoryClassMb <= 192)
                || safeHeap <= 192L * 1024L * 1024L;

        long capBytes;
        if (isLowRamDevice || (memoryClassMb > 0 && memoryClassMb <= 128)) {
            capBytes = LOW_RAM_CAP_BYTES;
        } else if (constrained) {
            capBytes = CONSTRAINED_CAP_BYTES;
        } else {
            capBytes = NORMAL_CAP_BYTES;
        }

        long proportional = safeHeap / 10L;
        long result = Math.min(capBytes, Math.max((long) MIN_CACHE_BYTES, proportional));
        if (safeHeap < MIN_CACHE_BYTES) {
            result = Math.max(512L * 1024L, safeHeap / 2L);
        }
        return (int) Math.min(Integer.MAX_VALUE, result);
    }

    public static synchronized void init(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        YanRepository.init(appCtx);
        diskCacheInitialized = true;

        int memoryClassMb = 0;
        boolean lowRam = false;
        Object svc = appCtx.getSystemService(Context.ACTIVITY_SERVICE);
        if (svc instanceof ActivityManager) {
            ActivityManager am = (ActivityManager) svc;
            memoryClassMb = am.getMemoryClass();
            lowRam = am.isLowRamDevice();
        }
        int budgetBytes = computeMaxCacheBytes(Runtime.getRuntime().maxMemory(), memoryClassMb, lowRam);
        configuredMaxCacheBytes = budgetBytes;
        if (instance != null) {
            instance.maxCacheBytes = budgetBytes;
            instance.memoryCache.resize(Math.max(512, budgetBytes / 1024));
        }
    }

    public static synchronized ImageLoader getInstance() {
        if (instance == null) {
            instance = new ImageLoader();
        }
        return instance;
    }

    public int getMaxCacheBytes() {
        return maxCacheBytes;
    }

    public static void clearMemoryCache() {
        ImageLoader loader = instance;
        if (loader != null) {
            loader.memoryCache.evictAll();
        }
    }

    public static void trimToSize(int maxBytes) {
        ImageLoader loader = instance;
        if (loader != null) {
            int safeKb = maxBytes <= 0 ? 0 : (maxBytes / 1024);
            loader.memoryCache.trimToSize(safeKb);
        }
    }

    public void load(ImageView target, String url) {
        if (target == null) {
            return;
        }
        if (!diskCacheInitialized && target.getContext() != null) {
            init(target.getContext());
        }
        target.setTag(R.id.tag_image_url, url);
        target.animate().cancel();
        if (url == null || url.isEmpty()) {
            target.setAlpha(1f);
            target.setImageDrawable(null);
            return;
        }
        Bitmap cached = memoryCache.get(url);
        if (cached != null && !cached.isRecycled()) {
            target.setAlpha(1f);
            target.setImageBitmap(cached);
            return;
        }
        target.setImageDrawable(null);

        boolean shouldFetch;
        synchronized (inFlight) {
            List<WeakReference<ImageView>> waiters = inFlight.get(url);
            if (waiters != null) {
                waiters.add(new WeakReference<>(target));
                shouldFetch = false;
            } else {
                List<WeakReference<ImageView>> list = new ArrayList<>(2);
                list.add(new WeakReference<>(target));
                inFlight.put(url, list);
                shouldFetch = true;
            }
        }
        if (!shouldFetch) {
            return;
        }

        executor.execute(() -> {
            Bitmap bmp = fetchBitmap(url);
            if (bmp != null) {
                memoryCache.put(url, bmp);
            }
            List<WeakReference<ImageView>> waiters;
            synchronized (inFlight) {
                waiters = inFlight.remove(url);
            }
            if (bmp == null || waiters == null || waiters.isEmpty()) {
                return;
            }
            mainHandler.post(() -> {
                for (WeakReference<ImageView> ref : waiters) {
                    ImageView iv = ref.get();
                    if (iv == null) continue;
                    Object tag = iv.getTag(R.id.tag_image_url);
                    if (!url.equals(tag)) continue;
                    iv.setImageBitmap(bmp);
                    if (UiUtils.isReducedMotion(iv.getContext())) {
                        iv.setAlpha(1f);
                    } else {
                        iv.setAlpha(0f);
                        iv.animate().alpha(1f).setDuration(160L).start();
                    }
                }
            });
        });
    }

    private Bitmap fetchBitmap(String url) {
        OkHttpClient client = YanRepository.getInstance().getHttpClient();
        Request req = new Request.Builder()
                .url(url)
                .header("User-Agent", YanRepository.USER_AGENT)
                .header("Referer", YanParser.BASE_URL + "/")
                .build();
        Bitmap bmp = executeDecode(client, req);
        if (bmp != null) {
            return bmp;
        }
        Request cacheFallback = new Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_CACHE)
                .header("User-Agent", YanRepository.USER_AGENT)
                .header("Referer", YanParser.BASE_URL + "/")
                .build();
        return executeDecode(client, cacheFallback);
    }

    private Bitmap executeDecode(OkHttpClient client, Request req) {
        try (Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                return null;
            }
            ResponseBody body = resp.body();
            if (body == null) {
                return null;
            }
            long len = body.contentLength();
            if (len > MAX_IMAGE_BYTES) {
                return null;
            }
            byte[] bytes = body.bytes();
            if (bytes.length == 0 || bytes.length > MAX_IMAGE_BYTES) {
                return null;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }

            int sampleSize = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sampleSize > 512) {
                sampleSize *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        } catch (OutOfMemoryError oom) {
            memoryCache.evictAll();
            return null;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }
}
