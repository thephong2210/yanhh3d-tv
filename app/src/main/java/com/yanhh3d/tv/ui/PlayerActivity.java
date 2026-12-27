package com.yanhh3d.tv.ui;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.upstream.DefaultAllocator;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.RequestHandle;
import com.yanhh3d.tv.data.SessionEpisodeStore;
import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.ServerOption;
import com.yanhh3d.tv.model.WatchHistoryItem;
import com.yanhh3d.tv.util.AdaptiveFramePacer;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.LocalHlsProxyServer;
import com.yanhh3d.tv.util.PlaybackStallWatchdog;
import com.yanhh3d.tv.util.PlayerHostPolicy;
import com.yanhh3d.tv.util.SeekCoalescer;
import com.yanhh3d.tv.util.SmoothVideoRenderer;
import com.yanhh3d.tv.util.UiUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class PlayerActivity extends AppCompatActivity {

    public static final String EXTRA_SERIES_URL = "extra_series_url";
    public static final String EXTRA_SERIES_TITLE = "extra_series_title";
    public static final String EXTRA_SERIES_POSTER = "extra_series_poster";
    public static final String EXTRA_POST_ID = "extra_post_id";
    public static final String EXTRA_EPISODES = "extra_episodes";
    public static final String EXTRA_EP_INDEX = "extra_ep_index";
    public static final String EXTRA_SERVERS = "extra_servers";
    public static final String EXTRA_SESSION_TOKEN = "extra_session_token";

    // Desktop Linux Chrome UA keeps JWPlayer out of mobile touch-only control mode
    // so single center OK/tap toggles Play/Pause immediately and Arrow keys seek.
    private static final String PLAYER_WEBVIEW_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private static final long POST_FINISH_MOUNT_TIMEOUT_MS = 6500L;
    private static final long MAX_MOUNT_TIMEOUT_MS = 14000L;
    private static final long AUTO_PLAY_NUDGE_DELAY_MS = 3000L;
    private static final long AUTO_PLAY_TAP_FALLBACK_DELAY_MS = 1800L;
    private static final long HLS_PATCH_TIMEOUT_SECONDS = 6L;
    private static final int MAX_HLS_PATCH_SCRIPT_BYTES = 2 * 1024 * 1024;
    private static final long WATCHDOG_POLL_INTERVAL_MS = 2000L;
    private static final long DOWNGRADE_BANNER_DURATION_MS = 5500L;
    private static final long PROGRESS_SAVE_INTERVAL_MS = 10_000L;
    private static final long SEEK_COMMIT_DELAY_MS = 320L;
    private static final long PREFETCH_NEXT_EP_DELAY_MS = 15_000L;
    private static final long DOUBLE_BACK_EXIT_MS = 2000L;
    private static final int NEXT_EP_COUNTDOWN_SECONDS = 5;
    private static final int[] SLEEP_TIMER_MODES = {0, 15, 30, 45, 60, -1}; // -1 = end of episode

    private YanRepository repo;
    private WatchStore store;
    private volatile OkHttpClient hlsPatchClient;
    private volatile OkHttpClient nativeSegmentHttpClient;
    private RequestHandle activeResolveHandle;

    private ViewGroup playerRoot;
    private FrameLayout playerSurfaceContainer;
    private SurfaceView playerSurface;
    private FrameLayout customViewContainer;
    private WebView webView;
    private View hudOverlay, hudDrawer, loadingView, rebufferingView, errorView, hudProgressRow;
    private View hudBtnBack, hudBtnReload, hudBtnSkipIntro, hudBtnPrevEp, hudBtnSeekBack, hudBtnPlayPause, hudBtnSeekFwd, hudBtnNextEp;
    private View hudBtnAutoSmooth, hudBtnAutoNext;
    private TextView txtHudSkipIntro, hudBtnSleep, hudBtnAudioBoost, hudBtnIntroSec;
    private View nextEpOverlay, btnNextEpNow, btnNextEpCancel;
    private ImageView hudIconPlayPause;
    private ProgressBar hudProgressBar;
    private TextView hudTitle, hudSubtitle, hudDrawerTitle, hudBtnEpisodes, hudBtnServers, hudBtnSpeed, hudBtnFit;
    private TextView txtHudAutoSmooth, txtHudAutoNext, txtHudTelemetry, txtHudClock;
    private TextView txtNextEpTitle, txtNextEpCountdown;
    private TextView txtHudTimePos, txtHudTimeDur;
    private TextView txtSeekFeedback, txtAutoDowngradeBanner, txtPlayerStatus, txtPlayerError, btnRetry, btnSwitchServerErr, btnBackErr;
    private RecyclerView rvHudDrawer;

    private PillAdapter drawerAdapter;
    private boolean drawerShowingEpisodes = true;

    private String seriesUrl, seriesTitle, seriesPoster, postId;
    private ArrayList<EpisodeItem> episodes = new ArrayList<>();
    private ArrayList<ServerOption> initialServers = new ArrayList<>();
    private ArrayList<ServerOption> servers = new ArrayList<>();
    private final Set<String> failedServersForEpisode = new HashSet<>();
    private int currentEpIndex = 0;
    private String activeServerType = "";
    private String activeServerLabel = "";
    private volatile String currentIframeUrl = "";
    private volatile String currentIframeHost = "";
    private volatile int loadToken = 0;
    private volatile int hlsBridgeToken = -1;
    private volatile boolean playerReadySignaled = false;
    private volatile boolean pageFinishedForCurrentLoad = false;
    private boolean playerMountHandled = false;
    private volatile boolean sawRealPlaybackSinceLoad = false;
    private volatile boolean sawAudioStartedSinceLoad = false;
    private boolean userPausedManually = false;
    private boolean isPlayingState = false;
    private boolean manualPin4k = false;
    private boolean downgradedTo1080pForEpisode = false;
    private Bitmap defaultVideoPoster;

    private ExoPlayer exoPlayer;
    private AdaptiveFramePacer framePacer;
    private LocalHlsProxyServer localHlsProxy;
    private final AtomicInteger fragResolveCounter = new AtomicInteger(0);
    private volatile int activeProxySessionToken = -1;
    private volatile boolean nativePlaybackActive = false;
    private volatile boolean webViewRendererLostDuringNative = false;
    private volatile boolean renderedFirstFrameForLoad = false;
    private boolean forceWebViewFallbackForLoad = false;
    private boolean wasPlayingBeforePause = false;
    private long pendingResumePositionMs = -1L;
    private boolean showedResumeToastForLoad = false;
    private final SeekCoalescer seekCoalescer = new SeekCoalescer();
    private int nextEpCountdownRemaining = 0;
    private boolean prefetchedNextForLoad = false;
    private int prefetchedNextForToken = -1;
    private float lastAppliedSurfaceFrameRate = 0f;
    private VideoSize currentVideoSize = VideoSize.UNKNOWN;
    private long lastBackPressedMs = 0L;
    private int sleepTimerModeIndex = 0;
    private long sleepTimerEndElapsedMs = -1L;
    private LoudnessEnhancer loudnessEnhancer;
    @OptIn(markerClass = UnstableApi.class)
    private int loudnessEnhancerSessionId = C.AUDIO_SESSION_ID_UNSET;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private boolean noisyReceiverRegistered = false;
    private int midEpisodeStallCount = 0;
    private long midEpisodeRebufferStartMs = -1L;
    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()) && isPlayingState) {
                togglePlayPause(null);
                showFeedback("Đã tạm dừng (ngắt âm thanh Bluetooth/tai nghe)");
            }
        }
    };
    private final Runnable sleepTimerCheckTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || sleepTimerEndElapsedMs <= 0L) {
                return;
            }
            if (SystemClock.elapsedRealtime() >= sleepTimerEndElapsedMs) {
                sleepTimerModeIndex = 0;
                sleepTimerEndElapsedMs = -1L;
                if (isPlayingState) {
                    togglePlayPause(null);
                }
                showFeedback("Đã hết giờ hẹn tắt");
                updateDrawerUtilityButtons();
                return;
            }
            handler.postDelayed(this, 15_000L);
        }
    };
    private final ConcurrentHashMap<Integer, String> resolvedSegmentUrlCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, PendingFragResolve> pendingFragResolves = new ConcurrentHashMap<>();

    private static final class PendingFragResolve {
        final int sessionToken;
        final int loadToken;
        final CountDownLatch latch = new CountDownLatch(1);
        volatile String url;

        PendingFragResolve(int sessionToken, int loadToken) {
            this.sessionToken = sessionToken;
            this.loadToken = loadToken;
        }
    }

    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private AudioManager audioManager;
    private Object audioPlaybackCallback;
    private boolean audioCallbackRegistered = false;
    private final PlaybackStallWatchdog stallWatchdog = new PlaybackStallWatchdog();
    private int watchdogLoadToken = -1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideHudTask = this::hideHud;
    private final Runnable hideFeedbackTask = () -> {
        if (txtSeekFeedback != null) txtSeekFeedback.setVisibility(View.GONE);
        updateTransientBannerMargins();
    };
    private final Runnable hideDowngradeBannerTask = () -> {
        if (txtAutoDowngradeBanner != null) txtAutoDowngradeBanner.setVisibility(View.GONE);
        updateTransientBannerMargins();
    };
    private final Runnable hudProgressUpdateTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || !nativePlaybackActive
                    || hudOverlay == null || hudOverlay.getVisibility() != View.VISIBLE) {
                return;
            }
            updateHudProgress();
            updateHudClock();
            handler.postDelayed(this, 500L);
        }
    };
    private final Runnable progressSaveTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || !nativePlaybackActive) {
                return;
            }
            saveCurrentPlaybackProgress();
            handler.postDelayed(this, PROGRESS_SAVE_INTERVAL_MS);
        }
    };
    private final Runnable commitPendingSeekTask = this::commitPendingSeek;
    private final Runnable nextEpCountdownTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || nextEpOverlay == null
                    || nextEpOverlay.getVisibility() != View.VISIBLE) {
                return;
            }
            if (nextEpCountdownRemaining <= 1) {
                hideNextEpCountdown();
                playNextEpisode();
                return;
            }
            nextEpCountdownRemaining--;
            updateNextEpCountdownText();
            handler.postDelayed(this, 1000L);
        }
    };
    private final Runnable prefetchNextEpTask = () -> {
        if (isFinishing() || isDestroyed() || prefetchedNextForLoad || prefetchedNextForToken != loadToken) {
            return;
        }
        int nextIdx = currentEpIndex + 1;
        if (nextIdx < episodes.size()) {
            prefetchedNextForLoad = true;
            EpisodeItem next = episodes.get(nextIdx);
            String nextPostId = !next.postId.isEmpty() ? next.postId : postId;
            repo.prefetchEpisodeEmbed(
                    nextPostId,
                    next.slug,
                    next.url,
                    store.getPreferredServerType(),
                    store.isPreferDubbed(),
                    store.isPrefer4k() && !downgradedTo1080pForEpisode,
                    servers
            );
        }
    };
    private final Runnable watchdogPollTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || !stallWatchdog.isActive() || watchdogLoadToken != loadToken) {
                return;
            }
            boolean effectiveAudioActive;
            if (nativePlaybackActive) {
                effectiveAudioActive = isPlaybackConfirmedForWatchdog(watchdogLoadToken)
                        && exoPlayer != null
                        && exoPlayer.getPlaybackState() == Player.STATE_READY
                        && exoPlayer.isPlaying();
            } else {
                boolean rawAudioActive = queryCurrentMediaAudioActive(null);
                if (rawAudioActive && !currentIframeUrl.isEmpty() && (playerReadySignaled || pageFinishedForCurrentLoad)) {
                    handleMediaAudioActiveDetected(watchdogLoadToken);
                }
                effectiveAudioActive = isPlaybackConfirmedForWatchdog(watchdogLoadToken) && rawAudioActive;
            }
            PlaybackStallWatchdog.Decision decision =
                    stallWatchdog.onAudioStateChanged(effectiveAudioActive, SystemClock.elapsedRealtime());
            if (handleWatchdogDecision(decision, watchdogLoadToken)) {
                return;
            }
            if (stallWatchdog.isActive()) {
                handler.postDelayed(this, WATCHDOG_POLL_INTERVAL_MS);
            }
        }
    };
    private Runnable activeMountTimeoutTask;
    private Runnable pendingMountReadyTask;
    private Runnable autoPlayNudgeTask;
    private Runnable autoPlayTapFallbackTask;
    private Runnable nativeStartupTimeoutTask;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        repo = YanRepository.getInstance();
        store = WatchStore.getInstance(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        ImageLoader.trimToHalf();
        YanRepository.trimHtmlMemoryCacheOnly();

        readExtras();
        bindViews();
        setupNativeSurface();
        setupWebView();
        setupHud();
        registerDisplayRefreshListener();

        loadCurrentEpisode(null, true);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        commitPendingSeek();
        saveCurrentPlaybackProgress();
        setIntent(intent);
        readExtras();
        manualPin4k = false;
        downgradedTo1080pForEpisode = false;
        pendingResumePositionMs = -1L;
        dismissHudSilently();
        loadCurrentEpisode(null, true);
    }

    @Override
    protected void onStart() {
        super.onStart();
        ImageLoader.trimToHalf();
        if (!noisyReceiverRegistered) {
            try {
                registerReceiver(noisyReceiver, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
                noisyReceiverRegistered = true;
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(noisyReceiver);
            } catch (Throwable ignored) {
            }
            noisyReceiverRegistered = false;
        }
    }

    private void registerDisplayRefreshListener() {
        if (displayManager == null || displayListener != null) {
            return;
        }
        displayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {}

            @Override
            public void onDisplayRemoved(int displayId) {}

            @Override
            public void onDisplayChanged(int displayId) {
                if (displayId != Display.DEFAULT_DISPLAY || framePacer == null || displayManager == null) {
                    return;
                }
                Display d = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
                if (d != null && d.getRefreshRate() > 10f) {
                    framePacer.updateReportedDisplayRefreshHz(d.getRefreshRate());
                }
            }
        };
        try {
            displayManager.registerDisplayListener(displayListener, handler);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private void readExtras() {
        Intent intent = getIntent();
        seriesUrl = intent.getStringExtra(EXTRA_SERIES_URL);
        seriesTitle = intent.getStringExtra(EXTRA_SERIES_TITLE);
        seriesPoster = intent.getStringExtra(EXTRA_SERIES_POSTER);
        postId = intent.getStringExtra(EXTRA_POST_ID);
        currentEpIndex = intent.getIntExtra(EXTRA_EP_INDEX, 0);

        String sessionToken = intent.getStringExtra(EXTRA_SESSION_TOKEN);
        SessionEpisodeStore.SessionData session = SessionEpisodeStore.get(sessionToken);
        if (session != null && !session.episodes.isEmpty()) {
            episodes = new ArrayList<>(session.episodes);
            initialServers = new ArrayList<>(session.servers);
        } else {
            Object epsObj = intent.getSerializableExtra(EXTRA_EPISODES);
            if (epsObj instanceof ArrayList<?>) {
                episodes = (ArrayList<EpisodeItem>) epsObj;
            } else {
                episodes = new ArrayList<>();
            }
            Object srvObj = intent.getSerializableExtra(EXTRA_SERVERS);
            if (srvObj instanceof ArrayList<?>) {
                initialServers = new ArrayList<>((ArrayList<ServerOption>) srvObj);
            } else {
                initialServers = new ArrayList<>();
            }
        }
        servers = new ArrayList<>(initialServers);
        if (currentEpIndex < 0 || currentEpIndex >= episodes.size()) {
            currentEpIndex = 0;
        }
    }

    private void bindViews() {
        playerRoot = findViewById(R.id.player_root);
        playerSurfaceContainer = findViewById(R.id.player_surface_container);
        playerSurface = findViewById(R.id.player_surface);
        customViewContainer = findViewById(R.id.custom_view_container);
        webView = findViewById(R.id.player_webview);
        txtSeekFeedback = findViewById(R.id.txt_seek_feedback);
        txtAutoDowngradeBanner = findViewById(R.id.txt_auto_downgrade_banner);

        hudOverlay = findViewById(R.id.hud_overlay);
        hudDrawer = findViewById(R.id.hud_drawer);
        hudDrawerTitle = findViewById(R.id.hud_drawer_title);
        hudBtnAutoSmooth = findViewById(R.id.hud_btn_auto_smooth);
        txtHudAutoSmooth = findViewById(R.id.txt_hud_auto_smooth);
        hudBtnAutoNext = findViewById(R.id.hud_btn_auto_next);
        txtHudAutoNext = findViewById(R.id.txt_hud_auto_next);
        rvHudDrawer = findViewById(R.id.rv_hud_drawer);
        hudTitle = findViewById(R.id.hud_title);
        hudSubtitle = findViewById(R.id.hud_subtitle);
        txtHudTelemetry = findViewById(R.id.txt_hud_telemetry);
        txtHudClock = findViewById(R.id.txt_hud_clock);

        hudProgressRow = findViewById(R.id.hud_progress_row);
        hudProgressBar = findViewById(R.id.hud_progress_bar);
        txtHudTimePos = findViewById(R.id.txt_hud_time_pos);
        txtHudTimeDur = findViewById(R.id.txt_hud_time_dur);

        hudBtnBack = findViewById(R.id.hud_btn_back);
        hudBtnReload = findViewById(R.id.hud_btn_reload);
        hudBtnSkipIntro = findViewById(R.id.hud_btn_skip_intro);
        txtHudSkipIntro = findViewById(R.id.txt_hud_skip_intro);
        hudBtnIntroSec = findViewById(R.id.hud_btn_intro_sec);
        hudBtnSleep = findViewById(R.id.hud_btn_sleep);
        hudBtnAudioBoost = findViewById(R.id.hud_btn_audio_boost);
        hudBtnPrevEp = findViewById(R.id.hud_btn_prev_ep);
        hudBtnSeekBack = findViewById(R.id.hud_btn_seek_back);
        hudBtnPlayPause = findViewById(R.id.hud_btn_play_pause);
        hudIconPlayPause = findViewById(R.id.hud_icon_play_pause);
        hudBtnSeekFwd = findViewById(R.id.hud_btn_seek_fwd);
        hudBtnNextEp = findViewById(R.id.hud_btn_next_ep);
        hudBtnSpeed = findViewById(R.id.hud_btn_speed);
        hudBtnFit = findViewById(R.id.hud_btn_fit);
        hudBtnEpisodes = findViewById(R.id.hud_btn_episodes);
        hudBtnServers = findViewById(R.id.hud_btn_servers);

        nextEpOverlay = findViewById(R.id.next_ep_overlay);
        txtNextEpTitle = findViewById(R.id.txt_next_ep_title);
        txtNextEpCountdown = findViewById(R.id.txt_next_ep_countdown);
        btnNextEpNow = findViewById(R.id.btn_next_ep_now);
        btnNextEpCancel = findViewById(R.id.btn_next_ep_cancel);

        loadingView = findViewById(R.id.player_loading);
        rebufferingView = findViewById(R.id.player_rebuffering);
        txtPlayerStatus = findViewById(R.id.txt_player_status);
        errorView = findViewById(R.id.player_error);
        txtPlayerError = findViewById(R.id.txt_player_error);
        btnRetry = findViewById(R.id.btn_player_retry);
        btnSwitchServerErr = findViewById(R.id.btn_player_switch_server);
        btnBackErr = findViewById(R.id.btn_player_back);
    }

    private void setupNativeSurface() {
        if (playerSurfaceContainer != null) {
            playerSurfaceContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r - l) != (or - ol) || (b - t) != (ob - ot)) {
                    updateSurfaceAspectRatio();
                }
            });
        }
        if (playerSurface != null) {
            playerSurface.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(@NonNull SurfaceHolder holder) {
                    applySurfaceFrameRateHint();
                }

                @Override
                public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
                }

                @Override
                public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
                    lastAppliedSurfaceFrameRate = 0f;
                }
            });
        }
    }

    private OkHttpClient getNativeSegmentHttpClient() {
        OkHttpClient existing = nativeSegmentHttpClient;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (nativeSegmentHttpClient == null) {
                // Explicitly use uncached shared client so multi-MB .ts segments never thrash the HTML disk cache!
                nativeSegmentHttpClient = repo.getSharedHttpClientNoCache().newBuilder()
                        .cache(null)
                        .connectTimeout(8, TimeUnit.SECONDS)
                        .readTimeout(20, TimeUnit.SECONDS)
                        .writeTimeout(10, TimeUnit.SECONDS)
                        .callTimeout(0, TimeUnit.SECONDS)
                        .followRedirects(true)
                        .followSslRedirects(true)
                        .build();
            }
            return nativeSegmentHttpClient;
        }
    }

    private boolean isLowRamTvDevice() {
        Object svc = getSystemService(Context.ACTIVITY_SERVICE);
        if (svc instanceof ActivityManager) {
            ActivityManager am = (ActivityManager) svc;
            if (am.isLowRamDevice()) {
                return true;
            }
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            if (mi.totalMem > 0L && mi.totalMem <= 1_650_000_000L) {
                return true;
            }
        }
        return false;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void ensureExoPlayerInitialized() {
        if (exoPlayer != null) {
            return;
        }
        boolean lowRam = isLowRamTvDevice();
        DefaultAllocator allocator = new DefaultAllocator(true, 64 * 1024);
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setAllocator(allocator)
                .setBufferDurationsMs(
                        lowRam ? 6_000 : 10_000,
                        lowRam ? 15_000 : 24_000,
                        1_500,
                        lowRam ? 2_500 : 3_000)
                .setTargetBufferBytes((lowRam ? 16 : 32) * 1024 * 1024)
                .setPrioritizeTimeOverSizeThresholds(false)
                .setBackBuffer(lowRam ? 2_000 : 4_000, false)
                .build();
        float reportedRefreshHz = 60.0f;
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (dm != null) {
            Display defaultDisplay = dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (defaultDisplay != null && defaultDisplay.getRefreshRate() > 10f) {
                reportedRefreshHz = defaultDisplay.getRefreshRate();
            }
        }
        framePacer = new AdaptiveFramePacer(reportedRefreshHz);
        final AdaptiveFramePacer pacer = framePacer;
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this) {
            @Override
            protected void buildVideoRenderers(
                    Context context,
                    int extensionRendererMode,
                    MediaCodecSelector mediaCodecSelector,
                    boolean enableDecoderFallback,
                    Handler eventHandler,
                    VideoRendererEventListener eventListener,
                    long allowedVideoJoiningTimeMs,
                    ArrayList<Renderer> out) {
                out.add(new SmoothVideoRenderer(
                        context,
                        getCodecAdapterFactory(),
                        mediaCodecSelector,
                        allowedVideoJoiningTimeMs,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
                        pacer));
            }
        }.setEnableDecoderFallback(true);
        exoPlayer = new ExoPlayer.Builder(this, renderersFactory)
                .setLoadControl(loadControl)
                .build();

        androidx.media3.common.AudioAttributes mediaAttrs =
                new androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build();
        exoPlayer.setAudioAttributes(mediaAttrs, true);
        if (playerSurface != null) {
            exoPlayer.setVideoSurfaceView(playerSurface);
        }
        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                boolean firstFrame = !renderedFirstFrameForLoad;
                renderedFirstFrameForLoad = true;
                sawRealPlaybackSinceLoad = true;
                sawAudioStartedSinceLoad = true;
                midEpisodeRebufferStartMs = -1L;
                cancelMountTimeout();
                cancelNativeStartupTimeout();
                if (loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
                    loadingView.setVisibility(View.GONE);
                    syncWebViewFocusability();
                }
                if (rebufferingView != null) {
                    rebufferingView.setVisibility(View.GONE);
                }
                applySurfaceFrameRateHint();
                applyPlaybackSpeed(store.getPlaybackSpeed());
                applyAudioBoost(store.getAudioBoostDb());
                updateHudTelemetry();
                handler.removeCallbacks(progressSaveTask);
                handler.postDelayed(progressSaveTask, PROGRESS_SAVE_INTERVAL_MS);
                if (firstFrame) {
                    prefetchedNextForLoad = false;
                    prefetchedNextForToken = loadToken;
                    handler.removeCallbacks(prefetchNextEpTask);
                    handler.postDelayed(prefetchNextEpTask, PREFETCH_NEXT_EP_DELAY_MS);
                    if (showedResumeToastForLoad && exoPlayer != null && exoPlayer.getCurrentPosition() > 5000L) {
                        showFeedback("Tiếp tục từ " + UiUtils.formatClockMs(exoPlayer.getCurrentPosition()));
                    } else if (hudOverlay == null || hudOverlay.getVisibility() != View.VISIBLE) {
                        showFeedback("Nhấn ▲/▼ để mở menu điều khiển");
                    }
                }
            }

            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                releaseLoudnessEnhancer();
                applyAudioBoost(store.getAudioBoostDb());
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                if (playbackState == Player.STATE_BUFFERING) {
                    if (renderedFirstFrameForLoad && rebufferingView != null) {
                        rebufferingView.setVisibility(View.VISIBLE);
                    }
                    if (renderedFirstFrameForLoad && midEpisodeRebufferStartMs < 0L) {
                        midEpisodeRebufferStartMs = SystemClock.elapsedRealtime();
                    }
                } else if (playbackState == Player.STATE_READY) {
                    if (rebufferingView != null) {
                        rebufferingView.setVisibility(View.GONE);
                    }
                    if (midEpisodeRebufferStartMs >= 0L) {
                        long stallDur = SystemClock.elapsedRealtime() - midEpisodeRebufferStartMs;
                        midEpisodeRebufferStartMs = -1L;
                        if (stallDur >= 3500L && !userPausedManually
                                && !stallWatchdog.isActive()
                                && YanParser.isUltraHdServer(servers, activeServerType)
                                && store.isAutoDowngradeOnLag()
                                && !manualPin4k) {
                            midEpisodeStallCount++;
                            if (midEpisodeStallCount >= 3) {
                                midEpisodeStallCount = 0;
                                handleWatchdogDecision(PlaybackStallWatchdog.Decision.DOWNGRADE_REBUFFER_STALL, loadToken);
                                return;
                            }
                        }
                    }
                    applySurfaceFrameRateHint();
                    updateHudTelemetry();
                    if (renderedFirstFrameForLoad && loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
                        loadingView.setVisibility(View.GONE);
                        syncWebViewFocusability();
                    }
                    updateHudProgress();
                } else if (playbackState == Player.STATE_ENDED) {
                    if (rebufferingView != null) {
                        rebufferingView.setVisibility(View.GONE);
                    }
                    isPlayingState = false;
                    updatePlayPauseIcon();
                    updateHudProgress();
                    saveCurrentPlaybackProgress();
                    if (currentEpIndex >= 0 && currentEpIndex < episodes.size()) {
                        store.markEpisodeWatched(seriesUrl, episodes.get(currentEpIndex).slug);
                    }
                    if (sleepTimerModeIndex >= 0 && sleepTimerModeIndex < SLEEP_TIMER_MODES.length
                            && SLEEP_TIMER_MODES[sleepTimerModeIndex] == -1) {
                        sleepTimerModeIndex = 0;
                        showFeedback("Đã dừng theo hẹn giờ hết tập");
                        showHud();
                        return;
                    }
                    maybeShowNextEpCountdown();
                }
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                isPlayingState = isPlaying;
                if (isPlaying) {
                    userPausedManually = false;
                }
                updatePlayPauseIcon();
                if (stallWatchdog.isActive() && watchdogLoadToken == loadToken) {
                    PlaybackStallWatchdog.Decision decision =
                            stallWatchdog.onAudioStateChanged(
                                    isPlaybackConfirmedForWatchdog(watchdogLoadToken) && isPlaying,
                                    SystemClock.elapsedRealtime());
                    handleWatchdogDecision(decision, watchdogLoadToken);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                currentVideoSize = videoSize;
                updateSurfaceAspectRatio();
                updateHudTelemetry();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (!nativePlaybackActive || isFinishing() || isDestroyed()) {
                    return;
                }
                final int errToken = loadToken;
                if (error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                        || error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED) {
                    // Force 1080p fallback immediately if 4K codec init/decode fails on older TVs
                    if (YanParser.isUltraHdServer(servers, activeServerType)) {
                        downgradedTo1080pForEpisode = true;
                    }
                    failoverToNextServer(errToken, "Thiết bị không hỗ trợ codec này");
                    return;
                }
                if (!renderedFirstFrameForLoad) {
                    switchToWebViewFallback(errToken, "Khởi tạo trình phát mượt chưa thành công");
                    return;
                }
                if (stallWatchdog.isActive()
                        && YanParser.isUltraHdServer(servers, activeServerType)
                        && store.isAutoDowngradeOnLag()
                        && !manualPin4k) {
                    PlaybackStallWatchdog.Decision d =
                            stallWatchdog.onAudioStateChanged(false, SystemClock.elapsedRealtime());
                    if (handleWatchdogDecision(d, errToken)) {
                        return;
                    }
                }
                failoverToNextServer(errToken, "Lỗi phát video");
            }
        });
    }

    private void updateSurfaceAspectRatio() {
        if (playerSurface == null || playerSurfaceContainer == null) {
            return;
        }
        int cw = playerSurfaceContainer.getWidth();
        int ch = playerSurfaceContainer.getHeight();
        int vw = currentVideoSize.width;
        int vh = currentVideoSize.height;
        if (cw <= 0 || ch <= 0 || vw <= 0 || vh <= 0) {
            return;
        }
        float sar = currentVideoSize.pixelWidthHeightRatio > 0f
                ? currentVideoSize.pixelWidthHeightRatio
                : 1f;
        float videoRatio = (vw * sar) / (float) vh;
        float containerRatio = cw / (float) ch;
        int fitMode = store != null ? store.getVideoFitMode() : WatchStore.VIDEO_FIT_CONTAIN;
        int targetW = cw;
        int targetH = ch;
        if (fitMode == WatchStore.VIDEO_FIT_COVER) {
            if (videoRatio > containerRatio) {
                targetW = Math.max(1, Math.round(ch * videoRatio));
            } else if (videoRatio < containerRatio) {
                targetH = Math.max(1, Math.round(cw / videoRatio));
            }
        } else if (fitMode == WatchStore.VIDEO_FIT_CONTAIN) {
            if (videoRatio > containerRatio) {
                targetH = Math.max(1, Math.round(cw / videoRatio));
            } else if (videoRatio < containerRatio) {
                targetW = Math.max(1, Math.round(ch * videoRatio));
            }
        }
        // VIDEO_FIT_STRETCH uses full cw x ch
        ViewGroup.LayoutParams rawLp = playerSurface.getLayoutParams();
        if (rawLp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
            if (lp.width != targetW || lp.height != targetH || lp.gravity != Gravity.CENTER) {
                lp.width = targetW;
                lp.height = targetH;
                lp.gravity = Gravity.CENTER;
                playerSurface.setLayoutParams(lp);
            }
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void applySurfaceFrameRateHint() {
        if (exoPlayer == null || playerSurface == null || !nativePlaybackActive) {
            return;
        }
        Format vf = exoPlayer.getVideoFormat();
        float fps = (vf != null && vf.frameRate > 0f) ? vf.frameRate : 0f;
        if (fps <= 0f || Math.abs(fps - lastAppliedSurfaceFrameRate) < 0.1f) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Surface s = playerSurface.getHolder().getSurface();
            if (s != null && s.isValid()) {
                try {
                    s.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
                    lastAppliedSurfaceFrameRate = fps;
                } catch (Throwable ignored) {
                }
            }
        } else if (displayManager != null) {
            try {
                Display display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
                if (display != null) {
                    Display.Mode current = display.getMode();
                    Display.Mode best = null;
                    float bestDiff = Float.MAX_VALUE;
                    for (Display.Mode m : display.getSupportedModes()) {
                        if (m.getPhysicalWidth() != current.getPhysicalWidth()
                                || m.getPhysicalHeight() != current.getPhysicalHeight()) {
                            continue;
                        }
                        float rate = m.getRefreshRate();
                        float ratio = rate / fps;
                        float intRatio = Math.round(ratio);
                        if (intRatio >= 1f && intRatio <= 3f) {
                            float diff = Math.abs(rate - (fps * intRatio));
                            if (diff < 0.25f && diff < bestDiff) {
                                bestDiff = diff;
                                best = m;
                            }
                        }
                    }
                    if (best != null && best.getModeId() != current.getModeId()) {
                        WindowManager.LayoutParams lp = getWindow().getAttributes();
                        lp.preferredDisplayModeId = best.getModeId();
                        getWindow().setAttributes(lp);
                        lastAppliedSurfaceFrameRate = fps;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void resetSurfaceFrameRateHint() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && playerSurface != null) {
            Surface s = playerSurface.getHolder().getSurface();
            if (s != null && s.isValid()) {
                try {
                    s.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                } catch (Throwable ignored) {
                }
            }
        }
        lastAppliedSurfaceFrameRate = 0f;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void applyAudioBoost(int db) {
        if (exoPlayer == null) return;
        int sessionId = exoPlayer.getAudioSessionId();
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) {
            return;
        }
        if (db <= 0) {
            if (loudnessEnhancer != null) {
                try {
                    loudnessEnhancer.setEnabled(false);
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        try {
            if (loudnessEnhancer != null && loudnessEnhancerSessionId != sessionId) {
                releaseLoudnessEnhancer();
            }
            if (loudnessEnhancer == null) {
                loudnessEnhancer = new LoudnessEnhancer(sessionId);
                loudnessEnhancerSessionId = sessionId;
            }
            loudnessEnhancer.setTargetGain(db * 100); // mB (1 dB = 100 mB)
            loudnessEnhancer.setEnabled(true);
        } catch (Throwable ignored) {
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void releaseLoudnessEnhancer() {
        if (loudnessEnhancer != null) {
            try {
                loudnessEnhancer.release();
            } catch (Throwable ignored) {
            }
            loudnessEnhancer = null;
        }
        loudnessEnhancerSessionId = C.AUDIO_SESSION_ID_UNSET;
    }

    private void applyNativeVideoSurfaceLayout(boolean active) {
        if (playerSurfaceContainer != null) {
            playerSurfaceContainer.setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (webView != null) {
            ViewGroup.LayoutParams rawLp = webView.getLayoutParams();
            FrameLayout.LayoutParams lp = rawLp instanceof FrameLayout.LayoutParams
                    ? (FrameLayout.LayoutParams) rawLp
                    : new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT);
            if (active) {
                lp.width = 1;
                lp.height = 1;
                lp.gravity = Gravity.TOP | Gravity.START;
                webView.setAlpha(0f);
                webView.setVisibility(View.INVISIBLE);
            } else {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                lp.gravity = Gravity.NO_GRAVITY;
                webView.setAlpha(1f);
                webView.setVisibility(View.VISIBLE);
            }
            webView.setLayoutParams(lp);
        }
        if (hudProgressRow != null && !active) {
            hudProgressRow.setVisibility(View.GONE);
        }
        syncWebViewFocusability();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        webView.setBackgroundColor(Color.BLACK);
        webView.setLayerType(View.LAYER_TYPE_NONE, null);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setVerticalScrollBarEnabled(false);

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(false);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setNeedInitialFocus(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setUserAgentString(PLAYER_WEBVIEW_USER_AGENT);
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setSupportMultipleWindows(false);
        ws.setGeolocationEnabled(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);
        ws.setDisplayZoomControls(false);
        ws.setSaveFormData(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ws.setSafeBrowsingEnabled(false);
        }

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);

        webView.removeJavascriptInterface("YanPlayerBridge");
        webView.addJavascriptInterface(new PlayerJsBridge(), "YanPlayerBridge");

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (view == null) {
                    if (callback != null) callback.onCustomViewHidden();
                    return;
                }
                if (customView != null) {
                    hideCustomView();
                }
                customView = view;
                customViewCallback = callback;
                view.setFocusable(false);
                view.setFocusableInTouchMode(false);
                if (customViewContainer != null) {
                    customViewContainer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                    customViewContainer.removeAllViews();
                    customViewContainer.addView(view, new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    customViewContainer.setVisibility(View.VISIBLE);
                }
                syncWebViewFocusability();
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                return false;
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                if (result != null) result.cancel();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                if (result != null) result.cancel();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                if (result != null) result.cancel();
                return true;
            }

            @Nullable
            @Override
            public Bitmap getDefaultVideoPoster() {
                if (defaultVideoPoster == null || defaultVideoPoster.isRecycled()) {
                    defaultVideoPoster = Bitmap.createBitmap(1, 1, Bitmap.Config.RGB_565);
                    defaultVideoPoster.eraseColor(Color.BLACK);
                }
                return defaultVideoPoster;
            }
        });
        webView.setWebViewClient(new WebViewClient() {
            @Nullable
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                String host = uri != null ? uri.getHost() : null;
                if (PlayerHostPolicy.isBlockedTrackerHost(host)) {
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                String urlStr = uri != null ? uri.toString() : "";
                final int token = loadToken;
                final String iframeUrl = currentIframeUrl;
                if (!iframeUrl.isEmpty() && !playerReadySignaled && PlayerHostPolicy.isPlayerMountResource(urlStr)) {
                    playerReadySignaled = true;
                    handler.post(() -> onPlayerMountSignal(token));
                }
                if (request != null && "GET".equalsIgnoreCase(request.getMethod())) {
                    if (PlayerHostPolicy.isJwPlayerScriptUrl(urlStr)) {
                        WebResourceResponse patched = fetchAndPatchPlayerScript(urlStr, request, false, token);
                        if (patched != null) {
                            return patched;
                        }
                    } else if (PlayerHostPolicy.isHlsProviderScriptUrl(urlStr)) {
                        WebResourceResponse patched = fetchAndPatchPlayerScript(urlStr, request, true, token);
                        if (patched != null) {
                            return patched;
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request != null ? request.getUrl() : null;
                if (request == null || uri == null || request.isForMainFrame()) {
                    return true;
                }
                if (!PlayerHostPolicy.isHttpOrHttpsUrl(uri.toString())) {
                    return true;
                }
                String host = uri.getHost() != null
                        ? uri.getHost().toLowerCase(Locale.ROOT)
                        : "";
                return !PlayerHostPolicy.isAllowedNavigationHost(
                        host, currentIframeHost, PlayerHostPolicy.extractHost(YanParser.getBaseUrl()));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (url != null && url.startsWith("about:blank")) {
                    return;
                }
                final int token = loadToken;
                if (!currentIframeUrl.isEmpty()) {
                    pageFinishedForCurrentLoad = true;
                    if (queryCurrentMediaAudioActive(null)) {
                        handleMediaAudioActiveDetected(token);
                    }
                    if (!playerReadySignaled && !playerMountHandled && !sawRealPlaybackSinceLoad && !sawAudioStartedSinceLoad) {
                        scheduleMountTimeout(token, POST_FINISH_MOUNT_TIMEOUT_MS);
                    }
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                super.onReceivedHttpError(view, request, errorResponse);
                if (request == null || errorResponse == null || currentIframeUrl.isEmpty() || nativePlaybackActive) return;
                int statusCode = errorResponse.getStatusCode();
                String reqUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                String accept = request.getRequestHeaders() != null ? request.getRequestHeaders().get("Accept") : "";
                if (PlayerHostPolicy.isCriticalHttpFailure(
                        statusCode,
                        request.isForMainFrame(),
                        reqUrl,
                        currentIframeUrl,
                        currentIframeHost,
                        accept)) {
                    final int token = loadToken;
                    failoverToNextServer(token, "HTTP " + statusCode);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request == null || currentIframeUrl.isEmpty() || nativePlaybackActive) return;
                String errUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                String accept = request.getRequestHeaders() != null ? request.getRequestHeaders().get("Accept") : "";
                if (PlayerHostPolicy.isCriticalHttpFailure(
                        500,
                        request.isForMainFrame(),
                        errUrl,
                        currentIframeUrl,
                        currentIframeHost,
                        accept)) {
                    final int token = loadToken;
                    failoverToNextServer(token, "Lỗi kết nối nguồn phát");
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (isFinishing() || isDestroyed()) {
                    return true;
                }
                if (view != webView) {
                    return true;
                }
                if (nativePlaybackActive) {
                    // Mark JS fragment resolver dead immediately so proxy threads don't stall 6.5s
                    // waiting on the lost window.__yanhhFrags. Destroy (do not eagerly recreate)
                    // the WebView under LMK pressure; fallback/next-episode paths recreate it lazily.
                    webViewRendererLostDuringNative = true;
                    failAllPendingResolves();
                    destroyWebView();
                    return true;
                }
                failAllPendingResolves();
                recreateWebView();
                showError("Trình phát web tạm quá tải bộ nhớ. Nhấn Thử lại hoặc Đổi Server để tiếp tục.");
                return true;
            }
        });
        syncWebViewFocusability();
    }

    private OkHttpClient getHlsPatchClient() {
        OkHttpClient existing = hlsPatchClient;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (hlsPatchClient == null) {
                hlsPatchClient = repo.getHttpClient().newBuilder()
                        .connectTimeout(HLS_PATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .readTimeout(HLS_PATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .writeTimeout(HLS_PATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .callTimeout(HLS_PATCH_TIMEOUT_SECONDS + 2L, TimeUnit.SECONDS)
                        .build();
            }
            return hlsPatchClient;
        }
    }

    @Nullable
    private WebResourceResponse fetchAndPatchPlayerScript(
            String url,
            WebResourceRequest request,
            boolean isHlsProvider,
            int token) {
        if (isFinishing() || isDestroyed()) {
            return null;
        }
        try {
            Request.Builder reqBuilder = new Request.Builder()
                    .url(url)
                    .header("User-Agent", PLAYER_WEBVIEW_USER_AGENT)
                    .header("Accept", "*/*");
            Map<String, String> reqHeaders = request.getRequestHeaders();
            String referer = PlayerHostPolicy.getHeaderIgnoreCase(reqHeaders, "Referer");
            if ((referer == null || referer.isEmpty()) && !currentIframeUrl.isEmpty()) {
                referer = currentIframeUrl;
            }
            if (referer != null && !referer.isEmpty()) {
                reqBuilder.header("Referer", referer);
            }
            try (Response resp = getHlsPatchClient().newCall(reqBuilder.build()).execute()) {
                if (!resp.isSuccessful()) {
                    return null;
                }
                ResponseBody body = resp.body();
                if (body == null) {
                    return null;
                }
                long contentLength = body.contentLength();
                if (contentLength > MAX_HLS_PATCH_SCRIPT_BYTES) {
                    return null;
                }
                byte[] rawBytes = readBoundedBytes(body.byteStream(), MAX_HLS_PATCH_SCRIPT_BYTES);
                if (rawBytes == null || rawBytes.length == 0) {
                    return null;
                }
                String original = new String(rawBytes, StandardCharsets.UTF_8);
                String patched = isHlsProvider
                        ? PlayerHostPolicy.patchHlsProviderScript(original)
                        : PlayerHostPolicy.patchJwPlayerScript(original);
                if (patched == null) {
                    return null;
                }
                if (isHlsProvider && token == loadToken) {
                    hlsBridgeToken = token;
                }
                byte[] outBytes = patched.getBytes(StandardCharsets.UTF_8);
                Map<String, String> headersWithCors = PlayerHostPolicy.buildHlsPatchCorsHeaders(reqHeaders);
                return new WebResourceResponse(
                        "application/javascript",
                        "UTF-8",
                        200,
                        "OK",
                        headersWithCors,
                        new ByteArrayInputStream(outBytes));
            }
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static byte[] readBoundedBytes(InputStream in, int maxBytes) throws IOException {
        if (in == null) {
            return null;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxBytes, 65536));
        byte[] buffer = new byte[16384];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxBytes) {
                return null;
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private void hideCustomView() {
        if (customViewContainer != null) {
            customViewContainer.removeAllViews();
            customViewContainer.setVisibility(View.GONE);
        }
        WebChromeClient.CustomViewCallback cb = customViewCallback;
        customViewCallback = null;
        customView = null;
        if (cb != null) {
            try {
                cb.onCustomViewHidden();
            } catch (Throwable ignored) {
            }
        }
        syncWebViewFocusability();
    }

    private void destroyWebView() {
        hideCustomView();
        if (webView != null) {
            try {
                webView.removeJavascriptInterface("YanPlayerBridge");
                webView.setWebViewClient(null);
                webView.setWebChromeClient(null);
                webView.stopLoading();
                webView.loadUrl("about:blank");
                webView.clearHistory();
                if (webView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) webView.getParent()).removeView(webView);
                }
                webView.removeAllViews();
                webView.destroy();
            } catch (Throwable ignored) {
            }
            webView = null;
        }
    }

    private void recreateWebView() {
        ImageLoader.trimToHalf();
        YanRepository.trimHtmlMemoryCacheOnly();
        destroyWebView();
        if (playerRoot == null) {
            return;
        }
        WebView fresh = new WebView(this);
        fresh.setId(R.id.player_webview);
        fresh.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        fresh.setBackgroundColor(Color.BLACK);
        fresh.setFocusable(true);
        fresh.setFocusableInTouchMode(true);
        fresh.setOverScrollMode(View.OVER_SCROLL_NEVER);
        fresh.setHorizontalScrollBarEnabled(false);
        fresh.setVerticalScrollBarEnabled(false);
        playerRoot.addView(fresh, 0);
        webView = fresh;
        setupWebView();
        if (nativePlaybackActive) {
            applyNativeVideoSurfaceLayout(true);
        }
    }

    private void syncWebViewFocusability() {
        if (webView == null) {
            return;
        }
        boolean overlayVisible = (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE)
                || (loadingView != null && loadingView.getVisibility() == View.VISIBLE)
                || (errorView != null && errorView.getVisibility() == View.VISIBLE);
        boolean allowFocus = !overlayVisible && !nativePlaybackActive;
        webView.setFocusable(allowFocus);
        webView.setFocusableInTouchMode(allowFocus);
    }

    private void cancelMountTimeout() {
        if (activeMountTimeoutTask != null) {
            handler.removeCallbacks(activeMountTimeoutTask);
            activeMountTimeoutTask = null;
        }
    }

    private void cancelAutoPlayNudge() {
        if (autoPlayNudgeTask != null) {
            handler.removeCallbacks(autoPlayNudgeTask);
            autoPlayNudgeTask = null;
        }
        if (autoPlayTapFallbackTask != null) {
            handler.removeCallbacks(autoPlayTapFallbackTask);
            autoPlayTapFallbackTask = null;
        }
    }

    private void cancelTransientCallbacks(boolean clearDowngradeBanner) {
        cancelMountTimeout();
        cancelAutoPlayNudge();
        if (pendingMountReadyTask != null) {
            handler.removeCallbacks(pendingMountReadyTask);
            pendingMountReadyTask = null;
        }
        cancelNativeStartupTimeout();
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(hideFeedbackTask);
        if (txtSeekFeedback != null) {
            txtSeekFeedback.setVisibility(View.GONE);
        }
        handler.removeCallbacks(watchdogPollTask);
        if (clearDowngradeBanner) {
            handler.removeCallbacks(hideDowngradeBannerTask);
            if (txtAutoDowngradeBanner != null) {
                txtAutoDowngradeBanner.setVisibility(View.GONE);
            }
        }
    }

    private void scheduleMountTimeout(int token, long delayMs) {
        cancelMountTimeout();
        activeMountTimeoutTask = () -> {
            if (token != loadToken
                    || isFinishing()
                    || isDestroyed()
                    || playerReadySignaled
                    || playerMountHandled
                    || sawAudioStartedSinceLoad) {
                return;
            }
            failoverToNextServer(token, "Trình phát không phản hồi");
        };
        handler.postDelayed(activeMountTimeoutTask, delayMs);
    }

    private void onPlayerMountSignal(int token) {
        if (token != loadToken || isFinishing() || isDestroyed() || playerMountHandled || currentIframeUrl.isEmpty()) {
            return;
        }
        cancelMountTimeout();
        if (pendingMountReadyTask != null) {
            handler.removeCallbacks(pendingMountReadyTask);
        }
        pendingMountReadyTask = () -> onPlayerIframeReady(token);
        long mountDelay = (!forceWebViewFallbackForLoad
                && PlayerHostPolicy.isAutoplayEmbedHost(currentIframeHost)) ? 4500L : 650L;
        handler.postDelayed(pendingMountReadyTask, mountDelay);
    }

    private void cancelNativeStartupTimeout() {
        if (nativeStartupTimeoutTask != null) {
            handler.removeCallbacks(nativeStartupTimeoutTask);
            nativeStartupTimeoutTask = null;
        }
    }

    private void scheduleNativeStartupTimeout(int token) {
        cancelNativeStartupTimeout();
        nativeStartupTimeoutTask = () -> {
            nativeStartupTimeoutTask = null;
            if (token != loadToken
                    || isFinishing()
                    || isDestroyed()
                    || !nativePlaybackActive
                    || renderedFirstFrameForLoad
                    || userPausedManually) {
                return;
            }
            switchToWebViewFallback(token, "native_startup_timeout");
        };
        handler.postDelayed(nativeStartupTimeoutTask, MAX_MOUNT_TIMEOUT_MS);
    }

    private void onPlayerIframeReady(int token) {
        if (token != loadToken || isFinishing() || isDestroyed() || playerMountHandled || currentIframeUrl.isEmpty()) {
            return;
        }
        cancelMountTimeout();
        pendingMountReadyTask = null;
        playerMountHandled = true;
        if (loadingView != null && loadingView.getVisibility() != View.GONE) {
            loadingView.setVisibility(View.GONE);
            syncWebViewFocusability();
            if (hudOverlay != null && hudOverlay.getVisibility() != View.VISIBLE
                    && webView != null && webView.isFocusable()) {
                webView.requestFocus();
            }
        }
        if (queryCurrentMediaAudioActive(null)) {
            handleMediaAudioActiveDetected(token);
        }
        if (!userPausedManually) {
            isPlayingState = true;
            updatePlayPauseIcon();
        }
        startStallWatchdogIfEligible(token);
        if (userPausedManually && stallWatchdog.isActive()) {
            stallWatchdog.setUserPaused(true, SystemClock.elapsedRealtime());
        }
        if (!sawRealPlaybackSinceLoad && !userPausedManually) {
            scheduleAutoPlayNudge(token);
        }
        if (hudOverlay == null || hudOverlay.getVisibility() != View.VISIBLE) {
            showFeedback("Nhấn ▲/▼ để mở menu điều khiển");
        }
    }

    private void scheduleAutoPlayNudge(int token) {
        cancelAutoPlayNudge();
        autoPlayNudgeTask = () -> {
            autoPlayNudgeTask = null;
            if (token != loadToken || isFinishing() || isDestroyed() || currentIframeUrl.isEmpty()) {
                return;
            }
            if (sawRealPlaybackSinceLoad || userPausedManually) {
                return;
            }
            if (hlsBridgeToken == token) {
                sendBridgePlayCommand();
                scheduleCenterTapFallback(token);
                return;
            }
            if (sawAudioStartedSinceLoad || queryCurrentMediaAudioActive(null)) {
                handleMediaAudioActiveDetected(token);
                return;
            }
            dispatchAutoPlayCenterTap();
        };
        handler.postDelayed(autoPlayNudgeTask, AUTO_PLAY_NUDGE_DELAY_MS);
    }

    private void scheduleCenterTapFallback(int token) {
        if (autoPlayTapFallbackTask != null) {
            handler.removeCallbacks(autoPlayTapFallbackTask);
        }
        autoPlayTapFallbackTask = () -> {
            autoPlayTapFallbackTask = null;
            if (token != loadToken || isFinishing() || isDestroyed() || currentIframeUrl.isEmpty() || nativePlaybackActive) {
                return;
            }
            if (sawRealPlaybackSinceLoad || sawAudioStartedSinceLoad || userPausedManually || queryCurrentMediaAudioActive(null)) {
                return;
            }
            dispatchAutoPlayCenterTap();
        };
        handler.postDelayed(autoPlayTapFallbackTask, AUTO_PLAY_TAP_FALLBACK_DELAY_MS);
    }

    private void sendBridgePlayCommand() {
        if (webView == null || nativePlaybackActive) {
            return;
        }
        webView.evaluateJavascript(
                "(function(){var f=document.getElementById('p');"
                        + "if(f&&f.contentWindow){f.contentWindow.postMessage({__yanhhCmd:'play'},'*');}})()",
                null);
    }

    private void dispatchAutoPlayCenterTap() {
        View restoreFocus = null;
        if (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE) {
            restoreFocus = getCurrentFocus();
            if (restoreFocus == null && hudBtnPlayPause != null) {
                restoreFocus = hudBtnPlayPause;
                hudBtnPlayPause.requestFocus();
            }
        }
        dispatchCenterTap(restoreFocus);
    }

    private boolean isPlaybackConfirmedForWatchdog(int token) {
        if (nativePlaybackActive) {
            return renderedFirstFrameForLoad || sawRealPlaybackSinceLoad;
        }
        return hlsBridgeToken != token || sawRealPlaybackSinceLoad;
    }

    private final class PlayerJsBridge {
        @JavascriptInterface
        public void onPlayerEvent(int token, String event, boolean paused, boolean muted) {
            onPlayerEventWithProgress(token, event, paused, muted, 0d, 0d);
        }

        @JavascriptInterface
        public void onPlayerEventWithProgress(int token, String event, boolean paused, boolean muted, double curSec, double durSec) {
            if (event == null || isFinishing() || isDestroyed()) {
                return;
            }
            handler.post(() -> {
                if ("progress".equals(event)) {
                    if (token == loadToken && !nativePlaybackActive
                            && Double.isFinite(curSec) && Double.isFinite(durSec)
                            && curSec >= 3d
                            && currentEpIndex >= 0 && currentEpIndex < episodes.size()) {
                        long posMs = Math.round(curSec * 1000d);
                        long durMs = durSec > 0d ? Math.round(durSec * 1000d) : 0L;
                        store.updateHistoryProgress(seriesUrl, episodes.get(currentEpIndex).slug, posMs, durMs);
                    }
                    return;
                }
                handlePlayerBridgeEvent(token, event, paused, muted);
            });
        }

        @JavascriptInterface
        public void onNativeManifest(int token, String manifestJson) {
            if (manifestJson == null || manifestJson.isEmpty() || isFinishing() || isDestroyed()) {
                return;
            }
            handler.post(() -> handleNativeManifest(token, manifestJson));
        }

        @JavascriptInterface
        public void onFragResolved(int token, int reqId, int index, String url, String err) {
            PendingFragResolve pending = pendingFragResolves.remove(reqId);
            if (pending == null) {
                return;
            }
            if (token == loadToken && pending.loadToken == token && url != null && !url.isEmpty()) {
                if (pending.sessionToken == activeProxySessionToken) {
                    resolvedSegmentUrlCache.put(index, url);
                }
                pending.url = url;
            }
            pending.latch.countDown();
        }
    }

    private void failAllPendingResolves() {
        for (Map.Entry<Integer, PendingFragResolve> e : pendingFragResolves.entrySet()) {
            PendingFragResolve p = pendingFragResolves.remove(e.getKey());
            if (p != null) {
                p.latch.countDown();
            }
        }
    }

    private String resolveSegmentUrlBlocking(int expectedLoadToken, int sessionToken, int segmentIndex, boolean forceRefresh) {
        if (expectedLoadToken != loadToken
                || sessionToken != activeProxySessionToken
                || isFinishing()
                || isDestroyed()) {
            return null;
        }
        if (forceRefresh) {
            resolvedSegmentUrlCache.remove(segmentIndex);
        } else {
            String cached = resolvedSegmentUrlCache.get(segmentIndex);
            if (cached != null && !cached.isEmpty()) {
                return cached;
            }
        }
        if (webView == null || webViewRendererLostDuringNative) {
            return null;
        }
        final int reqId = fragResolveCounter.incrementAndGet();
        final PendingFragResolve pending = new PendingFragResolve(sessionToken, expectedLoadToken);
        pendingFragResolves.put(reqId, pending);
        boolean posted = handler.post(() -> {
            if (expectedLoadToken != loadToken
                    || sessionToken != activeProxySessionToken
                    || webView == null
                    || webViewRendererLostDuringNative
                    || isFinishing()
                    || isDestroyed()) {
                PendingFragResolve removed = pendingFragResolves.remove(reqId);
                if (removed != null) {
                    removed.latch.countDown();
                }
                return;
            }
            webView.evaluateJavascript(
                    "(function(){var f=document.getElementById('p');"
                            + "if(f&&f.contentWindow){f.contentWindow.postMessage({__yanhhResolveFrag:{id:"
                            + reqId + ",index:" + segmentIndex + "}},'*');}})()",
                    null);
        });
        if (!posted) {
            pendingFragResolves.remove(reqId);
            return null;
        }
        try {
            pending.latch.await(6500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            pendingFragResolves.remove(reqId);
        }
        if (expectedLoadToken != loadToken || sessionToken != activeProxySessionToken) {
            return null;
        }
        return pending.url;
    }

    @OptIn(markerClass = UnstableApi.class)
    private void handleNativeManifest(int token, String manifestJson) {
        if (token != loadToken
                || isFinishing()
                || isDestroyed()
                || currentIframeUrl.isEmpty()
                || forceWebViewFallbackForLoad
                || nativePlaybackActive) {
            return;
        }
        try {
            JSONObject obj = new JSONObject(manifestJson);
            int targetDuration = Math.max(1, obj.optInt("targetduration", 10));
            double totalDuration = obj.optDouble("totalduration", 0d);
            if (!Double.isFinite(totalDuration) || totalDuration < 0d) {
                totalDuration = 0d;
            }
            int startTimeSec = Math.max(0, obj.optInt("starttime", 0));
            JSONArray fragsArr = obj.optJSONArray("fragments");
            if (fragsArr == null || fragsArr.length() == 0) {
                switchToWebViewFallback(token, "Không đọc được danh sách đoạn video");
                return;
            }
            List<LocalHlsProxyServer.SegmentSpec> specs = new ArrayList<>(fragsArr.length());
            for (int i = 0; i < fragsArr.length(); i++) {
                JSONObject fObj = fragsArr.optJSONObject(i);
                if (fObj == null) {
                    continue;
                }
                double dur = fObj.optDouble("d", 10.0d);
                String fallbackUrl = fObj.optString("u", "");
                String keyMethod = fObj.optString("km", "");
                String keyUri = fObj.optString("ku", "");
                String keyIvHex = fObj.optString("kiv", "");
                boolean disc = fObj.optBoolean("disc", false);
                specs.add(new LocalHlsProxyServer.SegmentSpec(
                        specs.size(),
                        (Double.isFinite(dur) && dur > 0d) ? dur : 10.0d,
                        fallbackUrl,
                        keyMethod,
                        keyUri,
                        keyIvHex,
                        disc));
            }
            if (specs.isEmpty()) {
                switchToWebViewFallback(token, "Không đọc được danh sách đoạn video");
                return;
            }
            if (localHlsProxy == null) {
                localHlsProxy = new LocalHlsProxyServer(getNativeSegmentHttpClient());
            }
            if (localHlsProxy.getPort() <= 0) {
                localHlsProxy.start();
            }

            final int sessionToken = LocalHlsProxyServer.generateSessionToken();
            activeProxySessionToken = sessionToken;
            resolvedSegmentUrlCache.clear();
            failAllPendingResolves();

            String originHdr = null;
            try {
                Uri parsedIframe = Uri.parse(currentIframeUrl);
                if (parsedIframe.getScheme() != null && parsedIframe.getHost() != null) {
                    originHdr = parsedIframe.getScheme() + "://" + parsedIframe.getHost();
                }
            } catch (Throwable ignored) {
            }

            LocalHlsProxyServer.ManifestSession session = new LocalHlsProxyServer.ManifestSession(
                    sessionToken,
                    targetDuration,
                    specs,
                    (sessTok, segIdx, forceRefresh) -> resolveSegmentUrlBlocking(token, sessTok, segIdx, forceRefresh),
                    (sessTok, segIdx, reason) -> handler.post(() -> {
                        if (token == loadToken && sessTok == activeProxySessionToken && nativePlaybackActive) {
                            switchToWebViewFallback(token, "Đang dùng trình phát dự phòng");
                        }
                    }),
                    currentIframeUrl,
                    originHdr,
                    PLAYER_WEBVIEW_USER_AGENT
            );
            localHlsProxy.setActiveSession(session);
            String playlistUrl = localHlsProxy.getPlaylistUrl(sessionToken);
            if (playlistUrl == null || playlistUrl.isEmpty()) {
                switchToWebViewFallback(token, "Không khởi tạo được bộ phát nội bộ");
                return;
            }

            nativePlaybackActive = true;
            webViewRendererLostDuringNative = false;
            renderedFirstFrameForLoad = false;
            sawRealPlaybackSinceLoad = false;
            sawAudioStartedSinceLoad = false;
            playerReadySignaled = true;
            playerMountHandled = true;
            cancelMountTimeout();
            cancelAutoPlayNudge();
            if (pendingMountReadyTask != null) {
                handler.removeCallbacks(pendingMountReadyTask);
                pendingMountReadyTask = null;
            }

            applyNativeVideoSurfaceLayout(true);
            if (txtPlayerStatus != null && loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
                txtPlayerStatus.setText(getString(R.string.player_buffering_server, activeServerLabel));
            }

            ensureExoPlayerInitialized();
            DefaultHttpDataSource.Factory dsFactory = new DefaultHttpDataSource.Factory()
                    .setConnectTimeoutMs(8000)
                    .setReadTimeoutMs(20000)
                    .setAllowCrossProtocolRedirects(false)
                    .setUserAgent(PLAYER_WEBVIEW_USER_AGENT);
            MediaItem mediaItem = new MediaItem.Builder()
                    .setUri(playlistUrl)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build();
            HlsMediaSource hlsSource = new HlsMediaSource.Factory(dsFactory)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(mediaItem);

            long startPosMs = 0L;
            showedResumeToastForLoad = false;
            long totalDurMs = totalDuration > 0d ? Math.round(totalDuration * 1000.0d) : 0L;
            if (pendingResumePositionMs > 0L
                    && (totalDurMs <= 0L || pendingResumePositionMs < totalDurMs - 5000L)) {
                startPosMs = pendingResumePositionMs;
            } else if (currentEpIndex >= 0 && currentEpIndex < episodes.size()) {
                EpisodeItem curEp = episodes.get(currentEpIndex);
                WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
                if (hist != null && curEp.slug.equals(hist.epSlug) && hist.hasResumablePosition()
                        && (totalDurMs <= 0L || hist.positionMs < totalDurMs - 8000L)) {
                    startPosMs = hist.positionMs;
                    showedResumeToastForLoad = true;
                } else if (startTimeSec > 0 && (totalDuration <= 0d || startTimeSec < totalDuration - 5d)) {
                    startPosMs = startTimeSec * 1000L;
                }
            } else if (startTimeSec > 0 && (totalDuration <= 0d || startTimeSec < totalDuration - 5d)) {
                startPosMs = startTimeSec * 1000L;
            }
            pendingResumePositionMs = -1L;
            if (!userPausedManually) {
                isPlayingState = true;
                updatePlayPauseIcon();
            }
            exoPlayer.setMediaSource(hlsSource, startPosMs);
            exoPlayer.prepare();
            applyPlaybackSpeed(store.getPlaybackSpeed());
            exoPlayer.setPlayWhenReady(!userPausedManually);
            scheduleNativeStartupTimeout(token);
            startStallWatchdogIfEligible(token);
        } catch (Throwable t) {
            // The JS bridge already halted hls.js and hid the iframe DOM before posting the manifest,
            // so any failure here must recover via WebView fallback.
            switchToWebViewFallback(token, "Không thể mở chế độ mượt");
        }
    }

    private void switchToWebViewFallback(int expectedToken, String reason) {
        if (expectedToken != loadToken || isFinishing() || isDestroyed() || currentIframeUrl.isEmpty()) {
            return;
        }
        stopNativePlayback(false);
        forceWebViewFallbackForLoad = true;
        playerReadySignaled = false;
        pageFinishedForCurrentLoad = false;
        playerMountHandled = false;
        sawRealPlaybackSinceLoad = false;
        sawAudioStartedSinceLoad = false;
        hlsBridgeToken = -1;
        if (loadingView != null) {
            loadingView.setVisibility(View.VISIBLE);
        }
        if (txtPlayerStatus != null) {
            txtPlayerStatus.setText(getString(R.string.player_fallback_compat, reason));
        }
        syncWebViewFocusability();
        if (webView == null) {
            recreateWebView();
        }
        if (webView != null) {
            webView.stopLoading();
            loadIframeInWebView(currentIframeUrl, expectedToken);
        }
    }

    private void stopNativePlayback(boolean resetFallbackFlag) {
        activeProxySessionToken = -1;
        if (localHlsProxy != null) {
            localHlsProxy.setActiveSession(null);
        }
        resolvedSegmentUrlCache.clear();
        failAllPendingResolves();
        nativePlaybackActive = false;
        webViewRendererLostDuringNative = false;
        renderedFirstFrameForLoad = false;
        midEpisodeStallCount = 0;
        midEpisodeRebufferStartMs = -1L;
        if (rebufferingView != null) {
            rebufferingView.setVisibility(View.GONE);
        }
        if (resetFallbackFlag) {
            forceWebViewFallbackForLoad = false;
        }
        currentVideoSize = VideoSize.UNKNOWN;
        resetSurfaceFrameRateHint();
        cancelNativeStartupTimeout();
        handler.removeCallbacks(hudProgressUpdateTask);
        handler.removeCallbacks(progressSaveTask);
        handler.removeCallbacks(commitPendingSeekTask);
        handler.removeCallbacks(prefetchNextEpTask);
        seekCoalescer.reset();
        hideNextEpCountdown();
        if (exoPlayer != null) {
            try {
                exoPlayer.stop();
                exoPlayer.clearMediaItems();
            } catch (Throwable ignored) {
            }
        }
        if (framePacer != null) {
            framePacer.reset();
        }
        applyNativeVideoSurfaceLayout(false);
    }

    private void capturePositionForSameEpisodeSwitch() {
        if (!nativePlaybackActive || exoPlayer == null) {
            return;
        }
        saveCurrentPlaybackProgress();
        long pos = exoPlayer.getCurrentPosition();
        long dur = exoPlayer.getDuration();
        if (pos > 3000L && (dur <= 0L || dur == C.TIME_UNSET || pos < dur - 5000L)) {
            pendingResumePositionMs = pos;
        }
    }

    private void saveCurrentPlaybackProgress() {
        if (!nativePlaybackActive || exoPlayer == null || currentEpIndex < 0 || currentEpIndex >= episodes.size()) {
            return;
        }
        long pos = exoPlayer.getCurrentPosition();
        long dur = exoPlayer.getDuration();
        if (dur == C.TIME_UNSET || dur < 0L) {
            dur = 0L;
        }
        if (pos >= 3000L || (dur > 0L && pos >= dur - 2000L)) {
            EpisodeItem ep = episodes.get(currentEpIndex);
            store.updateHistoryProgress(seriesUrl, ep.slug, pos, dur);
        }
    }

    private void handlePlayerBridgeEvent(int token, String event, boolean paused, boolean muted) {
        if (token != loadToken || isFinishing() || isDestroyed() || currentIframeUrl.isEmpty() || nativePlaybackActive) {
            return;
        }
        if ("playing".equals(event)) {
            sawRealPlaybackSinceLoad = true;
            sawAudioStartedSinceLoad = true;
            userPausedManually = false;
            cancelAutoPlayNudge();
            cancelMountTimeout();
            if (loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
                loadingView.setVisibility(View.GONE);
                syncWebViewFocusability();
                if (hudOverlay != null && hudOverlay.getVisibility() != View.VISIBLE
                        && webView != null && webView.isFocusable()) {
                    webView.requestFocus();
                }
            }
            if (!isPlayingState) {
                isPlayingState = true;
                updatePlayPauseIcon();
            }
            if (!playerMountHandled && pendingMountReadyTask == null) {
                onPlayerIframeReady(token);
            }
            if (stallWatchdog.isActive() && watchdogLoadToken == token) {
                stallWatchdog.setUserPaused(false, SystemClock.elapsedRealtime());
                PlaybackStallWatchdog.Decision decision =
                        stallWatchdog.onAudioStateChanged(queryCurrentMediaAudioActive(null), SystemClock.elapsedRealtime());
                handleWatchdogDecision(decision, watchdogLoadToken);
            }
        } else if ("pause".equals(event) || "ended".equals(event)) {
            isPlayingState = false;
            userPausedManually = true;
            cancelAutoPlayNudge();
            updatePlayPauseIcon();
            if (stallWatchdog.isActive() && watchdogLoadToken == token) {
                stallWatchdog.setUserPaused(true, SystemClock.elapsedRealtime());
            }
            if ("ended".equals(event)) {
                if (currentEpIndex >= 0 && currentEpIndex < episodes.size()) {
                    store.markEpisodeWatched(seriesUrl, episodes.get(currentEpIndex).slug);
                }
                if (sleepTimerModeIndex >= 0 && sleepTimerModeIndex < SLEEP_TIMER_MODES.length
                        && SLEEP_TIMER_MODES[sleepTimerModeIndex] == -1) {
                    sleepTimerModeIndex = 0;
                    showFeedback("Đã dừng theo hẹn giờ hết tập");
                } else {
                    maybeShowNextEpCountdown();
                }
            }
        } else if ("waiting".equals(event)) {
            if (stallWatchdog.isActive() && watchdogLoadToken == token && sawRealPlaybackSinceLoad) {
                PlaybackStallWatchdog.Decision decision =
                        stallWatchdog.onAudioStateChanged(queryCurrentMediaAudioActive(null), SystemClock.elapsedRealtime());
                handleWatchdogDecision(decision, watchdogLoadToken);
            }
        }
    }

    private void handleMediaAudioActiveDetected(int token) {
        if (token != loadToken
                || isFinishing()
                || isDestroyed()
                || currentIframeUrl.isEmpty()
                || nativePlaybackActive
                || (!playerReadySignaled && !pageFinishedForCurrentLoad)) {
            return;
        }
        // When the HLS bridge is active, ignore pre-play silent audio (JWPlayer preload test/MSE warmup)
        // until <video> actually emits "playing".
        if (hlsBridgeToken == token && !sawRealPlaybackSinceLoad) {
            return;
        }
        sawAudioStartedSinceLoad = true;
        cancelAutoPlayNudge();
        cancelMountTimeout();
        if (loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
            loadingView.setVisibility(View.GONE);
            syncWebViewFocusability();
            if (hudOverlay != null && hudOverlay.getVisibility() != View.VISIBLE
                    && webView != null && webView.isFocusable()) {
                webView.requestFocus();
            }
        }
        if (!userPausedManually && !isPlayingState) {
            isPlayingState = true;
            updatePlayPauseIcon();
        }
        if (!playerMountHandled && !playerReadySignaled && pageFinishedForCurrentLoad && pendingMountReadyTask == null) {
            onPlayerIframeReady(token);
        }
    }

    private void startStallWatchdogIfEligible(int token) {
        stopStallWatchdog(true);
        if (!store.isAutoDowngradeOnLag() || manualPin4k) {
            return;
        }
        if (!YanParser.isUltraHdServer(servers, activeServerType)) {
            return;
        }
        ServerOption fallback = YanParser.findLowerBandwidthFallback(
                servers, activeServerType, store.isPreferDubbed(), failedServersForEpisode);
        if (fallback == null) {
            return;
        }
        watchdogLoadToken = token;
        boolean initialAudio = nativePlaybackActive
                ? (isPlaybackConfirmedForWatchdog(token) && exoPlayer != null && exoPlayer.isPlaying())
                : (isPlaybackConfirmedForWatchdog(token) && queryCurrentMediaAudioActive(null));
        stallWatchdog.start(SystemClock.elapsedRealtime(), initialAudio);
        if (!nativePlaybackActive) {
            registerAudioWatchdogCallbacks();
        }
        handler.postDelayed(watchdogPollTask, WATCHDOG_POLL_INTERVAL_MS);
    }

    private void stopStallWatchdog(boolean resetMachine) {
        handler.removeCallbacks(watchdogPollTask);
        if (resetMachine) {
            stallWatchdog.reset();
            watchdogLoadToken = -1;
        }
    }

    private void registerAudioWatchdogCallbacks() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || audioManager == null || audioCallbackRegistered) {
            return;
        }
        registerAudioCallbackApi26();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private void registerAudioCallbackApi26() {
        if (audioPlaybackCallback == null) {
            audioPlaybackCallback = new AudioManager.AudioPlaybackCallback() {
                @Override
                public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    final int token = loadToken;
                    if (nativePlaybackActive) {
                        return;
                    }
                    boolean active = queryCurrentMediaAudioActive(configs);
                    if (active && !currentIframeUrl.isEmpty() && (playerReadySignaled || pageFinishedForCurrentLoad)) {
                        handleMediaAudioActiveDetected(token);
                    }
                    if (stallWatchdog.isActive() && watchdogLoadToken == token) {
                        boolean effectiveActive = isPlaybackConfirmedForWatchdog(token) && active;
                        PlaybackStallWatchdog.Decision decision =
                                stallWatchdog.onAudioStateChanged(effectiveActive, SystemClock.elapsedRealtime());
                        handleWatchdogDecision(decision, watchdogLoadToken);
                    }
                }
            };
        }
        try {
            audioManager.registerAudioPlaybackCallback(
                    (AudioManager.AudioPlaybackCallback) audioPlaybackCallback,
                    handler);
            audioCallbackRegistered = true;
        } catch (Throwable ignored) {
            audioCallbackRegistered = false;
        }
    }

    private void unregisterAudioWatchdogCallbacks() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && audioManager != null
                && audioCallbackRegistered
                && audioPlaybackCallback != null) {
            try {
                audioManager.unregisterAudioPlaybackCallback(
                        (AudioManager.AudioPlaybackCallback) audioPlaybackCallback);
            } catch (Throwable ignored) {
            }
        }
        audioCallbackRegistered = false;
    }

    private boolean queryCurrentMediaAudioActive(@Nullable List<AudioPlaybackConfiguration> callbackConfigs) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && audioManager != null) {
            List<AudioPlaybackConfiguration> configs = callbackConfigs;
            if (configs == null) {
                try {
                    configs = audioManager.getActivePlaybackConfigurations();
                } catch (Throwable ignored) {
                    configs = null;
                }
            }
            if (configs != null) {
                return hasActiveMediaConfigApi26(configs);
            }
        }
        return audioManager != null && audioManager.isMusicActive();
    }

    @RequiresApi(api = Build.VERSION_CODES.O)
    private static boolean hasActiveMediaConfigApi26(List<AudioPlaybackConfiguration> configs) {
        for (AudioPlaybackConfiguration cfg : configs) {
            if (cfg == null) {
                continue;
            }
            AudioAttributes attrs = cfg.getAudioAttributes();
            if (attrs != null) {
                int usage = attrs.getUsage();
                if (usage == AudioAttributes.USAGE_MEDIA
                        || usage == AudioAttributes.USAGE_GAME
                        || usage == AudioAttributes.USAGE_UNKNOWN) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean handleWatchdogDecision(PlaybackStallWatchdog.Decision decision, int expectedToken) {
        if (decision == PlaybackStallWatchdog.Decision.NONE) {
            return false;
        }
        if (decision == PlaybackStallWatchdog.Decision.MONITORING_FINISHED) {
            stopStallWatchdog(true);
            return true;
        }
        stopStallWatchdog(true);
        if (expectedToken != loadToken || isFinishing() || isDestroyed() || manualPin4k || !store.isAutoDowngradeOnLag()) {
            return true;
        }
        ServerOption fallback = YanParser.findLowerBandwidthFallback(
                servers, activeServerType, store.isPreferDubbed(), failedServersForEpisode);
        if (fallback == null) {
            return true;
        }
        if (!activeServerType.isEmpty()) {
            failedServersForEpisode.add(activeServerType);
        }
        downgradedTo1080pForEpisode = true;
        capturePositionForSameEpisodeSwitch();
        String targetLabel = fallback.label.isEmpty()
                ? (fallback.dubbed ? "Thuyết minh 1080p" : fallback.type)
                : fallback.label;
        String notice = "4K quá tải trên TV — đã tự chuyển sang " + targetLabel + " mượt hơn";
        showAutoDowngradeBanner(notice);
        loadCurrentEpisode(fallback.type, false);
        return true;
    }

    private void showAutoDowngradeBanner(String message) {
        if (txtAutoDowngradeBanner == null) {
            return;
        }
        handler.removeCallbacks(hideDowngradeBannerTask);
        txtAutoDowngradeBanner.setText(message);
        txtAutoDowngradeBanner.setVisibility(View.VISIBLE);
        updateTransientBannerMargins();
        handler.postDelayed(hideDowngradeBannerTask, DOWNGRADE_BANNER_DURATION_MS);
    }

    private void updateTransientBannerMargins() {
        boolean hudVisible = hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE;
        boolean feedbackVisible = txtSeekFeedback != null && txtSeekFeedback.getVisibility() == View.VISIBLE;
        if (txtSeekFeedback != null && txtSeekFeedback.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) txtSeekFeedback.getLayoutParams();
            int targetTop = UiUtils.dp(this, hudVisible ? 92 : 34);
            if (lp.topMargin != targetTop) {
                lp.topMargin = targetTop;
                txtSeekFeedback.setLayoutParams(lp);
            }
        }
        if (txtAutoDowngradeBanner != null && txtAutoDowngradeBanner.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) txtAutoDowngradeBanner.getLayoutParams();
            int targetTop = UiUtils.dp(this, (hudVisible && feedbackVisible) ? 148 : 92);
            if (lp.topMargin != targetTop) {
                lp.topMargin = targetTop;
                txtAutoDowngradeBanner.setLayoutParams(lp);
            }
        }
    }

    private void setupHud() {
        rvHudDrawer.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        drawerAdapter = new PillAdapter((pos, item) -> {
            resetHudTimer();
            if (drawerShowingEpisodes) {
                if (pos >= 0 && pos < episodes.size()) {
                    saveCurrentPlaybackProgress();
                    currentEpIndex = pos;
                    manualPin4k = false;
                    downgradedTo1080pForEpisode = false;
                    pendingResumePositionMs = -1L;
                    servers = new ArrayList<>(initialServers);
                    dismissHudSilently();
                    loadCurrentEpisode(null, true);
                }
            } else {
                if (pos >= 0 && pos < servers.size()) {
                    ServerOption chosen = servers.get(pos);
                    // Scope manual server choice to this playback only; preserve global Thuyết minh 4K default.
                    manualPin4k = chosen.ultraHd;
                    downgradedTo1080pForEpisode = false;
                    failedServersForEpisode.remove(chosen.type);
                    capturePositionForSameEpisodeSwitch();
                    dismissHudSilently();
                    showFeedback("Đang chuyển: " + chosen.label);
                    loadCurrentEpisode(chosen.type, false);
                }
            }
        });
        rvHudDrawer.setAdapter(drawerAdapter);
        if (rvHudDrawer.getItemAnimator() instanceof androidx.recyclerview.widget.SimpleItemAnimator) {
            ((androidx.recyclerview.widget.SimpleItemAnimator) rvHudDrawer.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        updateHudAutoSmoothButton();
        updateHudAutoNextButton();
        updateHudSpeedAndFit();
        if (hudBtnAutoNext != null) {
            hudBtnAutoNext.setOnClickListener(v -> {
                resetHudTimer();
                boolean enabled = store.toggleAutoNextEpisode();
                updateHudAutoNextButton();
                showFeedback(enabled ? "Đã bật tự chuyển tập" : "Đã tắt tự chuyển tập");
            });
        }
        if (hudBtnAutoSmooth != null) {
            hudBtnAutoSmooth.setOnClickListener(v -> {
                resetHudTimer();
                boolean enabled = store.toggleAutoDowngradeOnLag();
                updateHudAutoSmoothButton();
                if (!enabled) {
                    stopStallWatchdog(true);
                    showFeedback("Đã tắt tự mượt 1080p — giữ nguyên 4K");
                } else {
                    manualPin4k = false;
                    if ((playerMountHandled || sawAudioStartedSinceLoad) && !stallWatchdog.isActive()) {
                        startStallWatchdogIfEligible(loadToken);
                        if (!isPlayingState) {
                            stallWatchdog.setUserPaused(true, SystemClock.elapsedRealtime());
                        }
                    }
                    showFeedback("Đã bật tự mượt 1080p khi 4K quá tải");
                }
            });
        }

        hudBtnBack.setOnClickListener(v -> finish());
        if (hudBtnIntroSec != null) {
            hudBtnIntroSec.setOnClickListener(v -> {
                resetHudTimer();
                int nextSec = store.cycleIntroSkipSeconds(seriesUrl);
                updateHudSpeedAndFit();
                updateDrawerUtilityButtons();
                showFeedback("Đã đặt bỏ Intro cho phim này: +" + nextSec + " giây");
            });
        }
        if (hudBtnSleep != null) {
            hudBtnSleep.setOnClickListener(v -> {
                resetHudTimer();
                cycleSleepTimer();
            });
        }
        if (hudBtnAudioBoost != null) {
            hudBtnAudioBoost.setOnClickListener(v -> {
                resetHudTimer();
                int db = store.cycleAudioBoostDb();
                applyAudioBoost(db);
                updateDrawerUtilityButtons();
                updateHudTelemetry();
                showFeedback(WatchStore.formatAudioBoostLabel(db));
            });
        }
        if (hudBtnSkipIntro != null) {
            hudBtnSkipIntro.setOnClickListener(v -> {
                resetHudTimer();
                skipIntro();
            });
        }
        if (hudBtnSpeed != null) {
            hudBtnSpeed.setOnClickListener(v -> {
                resetHudTimer();
                float next = store.cyclePlaybackSpeed();
                applyPlaybackSpeed(next);
                updateHudSpeedAndFit();
                showFeedback("Tốc độ: " + WatchStore.formatPlaybackSpeed(next));
            });
        }
        if (hudBtnFit != null) {
            hudBtnFit.setOnClickListener(v -> {
                resetHudTimer();
                int nextMode = store.cycleVideoFitMode();
                updateSurfaceAspectRatio();
                updateHudSpeedAndFit();
                showFeedback("Khung hình: " + WatchStore.getVideoFitLabel(nextMode));
            });
        }
        if (btnNextEpNow != null) {
            btnNextEpNow.setOnClickListener(v -> {
                hideNextEpCountdown();
                playNextEpisode();
            });
        }
        if (btnNextEpCancel != null) {
            btnNextEpCancel.setOnClickListener(v -> {
                hideNextEpCountdown();
                showFeedback("Đã hủy tự chuyển tập");
            });
        }
        hudBtnReload.setOnClickListener(v -> {
            String reloadType = activeServerType;
            if (!reloadType.isEmpty()) {
                failedServersForEpisode.remove(reloadType);
            }
            capturePositionForSameEpisodeSwitch();
            dismissHudSilently();
            loadCurrentEpisode(reloadType, false);
        });
        hudBtnPrevEp.setOnClickListener(v -> playPreviousEpisode());
        hudBtnNextEp.setOnClickListener(v -> playNextEpisode());
        hudBtnSeekBack.setOnClickListener(v -> {
            resetHudTimer();
            sendSeekKey(false, v);
        });
        hudBtnSeekFwd.setOnClickListener(v -> {
            resetHudTimer();
            sendSeekKey(true, v);
        });
        hudBtnPlayPause.setOnClickListener(v -> {
            resetHudTimer();
            togglePlayPause(v);
        });
        hudBtnEpisodes.setOnClickListener(v -> {
            resetHudTimer();
            toggleDrawer(true);
        });
        hudBtnServers.setOnClickListener(v -> {
            resetHudTimer();
            toggleDrawer(false);
        });

        btnRetry.setOnClickListener(v -> {
            manualPin4k = false;
            downgradedTo1080pForEpisode = false;
            loadCurrentEpisode(null, true);
        });
        btnSwitchServerErr.setOnClickListener(v -> {
            errorView.setVisibility(View.GONE);
            if (servers.isEmpty()) {
                servers = new ArrayList<>(YanParser.DEFAULT_SERVERS);
            }
            showHud();
            toggleDrawer(false);
        });
        btnBackErr.setOnClickListener(v -> finish());

        View[] focusables = {
                hudBtnBack, hudBtnSkipIntro, hudBtnReload, hudBtnPrevEp, hudBtnSeekBack, hudBtnPlayPause,
                hudBtnSeekFwd, hudBtnNextEp, hudBtnSpeed, hudBtnFit, hudBtnEpisodes, hudBtnServers,
                hudBtnIntroSec, hudBtnSleep, hudBtnAudioBoost,
                hudBtnAutoNext, hudBtnAutoSmooth, btnNextEpNow, btnNextEpCancel,
                btnRetry, btnSwitchServerErr, btnBackErr
        };
        for (View fv : focusables) {
            if (fv == null) continue;
            fv.setOnFocusChangeListener((v, f) -> {
                if (f) resetHudTimer();
                UiUtils.applyFocusScale(v, f, 1.05f);
            });
        }
    }

    private void loadCurrentEpisode(@Nullable String overrideServerType, boolean resetFailed) {
        if (episodes.isEmpty()) {
            showError("Không có tập phim nào để phát.");
            return;
        }
        if (resetFailed) {
            downgradedTo1080pForEpisode = false;
            failedServersForEpisode.clear();
            pendingResumePositionMs = -1L;
        }
        final int token = ++loadToken;
        hlsBridgeToken = -1;
        currentIframeUrl = "";
        currentIframeHost = "";
        playerReadySignaled = false;
        pageFinishedForCurrentLoad = false;
        playerMountHandled = false;
        sawRealPlaybackSinceLoad = false;
        sawAudioStartedSinceLoad = false;
        userPausedManually = false;
        EpisodeItem ep = episodes.get(currentEpIndex);
        String epPostId = !ep.postId.isEmpty() ? ep.postId : postId;
        String preferred = (overrideServerType != null && !overrideServerType.isEmpty())
                ? overrideServerType
                : store.getPreferredServerType();

        stopStallWatchdog(true);
        unregisterAudioWatchdogCallbacks();
        cancelTransientCallbacks(resetFailed);
        stopNativePlayback(true);
        hideCustomView();
        isPlayingState = false;
        updatePlayPauseIcon();
        if (webView == null) {
            recreateWebView();
        } else {
            webView.stopLoading();
            webView.loadUrl("about:blank");
        }
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        txtPlayerError.setText("");
        syncWebViewFocusability();
        if (resetFailed) {
            txtPlayerStatus.setText(getString(R.string.player_loading_ep, ep.title));
        } else if (overrideServerType != null && !overrideServerType.isEmpty()) {
            txtPlayerStatus.setText(R.string.player_switching_server);
        }
        hudTitle.setText(getString(
                R.string.player_hud_title_format,
                seriesTitle != null ? seriesTitle : getString(R.string.app_name),
                ep.title));

        boolean effectivePrefer4k = store.isPrefer4k() && !downgradedTo1080pForEpisode;
        if (activeResolveHandle != null) {
            activeResolveHandle.cancel();
        }
        activeResolveHandle = repo.resolveEpisodeEmbed(
                epPostId,
                ep.slug,
                ep.url,
                preferred,
                store.isPreferDubbed(),
                effectivePrefer4k,
                servers,
                failedServersForEpisode,
                new YanRepository.Callback<YanRepository.EmbedResult>() {
                    @Override
                    public void onSuccess(YanRepository.EmbedResult result) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        if (!result.servers.isEmpty()) {
                            servers = new ArrayList<>(result.servers);
                        } else if (servers.isEmpty()) {
                            servers = new ArrayList<>(YanParser.DEFAULT_SERVERS);
                        }
                        for (String tried : result.attemptedTypes) {
                            if (tried != null && !tried.equals(result.serverType)) {
                                failedServersForEpisode.add(tried);
                            }
                        }
                        activeServerType = result.serverType;
                        activeServerLabel = result.serverLabel;
                        currentIframeUrl = result.iframeUrl;
                        Uri u = Uri.parse(result.iframeUrl);
                        currentIframeHost = u.getHost() != null
                                ? u.getHost().toLowerCase(Locale.ROOT)
                                : PlayerHostPolicy.extractHost(result.iframeUrl);

                        txtPlayerStatus.setText(getString(R.string.player_connecting_server, activeServerLabel));
                        hudSubtitle.setText(getString(
                                R.string.player_hud_subtitle_format,
                                activeServerLabel,
                                currentEpIndex + 1,
                                episodes.size()));

                        store.saveHistory(new WatchHistoryItem(
                                epPostId,
                                seriesUrl,
                                seriesTitle,
                                seriesPoster,
                                ep.slug,
                                ep.title,
                                ep.url,
                                activeServerType,
                                System.currentTimeMillis()
                        ));

                        loadIframeInWebView(result.iframeUrl, token);
                    }

                    @Override
                    public void onError(String message) {
                        if (token != loadToken || isFinishing() || isDestroyed()) return;
                        showError(message);
                    }
                });
    }

    private void failoverToNextServer(int expectedToken, String reason) {
        if (expectedToken != loadToken || isFinishing() || isDestroyed()) {
            return;
        }
        if (!activeServerType.isEmpty()) {
            failedServersForEpisode.add(activeServerType);
        }
        List<ServerOption> remaining = YanParser.buildRemainingCandidateOrder(
                servers,
                store.getPreferredServerType(),
                store.isPreferDubbed(),
                store.isPrefer4k() && !downgradedTo1080pForEpisode,
                failedServersForEpisode);
        if (remaining.isEmpty()) {
            showError("Tất cả nguồn phát cho tập này đều lỗi (" + reason + "). Nhấn Đổi Server hoặc Thử lại.");
            return;
        }
        String failedLabel = activeServerLabel.isEmpty() ? activeServerType : activeServerLabel;
        capturePositionForSameEpisodeSwitch();
        txtPlayerStatus.setText(getString(R.string.player_server_failed_switching, failedLabel, reason));
        loadCurrentEpisode(null, false);
    }

    private void loadIframeInWebView(String iframeSrc, int token) {
        if (!PlayerHostPolicy.isHttpOrHttpsUrl(iframeSrc)) {
            failoverToNextServer(token, "URL nhúng không hợp lệ");
            return;
        }
        scheduleMountTimeout(token, MAX_MOUNT_TIMEOUT_MS);
        registerAudioWatchdogCallbacks();
        String safeSrc = PlayerHostPolicy.escapeHtmlAttr(iframeSrc);
        boolean allowNativeHook = !forceWebViewFallbackForLoad
                && PlayerHostPolicy.isAutoplayEmbedHost(currentIframeHost);
        String iframeName = allowNativeHook ? "yanhhNative" : "yanhhWebView";
        String html = "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<link rel='icon' href='data:,'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body,iframe{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#000;border:0;display:block}</style></head>"
                + "<body><iframe id='p' name='" + iframeName + "' src=\"" + safeSrc + "\" "
                + "referrerPolicy='unsafe-url' scrolling='no' frameborder='0' "
                + "allow='autoplay; fullscreen; encrypted-media' allowfullscreen onload='this.focus()'></iframe>"
                + "<script>(function(){var f=document.getElementById('p');"
                + "window.addEventListener('message',function(e){"
                + "if(!f||!e||e.source!==f.contentWindow||!e.data||!window.YanPlayerBridge)return;"
                + "if(e.data.__yanhhNativeManifest){try{window.YanPlayerBridge.onNativeManifest("
                + token + ",JSON.stringify(e.data.__yanhhNativeManifest));}catch(_){}return;}"
                + "if(e.data.__yanhhFragResolved){var r=e.data.__yanhhFragResolved;"
                + "try{window.YanPlayerBridge.onFragResolved("
                + token + ",Number(r.id||0),Number(r.index||0),String(r.url||''),String(r.err||''));}catch(_){}return;}"
                + "if(e.data.__yanhhEvt){try{window.YanPlayerBridge.onPlayerEventWithProgress("
                + token + ",String(e.data.__yanhhEvt),!!e.data.paused,!!e.data.muted,Number(e.data.t||0),Number(e.data.d||0));}catch(_){}}"
                + "});})();</script></body></html>";
        webView.loadDataWithBaseURL(YanParser.getBaseUrl() + "/", html, "text/html", "utf-8", null);
    }

    private void playPreviousEpisode() {
        if (currentEpIndex > 0) {
            saveCurrentPlaybackProgress();
            hideNextEpCountdown();
            currentEpIndex--;
            manualPin4k = false;
            downgradedTo1080pForEpisode = false;
            pendingResumePositionMs = -1L;
            servers = new ArrayList<>(initialServers);
            dismissHudSilently();
            loadCurrentEpisode(null, true);
        } else {
            showFeedback("Đang ở tập đầu tiên");
        }
    }

    private void playNextEpisode() {
        if (currentEpIndex + 1 < episodes.size()) {
            saveCurrentPlaybackProgress();
            hideNextEpCountdown();
            currentEpIndex++;
            manualPin4k = false;
            downgradedTo1080pForEpisode = false;
            pendingResumePositionMs = -1L;
            servers = new ArrayList<>(initialServers);
            dismissHudSilently();
            loadCurrentEpisode(null, true);
        } else {
            showFeedback("Đã đến tập mới nhất");
        }
    }

    private void maybeShowNextEpCountdown() {
        if (nextEpOverlay == null || store == null || !store.isAutoNextEpisode()) {
            return;
        }
        int nextIdx = currentEpIndex + 1;
        if (nextIdx >= episodes.size()) {
            return;
        }
        dismissHudSilently();
        EpisodeItem next = episodes.get(nextIdx);
        nextEpCountdownRemaining = NEXT_EP_COUNTDOWN_SECONDS;
        if (txtNextEpTitle != null) {
            txtNextEpTitle.setText(next.title);
        }
        updateNextEpCountdownText();
        nextEpOverlay.setVisibility(View.VISIBLE);
        if (btnNextEpNow != null) {
            btnNextEpNow.requestFocus();
        }
        handler.removeCallbacks(nextEpCountdownTask);
        handler.postDelayed(nextEpCountdownTask, 1000L);
    }

    private void updateNextEpCountdownText() {
        if (txtNextEpCountdown != null) {
            txtNextEpCountdown.setText(getResources().getQuantityString(
                    R.plurals.player_next_ep_countdown,
                    nextEpCountdownRemaining,
                    nextEpCountdownRemaining));
        }
    }

    private void hideNextEpCountdown() {
        handler.removeCallbacks(nextEpCountdownTask);
        if (nextEpOverlay != null) {
            nextEpOverlay.setVisibility(View.GONE);
        }
    }

    private void applyPlaybackSpeed(float speed) {
        if (exoPlayer != null) {
            try {
                exoPlayer.setPlaybackSpeed(speed);
            } catch (Throwable ignored) {
            }
        }
    }

    private void updateHudSpeedAndFit() {
        if (store == null) return;
        if (hudBtnSpeed != null) {
            hudBtnSpeed.setVisibility(nativePlaybackActive ? View.VISIBLE : View.GONE);
            float spd = store.getPlaybackSpeed();
            hudBtnSpeed.setText(WatchStore.formatPlaybackSpeed(spd));
            hudBtnSpeed.setTextColor(getResources().getColor(
                    Math.abs(spd - 1.0f) > 0.01f ? R.color.accent_gold : R.color.text_primary,
                    getTheme()));
        }
        if (hudBtnFit != null) {
            hudBtnFit.setVisibility(nativePlaybackActive ? View.VISIBLE : View.GONE);
            hudBtnFit.setText(WatchStore.getVideoFitLabel(store.getVideoFitMode()));
        }
        if (hudBtnSkipIntro != null) {
            hudBtnSkipIntro.setVisibility(nativePlaybackActive ? View.VISIBLE : View.GONE);
            if (txtHudSkipIntro != null) {
                txtHudSkipIntro.setText(getString(R.string.player_skip_intro_fmt, store.getIntroSkipSeconds(seriesUrl)));
            }
        }
        updateDrawerUtilityButtons();
    }

    private void cycleSleepTimer() {
        sleepTimerModeIndex = (sleepTimerModeIndex + 1) % SLEEP_TIMER_MODES.length;
        int mode = SLEEP_TIMER_MODES[sleepTimerModeIndex];
        handler.removeCallbacks(sleepTimerCheckTask);
        if (mode > 0) {
            sleepTimerEndElapsedMs = SystemClock.elapsedRealtime() + (mode * 60_000L);
            handler.postDelayed(sleepTimerCheckTask, 15_000L);
            showFeedback("Hẹn tắt sau " + mode + " phút");
        } else if (mode == -1) {
            sleepTimerEndElapsedMs = -1L;
            showFeedback("Hẹn tắt khi hết tập hiện tại");
        } else {
            sleepTimerEndElapsedMs = -1L;
            showFeedback("Đã tắt hẹn giờ ngủ");
        }
        updateDrawerUtilityButtons();
        updateHudTelemetry();
    }

    private String getSleepTimerLabel() {
        int mode = SLEEP_TIMER_MODES[sleepTimerModeIndex];
        if (mode == -1) return getString(R.string.player_sleep_end_ep);
        if (mode <= 0) return getString(R.string.player_sleep_off);
        if (sleepTimerEndElapsedMs > 0L) {
            long remMin = Math.max(1L, (sleepTimerEndElapsedMs - SystemClock.elapsedRealtime() + 59_999L) / 60_000L);
            return getString(R.string.player_sleep_min_fmt, remMin);
        }
        return getString(R.string.player_sleep_min_fmt, mode);
    }

    private void updateDrawerUtilityButtons() {
        if (hudBtnIntroSec != null) {
            hudBtnIntroSec.setText(getString(R.string.player_intro_sec_fmt, store.getIntroSkipSeconds(seriesUrl)));
        }
        if (hudBtnSleep != null) {
            hudBtnSleep.setText(getSleepTimerLabel());
            hudBtnSleep.setTextColor(getResources().getColor(
                    SLEEP_TIMER_MODES[sleepTimerModeIndex] != 0 ? R.color.accent_gold : R.color.text_primary,
                    getTheme()));
        }
        if (hudBtnAudioBoost != null) {
            int db = store.getAudioBoostDb();
            hudBtnAudioBoost.setText(WatchStore.formatAudioBoostLabel(db));
            hudBtnAudioBoost.setTextColor(getResources().getColor(
                    db > 0 ? R.color.accent_gold : R.color.text_primary,
                    getTheme()));
        }
    }

    private void updateHudClock() {
        if (txtHudClock != null) {
            txtHudClock.setText(UiUtils.formatCurrentWallClock());
        }
    }

    @OptIn(markerClass = UnstableApi.class)
    private void updateHudTelemetry() {
        if (txtHudTelemetry == null) return;
        if (!nativePlaybackActive || exoPlayer == null) {
            txtHudTelemetry.setVisibility(View.VISIBLE);
            txtHudTelemetry.setText(R.string.player_compat_badge);
            return;
        }
        Format vf = exoPlayer.getVideoFormat();
        int h = currentVideoSize.height > 0 ? currentVideoSize.height : (vf != null ? vf.height : 0);
        float fps = (vf != null && vf.frameRate > 0f) ? vf.frameRate : 0f;
        StringBuilder sb = new StringBuilder();
        if (h >= 2000) sb.append("4K");
        else if (h >= 1000) sb.append("1080p");
        else if (h >= 700) sb.append("720p");
        else if (h > 0) sb.append(h).append("p");
        else sb.append("HWC");
        if (fps >= 10f) {
            sb.append(" • ").append(Math.round(fps)).append("fps");
        }
        long dur = exoPlayer.getDuration();
        long pos = Math.max(0L, exoPlayer.getCurrentPosition());
        long buf = Math.max(pos, exoPlayer.getBufferedPosition());
        if (buf > pos + 500L) {
            sb.append(" • Đệm ").append((buf - pos) / 1000L).append("s");
        }
        if (dur > 0L && dur != C.TIME_UNSET && !isPlayingState) {
            String rem = UiUtils.formatRemainingMs(pos, dur);
            if (!rem.isEmpty()) sb.append(" • ").append(rem);
        }
        int boostDb = store.getAudioBoostDb();
        if (boostDb > 0) {
            sb.append(" • +").append(boostDb).append("dB");
        }
        if (SLEEP_TIMER_MODES[sleepTimerModeIndex] != 0) {
            sb.append(" • ").append(SLEEP_TIMER_MODES[sleepTimerModeIndex] == -1 ? "Hết tập" : (SLEEP_TIMER_MODES[sleepTimerModeIndex] + "p"));
        }
        txtHudTelemetry.setVisibility(View.VISIBLE);
        txtHudTelemetry.setText(sb.toString());
    }

    private void skipIntro() {
        if (!nativePlaybackActive || exoPlayer == null) {
            showFeedback("Chỉ hỗ trợ ở trình phát mượt");
            return;
        }
        int skipSec = store.getIntroSkipSeconds(seriesUrl);
        long dur = exoPlayer.getDuration();
        long cur = Math.max(0L, exoPlayer.getCurrentPosition());
        long target = cur + (skipSec * 1000L);
        if (dur > 0L && dur != C.TIME_UNSET) {
            target = Math.min(target, Math.max(0L, dur - 2000L));
        }
        exoPlayer.seekTo(target);
        updateHudProgress();
        showFeedback("Đã bỏ qua Intro (+" + skipSec + "s) → " + UiUtils.formatClockMs(target));
    }

    private void updateHudAutoSmoothButton() {
        if (txtHudAutoSmooth != null) {
            txtHudAutoSmooth.setText(store.getAutoDowngradeLabel());
            txtHudAutoSmooth.setTextColor(getResources().getColor(
                    store.isAutoDowngradeOnLag() ? R.color.accent_gold : R.color.text_secondary,
                    getTheme()));
        }
    }

    private void updateHudAutoNextButton() {
        if (txtHudAutoNext != null) {
            txtHudAutoNext.setText(store.getAutoNextLabel());
            txtHudAutoNext.setTextColor(getResources().getColor(
                    store.isAutoNextEpisode() ? R.color.accent_gold : R.color.text_secondary,
                    getTheme()));
        }
    }

    private void toggleDrawer(boolean showEpisodes) {
        if (hudDrawer.getVisibility() == View.VISIBLE && drawerShowingEpisodes == showEpisodes) {
            hudDrawer.setVisibility(View.GONE);
            View targetBtn = showEpisodes ? hudBtnEpisodes : hudBtnServers;
            if (targetBtn != null) targetBtn.requestFocus();
            return;
        }
        drawerShowingEpisodes = showEpisodes;
        hudDrawer.setVisibility(View.VISIBLE);
        if (hudBtnAutoSmooth != null) {
            hudBtnAutoSmooth.setVisibility(showEpisodes ? View.GONE : View.VISIBLE);
            if (!showEpisodes) {
                updateHudAutoSmoothButton();
            }
        }
        if (hudBtnAutoNext != null) {
            hudBtnAutoNext.setVisibility(showEpisodes ? View.GONE : View.VISIBLE);
            if (!showEpisodes) {
                updateHudAutoNextButton();
            }
        }
        if (hudBtnIntroSec != null) {
            hudBtnIntroSec.setVisibility(showEpisodes ? View.GONE : View.VISIBLE);
        }
        if (hudBtnSleep != null) {
            hudBtnSleep.setVisibility(showEpisodes ? View.GONE : View.VISIBLE);
        }
        if (hudBtnAudioBoost != null) {
            hudBtnAudioBoost.setVisibility(showEpisodes ? View.GONE : View.VISIBLE);
        }
        if (!showEpisodes) {
            updateDrawerUtilityButtons();
        }
        List<PillAdapter.PillItem> items = new ArrayList<>();
        int selected = 0;
        if (showEpisodes) {
            hudDrawerTitle.setText(R.string.player_pick_ep_title);
            for (int i = 0; i < episodes.size(); i++) {
                EpisodeItem ep = episodes.get(i);
                items.add(new PillAdapter.PillItem(ep.slug, ep.title));
            }
            selected = currentEpIndex;
        } else {
            hudDrawerTitle.setText(R.string.player_pick_server_title);
            for (int i = 0; i < servers.size(); i++) {
                ServerOption s = servers.get(i);
                items.add(new PillAdapter.PillItem(s.type, s.label));
                if (s.type.equals(activeServerType)) {
                    selected = i;
                }
            }
        }
        drawerAdapter.submitList(items, selected);
        if (!items.isEmpty()) {
            final int targetPos = Math.max(0, Math.min(selected, items.size() - 1));
            RecyclerView.LayoutManager lm = rvHudDrawer.getLayoutManager();
            if (lm instanceof LinearLayoutManager) {
                ((LinearLayoutManager) lm).scrollToPositionWithOffset(targetPos, UiUtils.dp(this, 24));
            } else {
                rvHudDrawer.scrollToPosition(targetPos);
            }
            rvHudDrawer.post(() -> {
                RecyclerView.ViewHolder vh = rvHudDrawer.findViewHolderForAdapterPosition(targetPos);
                if (vh != null) {
                    vh.itemView.requestFocus();
                } else {
                    rvHudDrawer.scrollToPosition(targetPos);
                    rvHudDrawer.post(() -> {
                        RecyclerView.ViewHolder vh2 = rvHudDrawer.findViewHolderForAdapterPosition(targetPos);
                        if (vh2 != null) {
                            vh2.itemView.requestFocus();
                        } else {
                            rvHudDrawer.requestFocus();
                        }
                    });
                }
            });
        } else {
            rvHudDrawer.requestFocus();
        }
    }

    private void showHud() {
        hudOverlay.setVisibility(View.VISIBLE);
        hudDrawer.setVisibility(View.GONE);
        updateTransientBannerMargins();
        syncWebViewFocusability();
        updateHudSpeedAndFit();
        updateHudTelemetry();
        updateHudClock();
        updateHudProgress();
        handler.removeCallbacks(hudProgressUpdateTask);
        if (nativePlaybackActive) {
            handler.postDelayed(hudProgressUpdateTask, 500L);
        }
        hudBtnPlayPause.requestFocus();
        resetHudTimer();
    }

    private void dismissHudSilently() {
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(hudProgressUpdateTask);
        hudOverlay.setVisibility(View.GONE);
        hudDrawer.setVisibility(View.GONE);
        updateTransientBannerMargins();
        txtPlayerError.setText("");
    }

    private void hideHud() {
        handler.removeCallbacks(hideHudTask);
        handler.removeCallbacks(hudProgressUpdateTask);
        hudOverlay.setVisibility(View.GONE);
        hudDrawer.setVisibility(View.GONE);
        updateTransientBannerMargins();
        if (currentIframeUrl.isEmpty() && loadingView.getVisibility() != View.VISIBLE && !txtPlayerError.getText().toString().isEmpty()) {
            errorView.setVisibility(View.VISIBLE);
            syncWebViewFocusability();
            btnSwitchServerErr.requestFocus();
            return;
        }
        syncWebViewFocusability();
        if (!nativePlaybackActive && webView != null && webView.isFocusable()) {
            webView.requestFocus();
        }
    }

    private void updateHudProgress() {
        if (hudProgressRow == null || hudProgressBar == null || txtHudTimePos == null || txtHudTimeDur == null) {
            return;
        }
        if (!nativePlaybackActive || exoPlayer == null) {
            hudProgressRow.setVisibility(View.GONE);
            return;
        }
        long durMs = exoPlayer.getDuration();
        if (durMs <= 0L || durMs == C.TIME_UNSET) {
            hudProgressRow.setVisibility(View.GONE);
            return;
        }
        long posMs = Math.max(0L, Math.min(durMs, exoPlayer.getCurrentPosition()));
        long bufMs = Math.max(posMs, Math.min(durMs, exoPlayer.getBufferedPosition()));
        int prog = (int) Math.min(1000L, (posMs * 1000L) / durMs);
        int secProg = (int) Math.min(1000L, (bufMs * 1000L) / durMs);
        hudProgressRow.setVisibility(View.VISIBLE);
        hudProgressBar.setProgress(prog);
        hudProgressBar.setSecondaryProgress(secProg);
        txtHudTimePos.setText(UiUtils.formatClockMs(posMs));
        txtHudTimeDur.setText(UiUtils.formatClockMs(durMs));
    }

    private void resetHudTimer() {
        handler.removeCallbacks(hideHudTask);
        // Keep HUD visible while paused so viewers can read episode info & remaining time
        if (isPlayingState) {
            handler.postDelayed(hideHudTask, 6500L);
        }
    }

    private void togglePlayPause(@Nullable View restoreFocusView) {
        cancelAutoPlayNudge();
        if (nativePlaybackActive && exoPlayer != null) {
            boolean nextPlay;
            if (exoPlayer.getPlaybackState() == Player.STATE_ENDED) {
                hideNextEpCountdown();
                exoPlayer.seekTo(0L);
                nextPlay = true;
            } else {
                nextPlay = !exoPlayer.getPlayWhenReady();
            }
            exoPlayer.setPlayWhenReady(nextPlay);
            isPlayingState = nextPlay;
            userPausedManually = !nextPlay;
            stallWatchdog.setUserPaused(!nextPlay, SystemClock.elapsedRealtime());
            updatePlayPauseIcon();
            updateHudProgress();
            updateHudTelemetry();
            if (nextPlay) {
                if (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE) {
                    resetHudTimer();
                }
                showFeedback("Đang phát");
            } else {
                handler.removeCallbacks(hideHudTask);
                String rem = UiUtils.formatRemainingMs(exoPlayer.getCurrentPosition(), exoPlayer.getDuration());
                showFeedback(rem.isEmpty() ? "Tạm dừng" : ("Tạm dừng  •  " + rem));
            }
            return;
        }
        dispatchCenterTap(restoreFocusView);
        isPlayingState = !isPlayingState;
        userPausedManually = !isPlayingState;
        stallWatchdog.setUserPaused(!isPlayingState, SystemClock.elapsedRealtime());
        updatePlayPauseIcon();
        showFeedback(isPlayingState ? "Đang phát" : "Tạm dừng");
    }

    private void updatePlayPauseIcon() {
        if (hudIconPlayPause != null) {
            hudIconPlayPause.setImageResource(isPlayingState ? R.drawable.ic_pause : R.drawable.ic_play);
        }
    }

    private void dispatchCenterTap(@Nullable View restoreFocusView) {
        if (webView == null) return;
        int w = webView.getWidth();
        int h = webView.getHeight();
        if (w <= 0 || h <= 0) return;
        float x = w / 2f;
        float y = h / 2f;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 45, MotionEvent.ACTION_UP, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        boolean restoreTouchFocusable = false;
        if (restoreFocusView == null) {
            webView.requestFocus();
        } else if (webView.isFocusableInTouchMode()) {
            webView.setFocusableInTouchMode(false);
            restoreTouchFocusable = true;
        }
        webView.dispatchTouchEvent(down);
        webView.dispatchTouchEvent(up);
        if (restoreTouchFocusable) {
            webView.setFocusableInTouchMode(true);
        }
        down.recycle();
        up.recycle();
    }

    private void sendSeekKey(boolean forward, @Nullable View restoreFocusView) {
        if (nativePlaybackActive && exoPlayer != null) {
            long dur = exoPlayer.getDuration();
            long safeDur = (dur > 0L && dur != C.TIME_UNSET) ? dur : 0L;
            long target = seekCoalescer.step(exoPlayer.getCurrentPosition(), safeDur, forward);
            long deltaSec = seekCoalescer.getDeltaMs() / 1000L;
            String sign = deltaSec >= 0L ? "+" : "";
            String durLabel = safeDur > 0L ? (" / " + UiUtils.formatClockMs(safeDur)) : "";
            if (hudProgressBar != null && safeDur > 0L) {
                hudProgressBar.setProgress((int) Math.min(1000L, (target * 1000L) / safeDur));
            }
            if (txtHudTimePos != null) {
                txtHudTimePos.setText(UiUtils.formatClockMs(target));
            }
            showFeedback(UiUtils.formatClockMs(target) + durLabel + "  (" + sign + deltaSec + "s)");
            handler.removeCallbacks(commitPendingSeekTask);
            handler.postDelayed(commitPendingSeekTask, SEEK_COMMIT_DELAY_MS);
            return;
        }
        if (webView == null) return;
        if (restoreFocusView == null) {
            webView.requestFocus();
        }
        int code = forward ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        long now = SystemClock.uptimeMillis();
        webView.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        webView.dispatchKeyEvent(new KeyEvent(now, now + 30, KeyEvent.ACTION_UP, code, 0));
        showFeedback(forward ? "+5 giây" : "-5 giây");
    }

    private void commitPendingSeek() {
        if (!nativePlaybackActive || exoPlayer == null || !seekCoalescer.hasPendingSeek()) {
            seekCoalescer.reset();
            return;
        }
        long dur = exoPlayer.getDuration();
        long safeDur = (dur > 0L && dur != C.TIME_UNSET) ? dur : 0L;
        long target = seekCoalescer.consumeTarget(safeDur);
        if (target >= 0L) {
            exoPlayer.seekTo(target);
        }
        updateHudProgress();
    }

    private void showFeedback(String msg) {
        handler.removeCallbacks(hideFeedbackTask);
        txtSeekFeedback.setText(msg);
        txtSeekFeedback.setVisibility(View.VISIBLE);
        updateTransientBannerMargins();
        handler.postDelayed(hideFeedbackTask, 1800L);
    }

    private void showError(String msg) {
        ++loadToken;
        hlsBridgeToken = -1;
        currentIframeUrl = "";
        currentIframeHost = "";
        playerReadySignaled = false;
        pageFinishedForCurrentLoad = false;
        playerMountHandled = false;
        sawRealPlaybackSinceLoad = false;
        sawAudioStartedSinceLoad = false;
        userPausedManually = false;
        stopStallWatchdog(true);
        unregisterAudioWatchdogCallbacks();
        cancelTransientCallbacks(true);
        stopNativePlayback(true);
        hideCustomView();
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
        }
        loadingView.setVisibility(View.GONE);
        hudOverlay.setVisibility(View.GONE);
        hudDrawer.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        syncWebViewFocusability();
        txtPlayerError.setText(msg);
        btnRetry.requestFocus();
    }

    private static boolean isMediaControlKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_STOP
                || keyCode == KeyEvent.KEYCODE_SPACE
                || keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
                || keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT
                || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN;
    }

    private static boolean isSystemPassthroughKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
                || keyCode == KeyEvent.KEYCODE_HOME
                || keyCode == KeyEvent.KEYCODE_POWER;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (errorView.getVisibility() == View.VISIBLE) {
            return super.dispatchKeyEvent(event);
        }

        int keyCode = event.getKeyCode();
        boolean isDown = event.getAction() == KeyEvent.ACTION_DOWN;

        if (keyCode == KeyEvent.KEYCODE_BACK && isDown) {
            if (nextEpOverlay != null && nextEpOverlay.getVisibility() == View.VISIBLE) {
                hideNextEpCountdown();
                showFeedback("Đã hủy tự chuyển tập");
                return true;
            }
            if (hudDrawer.getVisibility() == View.VISIBLE) {
                hudDrawer.setVisibility(View.GONE);
                View restoreBtn = drawerShowingEpisodes ? hudBtnEpisodes : hudBtnServers;
                if (restoreBtn != null) {
                    restoreBtn.requestFocus();
                } else {
                    hudBtnPlayPause.requestFocus();
                }
                return true;
            }
            if (hudOverlay.getVisibility() == View.VISIBLE) {
                hideHud();
                return true;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastBackPressedMs <= DOUBLE_BACK_EXIT_MS) {
                finish();
            } else {
                lastBackPressedMs = now;
                showFeedback("Nhấn Back lần nữa để thoát trình phát");
            }
            return true;
        }

        // Allow opening AND navigating HUD/server drawer even during slow loading so viewers are never trapped
        if (loadingView != null && loadingView.getVisibility() == View.VISIBLE) {
            if (isSystemPassthroughKey(keyCode)) {
                return super.dispatchKeyEvent(event);
            }
            if (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE) {
                resetHudTimer();
                return super.dispatchKeyEvent(event);
            }
            if (isDown && (keyCode == KeyEvent.KEYCODE_DPAD_UP
                    || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                    || keyCode == KeyEvent.KEYCODE_MENU
                    || keyCode == KeyEvent.KEYCODE_INFO)) {
                showHud();
            }
            return true;
        }

        if (isMediaControlKey(keyCode)) {
            if (!isDown) {
                return true;
            }
            boolean hudVisible = hudOverlay.getVisibility() == View.VISIBLE;
            View restoreFocus = null;
            if (hudVisible) {
                resetHudTimer();
                restoreFocus = getCurrentFocus();
                if (restoreFocus == null) {
                    restoreFocus = hudBtnPlayPause;
                    hudBtnPlayPause.requestFocus();
                }
            }
            switch (keyCode) {
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                case KeyEvent.KEYCODE_SPACE:
                    if (event.getRepeatCount() == 0) {
                        togglePlayPause(restoreFocus);
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_STOP:
                    if (event.getRepeatCount() == 0 && isPlayingState) {
                        togglePlayPause(restoreFocus);
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY:
                    if (event.getRepeatCount() == 0) {
                        if (!isPlayingState) {
                            togglePlayPause(restoreFocus);
                        } else {
                            showFeedback("Đang phát");
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PAUSE:
                    if (event.getRepeatCount() == 0) {
                        if (isPlayingState) {
                            togglePlayPause(restoreFocus);
                        } else {
                            showFeedback("Tạm dừng");
                        }
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_REWIND:
                    sendSeekKey(false, restoreFocus);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                    sendSeekKey(true, restoreFocus);
                    return true;
                case KeyEvent.KEYCODE_MEDIA_NEXT:
                case KeyEvent.KEYCODE_CHANNEL_UP:
                    if (event.getRepeatCount() == 0) {
                        playNextEpisode();
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                case KeyEvent.KEYCODE_CHANNEL_DOWN:
                    if (event.getRepeatCount() == 0) {
                        playPreviousEpisode();
                    }
                    return true;
                default:
                    return true;
            }
        }

        if (nextEpOverlay != null && nextEpOverlay.getVisibility() == View.VISIBLE) {
            return super.dispatchKeyEvent(event);
        }

        if (hudOverlay.getVisibility() == View.VISIBLE) {
            resetHudTimer();
            return super.dispatchKeyEvent(event);
        }

        // HUD is hidden: map TV remote keys cleanly
        if (!isDown) {
            if (isSystemPassthroughKey(keyCode)) {
                return super.dispatchKeyEvent(event);
            }
            return true;
        }

        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_INFO:
                if (event.getRepeatCount() == 0) {
                    showHud();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount() == 0) {
                    togglePlayPause(null);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                sendSeekKey(false, null);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                sendSeekKey(true, null);
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Always commit any coalesced seek BEFORE saving playback progress!
        commitPendingSeek();
        saveCurrentPlaybackProgress();
        stopStallWatchdog(false);
        stallWatchdog.setUserPaused(true, SystemClock.elapsedRealtime());
        unregisterAudioWatchdogCallbacks();
        cancelTransientCallbacks(false);
        handler.removeCallbacks(hudProgressUpdateTask);
        handler.removeCallbacks(progressSaveTask);
        handler.removeCallbacks(commitPendingSeekTask);
        handler.removeCallbacks(prefetchNextEpTask);
        hideNextEpCountdown();
        if (nativePlaybackActive && exoPlayer != null) {
            wasPlayingBeforePause = exoPlayer.getPlayWhenReady();
            exoPlayer.pause();
        } else {
            wasPlayingBeforePause = false;
        }
        if (webView != null) {
            webView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiUtils.refreshReducedMotion(this);
        if (webView != null) {
            webView.onResume();
        }
        if (errorView != null && errorView.getVisibility() == View.VISIBLE) {
            return;
        }
        if (!currentIframeUrl.isEmpty() && !nativePlaybackActive) {
            registerAudioWatchdogCallbacks();
        }
        if (nativePlaybackActive && exoPlayer != null) {
            if (!userPausedManually && wasPlayingBeforePause) {
                exoPlayer.setPlayWhenReady(true);
                isPlayingState = true;
                updatePlayPauseIcon();
            }
            handler.removeCallbacks(progressSaveTask);
            handler.postDelayed(progressSaveTask, PROGRESS_SAVE_INTERVAL_MS);
            if (stallWatchdog.isActive() && watchdogLoadToken == loadToken) {
                stallWatchdog.setUserPaused(!isPlayingState, SystemClock.elapsedRealtime());
                handler.postDelayed(watchdogPollTask, WATCHDOG_POLL_INTERVAL_MS);
            }
            if (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE) {
                resetHudTimer();
                handler.postDelayed(hudProgressUpdateTask, 500L);
            }
            return;
        }
        if (!currentIframeUrl.isEmpty() && !playerMountHandled) {
            if (playerReadySignaled || sawAudioStartedSinceLoad) {
                if (pendingMountReadyTask != null) {
                    handler.removeCallbacks(pendingMountReadyTask);
                }
                pendingMountReadyTask = () -> onPlayerIframeReady(loadToken);
                handler.postDelayed(pendingMountReadyTask, 300L);
            } else {
                scheduleMountTimeout(loadToken, POST_FINISH_MOUNT_TIMEOUT_MS);
            }
        }
        if (txtAutoDowngradeBanner != null && txtAutoDowngradeBanner.getVisibility() == View.VISIBLE) {
            handler.removeCallbacks(hideDowngradeBannerTask);
            handler.postDelayed(hideDowngradeBannerTask, 2000L);
        }
        if (playerMountHandled && stallWatchdog.isActive() && watchdogLoadToken == loadToken) {
            stallWatchdog.setUserPaused(!isPlayingState, SystemClock.elapsedRealtime());
            handler.postDelayed(watchdogPollTask, WATCHDOG_POLL_INTERVAL_MS);
        }
        if (playerMountHandled
                && !sawRealPlaybackSinceLoad
                && !userPausedManually
                && (hlsBridgeToken == loadToken || (!sawAudioStartedSinceLoad && !queryCurrentMediaAudioActive(null)))) {
            scheduleAutoPlayNudge(loadToken);
        }
        if (hudOverlay != null && hudOverlay.getVisibility() == View.VISIBLE) {
            resetHudTimer();
        }
    }

    @Override
    protected void onDestroy() {
        if (activeResolveHandle != null) {
            activeResolveHandle.cancel();
            activeResolveHandle = null;
        }
        commitPendingSeek();
        saveCurrentPlaybackProgress();
        stopStallWatchdog(true);
        unregisterAudioWatchdogCallbacks();
        cancelTransientCallbacks(true);
        stopNativePlayback(true);
        handler.removeCallbacksAndMessages(null);
        releaseLoudnessEnhancer();
        if (displayManager != null && displayListener != null) {
            try {
                displayManager.unregisterDisplayListener(displayListener);
            } catch (Throwable ignored) {
            }
            displayListener = null;
        }
        if (exoPlayer != null) {
            try {
                exoPlayer.release();
            } catch (Throwable ignored) {
            }
            exoPlayer = null;
        }
        if (localHlsProxy != null) {
            localHlsProxy.stop();
            localHlsProxy = null;
        }
        destroyWebView();
        if (defaultVideoPoster != null && !defaultVideoPoster.isRecycled()) {
            defaultVideoPoster.recycle();
            defaultVideoPoster = null;
        }
        super.onDestroy();
    }
}
