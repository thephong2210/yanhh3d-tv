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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import okhttp3.CacheControl;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class ImageLoader {

    public static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int DEFAULT_MAX_DIM_PX = 512;
    private static final int LOW_RAM_CAP_BYTES = 6 * 1024 * 1024;
    private static final int CONSTRAINED_CAP_BYTES = 8 * 1024 * 1024;
    private static final int NORMAL_CAP_BYTES = 12 * 1024 * 1024;
    private static final int MIN_CACHE_BYTES = 2 * 1024 * 1024;

    private static volatile ImageLoader instance;
    private static volatile boolean diskCacheInitialized = false;
    private static volatile int configuredMaxCacheBytes = 0;

    static final class CachedEntry<B> {
        final B bitmap;
        final int maxDimPx;
        final boolean fullResolution;

        CachedEntry(B bitmap, int maxDimPx, boolean fullResolution) {
            this.bitmap = bitmap;
            this.maxDimPx = maxDimPx;
            this.fullResolution = fullResolution;
        }
    }

    static final class DecodedAsset<B> {
        final B bitmap;
        final boolean fullResolution;

        DecodedAsset(B bitmap, boolean fullResolution) {
            this.bitmap = bitmap;
            this.fullResolution = fullResolution;
        }
    }

    interface CacheAdapter<B> {
        CachedEntry<B> get(String url);
        void put(String url, CachedEntry<B> entry);
        boolean isValid(B bitmap);
    }

    interface ViewTarget<V, B> {
        Object getTag(V view);
        void setTag(V view, Object tag);
        void prepareForRequest(V view);
        void clearImage(V view);
        void setImageImmediate(V view, B bitmap);
        void setImageDelivered(V view, B bitmap);
    }

    interface AssetFetcher<B> {
        DecodedAsset<B> fetch(String url, int maxDimPx);
    }

    interface MainDispatcher {
        void dispatch(Runnable action);
    }

    /**
     * Pure concurrency coordinator shared by {@link ImageLoader#load} and JVM unit tests.
     */
    static final class ImageRequestCoordinator<V, B> {
        private final CacheAdapter<B> cache;
        private final ViewTarget<V, B> viewTarget;
        private final ExecutorService executor;
        private final MainDispatcher dispatcher;
        private final AssetFetcher<B> fetcher;
        private final Map<String, List<WeakReference<V>>> inFlight = new HashMap<>();

        ImageRequestCoordinator(
                CacheAdapter<B> cache,
                ViewTarget<V, B> viewTarget,
                ExecutorService executor,
                MainDispatcher dispatcher,
                AssetFetcher<B> fetcher) {
            this.cache = cache;
            this.viewTarget = viewTarget;
            this.executor = executor;
            this.dispatcher = dispatcher;
            this.fetcher = fetcher;
        }

        void load(V target, String url, int maxDimPx) {
            if (target == null) {
                return;
            }
            Object prevTag = viewTarget.getTag(target);
            String cleanUrl = url == null ? "" : url.trim();
            viewTarget.prepareForRequest(target);
            if (cleanUrl.isEmpty() || !isValidImageUrl(cleanUrl)) {
                viewTarget.setTag(target, "");
                viewTarget.clearImage(target);
                return;
            }
            int effectiveMaxDim = Math.max(128, Math.min(960, maxDimPx));
            String fetchKey = cleanUrl + "@" + effectiveMaxDim;
            viewTarget.setTag(target, fetchKey);
            CachedEntry<B> cached = cache.get(cleanUrl);
            boolean hasUsableCached = cached != null && cache.isValid(cached.bitmap);
            if (hasUsableCached && shouldReuseCached(cached.maxDimPx, cached.fullResolution, effectiveMaxDim)) {
                viewTarget.setImageImmediate(target, cached.bitmap);
                return;
            }
            // Show smaller cached bitmap immediately as progressive placeholder while upgrading resolution
            if (hasUsableCached) {
                viewTarget.setImageImmediate(target, cached.bitmap);
            } else if (!matchesTaggedUrl(prevTag, cleanUrl)) {
                // Only clear bitmap when switching to a different URL (prevents flicker on rebind)
                viewTarget.clearImage(target);
            }

            boolean shouldFetch;
            synchronized (inFlight) {
                List<WeakReference<V>> waiters = inFlight.get(fetchKey);
                if (waiters != null) {
                    boolean alreadyWaiting = false;
                    for (WeakReference<V> ref : waiters) {
                        if (ref.get() == target) {
                            alreadyWaiting = true;
                            break;
                        }
                    }
                    if (!alreadyWaiting) {
                        waiters.add(new WeakReference<>(target));
                    }
                    shouldFetch = false;
                } else {
                    List<WeakReference<V>> list = new ArrayList<>(2);
                    list.add(new WeakReference<>(target));
                    inFlight.put(fetchKey, list);
                    shouldFetch = true;
                }
            }
            if (!shouldFetch) {
                return;
            }

            try {
                executor.execute(() -> {
                    B bmp = null;
                    List<WeakReference<V>> waiters = null;
                    try {
                        DecodedAsset<B> res = fetcher.fetch(cleanUrl, effectiveMaxDim);
                        bmp = res != null ? res.bitmap : null;
                        if (bmp != null && cache.isValid(bmp)) {
                            synchronized (cache) {
                                CachedEntry<B> existing = cache.get(cleanUrl);
                                boolean existingValid = existing != null && cache.isValid(existing.bitmap);
                                if (!existingValid || shouldReplaceCached(
                                        existing.maxDimPx, existing.fullResolution, effectiveMaxDim, res.fullResolution)) {
                                    cache.put(cleanUrl, new CachedEntry<>(bmp, effectiveMaxDim, res.fullResolution));
                                }
                            }
                        }
                    } finally {
                        synchronized (inFlight) {
                            waiters = inFlight.remove(fetchKey);
                        }
                    }
                    if (bmp == null || !cache.isValid(bmp) || waiters == null || waiters.isEmpty()) {
                        return;
                    }
                    final B finalBmp = bmp;
                    final List<WeakReference<V>> finalWaiters = waiters;
                    dispatcher.dispatch(() -> {
                        for (WeakReference<V> ref : finalWaiters) {
                            V view = ref.get();
                            if (view == null) continue;
                            Object tag = viewTarget.getTag(view);
                            if (!fetchKey.equals(tag)) continue;
                            viewTarget.setImageDelivered(view, finalBmp);
                        }
                    });
                });
            } catch (RejectedExecutionException rejected) {
                synchronized (inFlight) {
                    inFlight.remove(fetchKey);
                }
            }
        }

        void clearInFlight() {
            synchronized (inFlight) {
                inFlight.clear();
            }
        }

        int getInFlightCount() {
            synchronized (inFlight) {
                return inFlight.size();
            }
        }
    }

    private final LruCache<String, CachedEntry<Bitmap>> memoryCache;
    private final ExecutorService executor;
    private final Handler mainHandler;
    private final ImageRequestCoordinator<ImageView, Bitmap> coordinator;
    private volatile int maxCacheBytes;

    private ImageLoader() {
        int budgetBytes = configuredMaxCacheBytes > 0
                ? configuredMaxCacheBytes
                : computeMaxCacheBytes(Runtime.getRuntime().maxMemory(), 0, false);
        this.maxCacheBytes = budgetBytes;
        int maxKb = Math.max(512, budgetBytes / 1024);
        this.memoryCache = new LruCache<String, CachedEntry<Bitmap>>(maxKb) {
            @Override
            protected int sizeOf(String key, CachedEntry<Bitmap> value) {
                if (value == null || value.bitmap == null) {
                    return 1;
                }
                return Math.max(1, value.bitmap.getByteCount() / 1024);
            }
        };
        this.executor = Executors.newFixedThreadPool(3);
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.coordinator = new ImageRequestCoordinator<>(
                new CacheAdapter<Bitmap>() {
                    @Override
                    public CachedEntry<Bitmap> get(String url) {
                        return memoryCache.get(url);
                    }

                    @Override
                    public void put(String url, CachedEntry<Bitmap> entry) {
                        memoryCache.put(url, entry);
                    }

                    @Override
                    public boolean isValid(Bitmap bitmap) {
                        return bitmap != null && !bitmap.isRecycled();
                    }
                },
                new ViewTarget<ImageView, Bitmap>() {
                    @Override
                    public Object getTag(ImageView view) {
                        return view.getTag(R.id.tag_image_url);
                    }

                    @Override
                    public void setTag(ImageView view, Object tag) {
                        view.setTag(R.id.tag_image_url, tag);
                    }

                    @Override
                    public void prepareForRequest(ImageView view) {
                        view.animate().cancel();
                    }

                    @Override
                    public void clearImage(ImageView view) {
                        view.setAlpha(1f);
                        view.setImageDrawable(null);
                    }

                    @Override
                    public void setImageImmediate(ImageView view, Bitmap bitmap) {
                        view.setAlpha(1f);
                        view.setImageBitmap(bitmap);
                    }

                    @Override
                    public void setImageDelivered(ImageView view, Bitmap bitmap) {
                        boolean upgrading = view.getDrawable() != null;
                        view.setImageBitmap(bitmap);
                        if (upgrading || UiUtils.isReducedMotion(view.getContext())) {
                            view.setAlpha(1f);
                        } else {
                            view.setAlpha(0f);
                            view.animate().alpha(1f).setDuration(160L).start();
                        }
                    }
                },
                executor,
                mainHandler::post,
                (url, maxDimPx) -> {
                    DecodeResult res = fetchBitmapResult(url, maxDimPx);
                    return new DecodedAsset<>(res.bitmap, res.fullResolution);
                });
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

    public static int computeSampleSize(int srcW, int srcH, int maxDimPx) {
        if (srcW <= 0 || srcH <= 0 || maxDimPx <= 0) {
            return 1;
        }
        int sampleSize = 1;
        int maxDim = Math.max(srcW, srcH);
        while (maxDim / sampleSize > maxDimPx) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    public static boolean isValidImageUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return false;
        }
        HttpUrl parsed = HttpUrl.parse(url.trim());
        if (parsed == null) {
            return false;
        }
        String scheme = parsed.scheme();
        return "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
    }

    /**
     * Reads at most {@code maxBytes} from {@code in}. Returns null if stream exceeds limit or is empty.
     */
    public static byte[] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
        if (in == null || maxBytes <= 0) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(16 * 1024);
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return total == 0 ? null : out.toByteArray();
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

    public static void trimToHalf() {
        ImageLoader loader = instance;
        if (loader != null) {
            loader.memoryCache.trimToSize(Math.max(512, (loader.maxCacheBytes / 2) / 1024));
        }
    }

    public static void trimToSize(int maxBytes) {
        ImageLoader loader = instance;
        if (loader != null) {
            int safeKb = maxBytes <= 0 ? 0 : (maxBytes / 1024);
            loader.memoryCache.trimToSize(safeKb);
        }
    }

    public static synchronized void resetForTest() {
        ImageLoader loader = instance;
        if (loader != null) {
            loader.memoryCache.evictAll();
            loader.coordinator.clearInFlight();
        }
        configuredMaxCacheBytes = 0;
        diskCacheInitialized = false;
        instance = null;
    }

    public static boolean shouldReuseCached(int cachedMaxDimPx, int requestedMaxDimPx) {
        return shouldReuseCached(cachedMaxDimPx, false, requestedMaxDimPx);
    }

    public static boolean shouldReuseCached(int cachedMaxDimPx, boolean fullResolution, int requestedMaxDimPx) {
        return fullResolution || cachedMaxDimPx >= requestedMaxDimPx;
    }

    public static boolean shouldReplaceCached(int existingMaxDimPx, int incomingMaxDimPx) {
        return shouldReplaceCached(existingMaxDimPx, false, incomingMaxDimPx, false);
    }

    public static boolean shouldReplaceCached(
            int existingMaxDimPx,
            boolean existingFullRes,
            int incomingMaxDimPx,
            boolean incomingFullRes) {
        if (incomingFullRes && !existingFullRes) {
            return true;
        }
        if (existingFullRes && !incomingFullRes) {
            return false;
        }
        return incomingMaxDimPx >= existingMaxDimPx;
    }

    public static boolean matchesTaggedUrl(Object tag, String cleanUrl) {
        if (!(tag instanceof String) || cleanUrl == null || cleanUrl.isEmpty()) {
            return false;
        }
        String t = (String) tag;
        if (t.equals(cleanUrl)) {
            return true;
        }
        String prefix = cleanUrl + "@";
        if (!t.startsWith(prefix) || t.length() <= prefix.length()) {
            return false;
        }
        for (int i = prefix.length(); i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public void load(ImageView target, String url) {
        load(target, url, DEFAULT_MAX_DIM_PX);
    }

    public void load(ImageView target, String url, int maxDimPx) {
        if (target == null) {
            return;
        }
        if (!diskCacheInitialized && target.getContext() != null) {
            init(target.getContext());
        }
        coordinator.load(target, url, maxDimPx);
    }

    private DecodeResult fetchBitmapResult(String url, int maxDimPx) {
        if (!isValidImageUrl(url)) {
            return new DecodeResult(null, true, false);
        }
        try {
            OkHttpClient client = YanRepository.getInstance().getImageHttpClient();
            Request req = new Request.Builder()
                    .url(url)
                    .header("User-Agent", YanRepository.USER_AGENT)
                    .header("Referer", YanParser.getBaseUrl() + "/")
                    .build();
            DecodeResult primary = executeDecode(client, req, maxDimPx);
            if (primary.bitmap != null) {
                return primary;
            }
            if (primary.corruptPayload) {
                return primary;
            }
            Request cacheFallback = new Request.Builder()
                    .url(url)
                    .cacheControl(CacheControl.FORCE_CACHE)
                    .header("User-Agent", YanRepository.USER_AGENT)
                    .header("Referer", YanParser.getBaseUrl() + "/")
                    .build();
            return executeDecode(client, cacheFallback, maxDimPx);
        } catch (RuntimeException ignored) {
            return new DecodeResult(null, false, false);
        }
    }

    private static final class DecodeResult {
        final Bitmap bitmap;
        final boolean corruptPayload;
        final boolean fullResolution;

        DecodeResult(Bitmap bitmap, boolean corruptPayload, boolean fullResolution) {
            this.bitmap = bitmap;
            this.corruptPayload = corruptPayload;
            this.fullResolution = fullResolution;
        }
    }

    private DecodeResult executeDecode(OkHttpClient client, Request req, int maxDimPx) {
        try (Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful()) {
                return new DecodeResult(null, false, false);
            }
            ResponseBody body = resp.body();
            if (body == null) {
                return new DecodeResult(null, false, false);
            }
            long len = body.contentLength();
            if (len > MAX_IMAGE_BYTES) {
                return new DecodeResult(null, true, false);
            }
            byte[] bytes = readBoundedBytes(body.byteStream(), MAX_IMAGE_BYTES);
            if (bytes == null || bytes.length == 0) {
                return new DecodeResult(null, true, false);
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return new DecodeResult(null, true, false);
            }

            int sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx);
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sampleSize;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            return new DecodeResult(decoded, decoded == null, decoded != null && sampleSize == 1);
        } catch (OutOfMemoryError oom) {
            memoryCache.evictAll();
            return new DecodeResult(null, false, false);
        } catch (IOException | RuntimeException ignored) {
            return new DecodeResult(null, false, false);
        }
    }
}
