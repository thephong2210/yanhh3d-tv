package com.yanhh3d.tv.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.RequestHandle;
import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.model.CategoryOption;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.WatchHistoryItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public class MainActivity extends AppCompatActivity {

    private enum TabMode { HOME, SCHEDULE, RANKINGS, CATEGORIES, LIBRARY }

    private YanRepository repo;
    private WatchStore store;

    private TextView tabHome, tabSchedule, tabRankings, tabCategories, tabLibrary;
    private TextView btnAudioPref, txtTopClock, txtToastHint, txtOfflineBanner;
    private View btnSearch, btnSettings;

    private ScrollView homeScroll;
    private View heroCard;
    private ImageView heroPosterBg, heroPoster;
    private TextView heroBadge, heroTitle, heroSubtitle, heroPlayText;
    private ProgressBar heroProgress;
    private LinearLayout heroDots;
    private LinearLayout sectionHistory;
    private TextView lblHomeSchedule, lblHomeTop;
    private RecyclerView rvHomeHistory, rvHomeUpdated, rvHomeSchedule, rvHomeTop;

    private View browseContainer;
    private RecyclerView rvFilterPills, rvBrowseGrid;
    private TextView txtBrowseEmpty, btnLoadMore;

    private View loadingView, errorView;
    private TextView txtError, btnRetry, btnErrorOfflineLib;

    private MovieCardAdapter homeHistoryAdapter, homeUpdatedAdapter, homeScheduleAdapter, browseAdapter;
    private RankCardAdapter homeTopAdapter;
    private PillAdapter filterPillAdapter;

    private static final int MAX_HERO_SLIDES = 5;
    private static final long HERO_ROTATE_INTERVAL_MS = 8000L;
    private static final long CLOCK_INTERVAL_MS = 30_000L;
    private static final String BACKUP_FILENAME = "yanhh3d_backup.json";

    private TabMode currentTab = TabMode.HOME;
    private HomeData cachedHome;
    private boolean homeFromOfflineCache = false;
    private final List<MovieItem> heroSlides = new ArrayList<>();
    private int heroIndex = 0;
    private MovieItem currentHero;
    private String activeCategoryUrl = YanRepository.getDynamicCategories().get(0).url;
    private int currentPage = 1;
    private boolean hasNextPage = false;
    private int libraryMode = 0;
    private int tabRequestToken = 0;
    private RequestHandle activeRequestHandle;
    private View lastFocusedBeforeOverlay;
    private long lastBackHomeMs = 0L;

    private final ExecutorService backupExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "BackupIO");
        t.setDaemon(true);
        return t;
    });
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideToastTask = () -> {
        if (txtToastHint == null) return;
        if (UiUtils.isReducedMotion(this)) {
            txtToastHint.setVisibility(View.GONE);
        } else {
            txtToastHint.animate().alpha(0f).translationY(UiUtils.dp(this, 8)).setDuration(160L)
                    .withEndAction(() -> {
                        if (txtToastHint != null) txtToastHint.setVisibility(View.GONE);
                    }).start();
        }
    };
    private final Runnable clockTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            updateClock();
            uiHandler.postDelayed(this, CLOCK_INTERVAL_MS);
        }
    };
    private final Runnable heroRotateTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || currentTab != TabMode.HOME
                    || heroSlides.size() <= 1
                    || (heroCard != null && heroCard.hasFocus())
                    || UiUtils.isReducedMotion(MainActivity.this)) {
                return;
            }
            stepHeroSlide(1);
            uiHandler.postDelayed(this, HERO_ROTATE_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        repo = YanRepository.getInstance();
        store = WatchStore.getInstance(this);
        activeCategoryUrl = YanRepository.getDynamicCategories().get(0).url;

        bindViews();
        setupRecyclerViews();
        setupListeners();
        updateAudioPrefLabel();
        switchTab(TabMode.HOME);
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiUtils.refreshReducedMotion(this);
        updateAudioPrefLabel();
        updateClock();
        uiHandler.removeCallbacks(clockTask);
        uiHandler.postDelayed(clockTask, CLOCK_INTERVAL_MS);
        refreshHistorySection();
        if (currentHero != null) {
            updateHeroCta();
        }
        if (currentTab == TabMode.HOME) {
            scheduleHeroRotation();
        } else if (currentTab == TabMode.LIBRARY) {
            loadLibraryTab();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(clockTask);
        uiHandler.removeCallbacks(heroRotateTask);
    }

    @Override
    protected void onDestroy() {
        if (activeRequestHandle != null) {
            activeRequestHandle.cancel();
            activeRequestHandle = null;
        }
        uiHandler.removeCallbacksAndMessages(null);
        backupExecutor.shutdownNow();
        super.onDestroy();
    }

    private void bindViews() {
        tabHome = findViewById(R.id.tab_home);
        tabSchedule = findViewById(R.id.tab_schedule);
        tabRankings = findViewById(R.id.tab_rankings);
        tabCategories = findViewById(R.id.tab_categories);
        tabLibrary = findViewById(R.id.tab_library);
        btnAudioPref = findViewById(R.id.btn_audio_pref);
        btnSearch = findViewById(R.id.btn_search);
        btnSettings = findViewById(R.id.btn_settings);
        txtTopClock = findViewById(R.id.txt_top_clock);
        txtToastHint = findViewById(R.id.txt_toast_hint);
        txtOfflineBanner = findViewById(R.id.txt_offline_banner);

        homeScroll = findViewById(R.id.home_scroll);
        heroCard = findViewById(R.id.hero_card);
        heroPosterBg = findViewById(R.id.hero_poster_bg);
        heroPoster = findViewById(R.id.hero_poster);
        heroBadge = findViewById(R.id.hero_badge);
        heroTitle = findViewById(R.id.hero_title);
        heroSubtitle = findViewById(R.id.hero_subtitle);
        heroPlayText = findViewById(R.id.hero_play_text);
        heroProgress = findViewById(R.id.hero_progress);
        heroDots = findViewById(R.id.hero_dots);
        heroPoster.setClipToOutline(true);
        sectionHistory = findViewById(R.id.section_history);
        lblHomeSchedule = findViewById(R.id.lbl_home_schedule);
        lblHomeTop = findViewById(R.id.lbl_home_top);
        rvHomeHistory = findViewById(R.id.rv_home_history);
        rvHomeUpdated = findViewById(R.id.rv_home_updated);
        rvHomeSchedule = findViewById(R.id.rv_home_schedule);
        rvHomeTop = findViewById(R.id.rv_home_top);

        browseContainer = findViewById(R.id.browse_container);
        rvFilterPills = findViewById(R.id.rv_filter_pills);
        rvBrowseGrid = findViewById(R.id.rv_browse_grid);
        txtBrowseEmpty = findViewById(R.id.txt_browse_empty);
        btnLoadMore = findViewById(R.id.btn_load_more);

        loadingView = findViewById(R.id.loading_view);
        errorView = findViewById(R.id.error_view);
        txtError = findViewById(R.id.txt_error);
        btnRetry = findViewById(R.id.btn_retry);
        btnErrorOfflineLib = findViewById(R.id.btn_error_offline_lib);
    }

    private static void disableChangeAnimations(RecyclerView rv) {
        if (rv != null && rv.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) rv.getItemAnimator()).setSupportsChangeAnimations(false);
        }
    }

    private int computeGridSpanCount() {
        float dpWidth = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density;
        float availDp = Math.max(320f, dpWidth - 108f);
        return Math.max(3, Math.min(7, (int) Math.floor(availDp / 160f)));
    }

    private void setupRecyclerViews() {
        MovieCardAdapter.OnMovieClickListener openMovie = this::openSeriesDetail;

        homeHistoryAdapter = new MovieCardAdapter(openMovie);
        homeHistoryAdapter.setOnMovieLongClickListener(item -> {
            boolean wasLast = homeHistoryAdapter.getItemCount() <= 1;
            if (wasLast && heroCard != null) {
                heroCard.requestFocus();
            }
            store.removeHistory(item.url);
            refreshHistorySection();
            showToast("Đã xóa \"" + item.title + "\" khỏi lịch sử");
            return true;
        });
        homeUpdatedAdapter = new MovieCardAdapter(openMovie);
        homeScheduleAdapter = new MovieCardAdapter(openMovie);
        homeTopAdapter = new RankCardAdapter(openMovie);

        browseAdapter = new MovieCardAdapter(openMovie);
        browseAdapter.setFillParentWidth(true);
        browseAdapter.setOnMovieLongClickListener(item -> {
            if (currentTab == TabMode.LIBRARY && libraryMode == 0) {
                boolean wasLast = browseAdapter.getItemCount() <= 1;
                if (wasLast) tabLibrary.requestFocus();
                store.removeHistory(item.url);
                loadLibraryTab();
                showToast("Đã xóa \"" + item.title + "\" khỏi lịch sử");
                return true;
            } else if (currentTab == TabMode.LIBRARY && libraryMode == 1) {
                boolean wasLast = browseAdapter.getItemCount() <= 1;
                if (wasLast) tabLibrary.requestFocus();
                store.toggleFavorite(item);
                loadLibraryTab();
                showToast("Đã bỏ yêu thích \"" + item.title + "\"");
                return true;
            }
            return false;
        });

        RecyclerView.RecycledViewPool sharedCardPool = new RecyclerView.RecycledViewPool();
        sharedCardPool.setMaxRecycledViews(0, 14);

        rvHomeHistory.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeHistory.setAdapter(homeHistoryAdapter);
        rvHomeHistory.setRecycledViewPool(sharedCardPool);
        disableChangeAnimations(rvHomeHistory);

        rvHomeUpdated.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeUpdated.setAdapter(homeUpdatedAdapter);
        rvHomeUpdated.setRecycledViewPool(sharedCardPool);
        disableChangeAnimations(rvHomeUpdated);

        rvHomeSchedule.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeSchedule.setAdapter(homeScheduleAdapter);
        rvHomeSchedule.setRecycledViewPool(sharedCardPool);
        disableChangeAnimations(rvHomeSchedule);

        rvHomeTop.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeTop.setAdapter(homeTopAdapter);
        disableChangeAnimations(rvHomeTop);

        rvFilterPills.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        disableChangeAnimations(rvFilterPills);
        filterPillAdapter = new PillAdapter((pos, item) -> {
            if (pos < 0) return;
            if (currentTab == TabMode.SCHEDULE) {
                loadScheduleDay(item.id);
            } else if (currentTab == TabMode.CATEGORIES) {
                List<CategoryOption> cats = YanRepository.getDynamicCategories();
                if (pos < cats.size()) {
                    CategoryOption cat = cats.get(pos);
                    activeCategoryUrl = cat.url;
                    currentPage = 1;
                    loadCategory(activeCategoryUrl, 1, false);
                }
            } else if (currentTab == TabMode.LIBRARY) {
                if ("clear_history".equals(item.id)) {
                    filterPillAdapter.setSelectedIndex(libraryMode);
                    new AlertDialog.Builder(this, R.style.Theme_YanTV_Dialog)
                            .setTitle("Xóa toàn bộ lịch sử xem?")
                            .setMessage("Thao tác này sẽ xóa toàn bộ danh sách phim đang xem dở.")
                            .setPositiveButton("Xóa tất cả", (d, w) -> {
                                tabLibrary.requestFocus();
                                store.clearHistory();
                                showToast("Đã xóa toàn bộ lịch sử xem");
                                loadLibraryTab();
                            })
                            .setNegativeButton("Hủy", (d, w) -> filterPillAdapter.setSelectedIndex(libraryMode))
                            .setOnCancelListener(d -> filterPillAdapter.setSelectedIndex(libraryMode))
                            .show();
                } else {
                    libraryMode = pos == 1 ? 1 : 0;
                    showLibraryMode(libraryMode);
                }
            }
        });
        rvFilterPills.setAdapter(filterPillAdapter);

        rvBrowseGrid.setLayoutManager(new GridLayoutManager(this, computeGridSpanCount()));
        rvBrowseGrid.setAdapter(browseAdapter);
        disableChangeAnimations(rvBrowseGrid);
    }

    private void setupListeners() {
        tabHome.setOnClickListener(v -> switchTab(TabMode.HOME));
        tabSchedule.setOnClickListener(v -> switchTab(TabMode.SCHEDULE));
        tabRankings.setOnClickListener(v -> switchTab(TabMode.RANKINGS));
        tabCategories.setOnClickListener(v -> switchTab(TabMode.CATEGORIES));
        tabLibrary.setOnClickListener(v -> switchTab(TabMode.LIBRARY));

        btnAudioPref.setOnClickListener(v -> {
            store.cycleAudioQualityPreference();
            updateAudioPrefLabel();
            showToast("Nguồn ưu tiên: " + store.getAudioPrefLabel());
        });

        btnSearch.setOnClickListener(v -> startActivity(new Intent(this, SearchActivity.class)));
        if (btnSettings != null) {
            btnSettings.setOnClickListener(v -> showSettingsDialog());
        }

        heroCard.setClipToOutline(true);
        heroCard.setOnClickListener(v -> {
            if (currentHero != null) {
                openSeriesDetail(currentHero);
            }
        });
        heroCard.setOnFocusChangeListener((v, hasFocus) -> {
            UiUtils.applyFocusScale(v, hasFocus, 1.015f, 8f);
            if (hasFocus) {
                uiHandler.removeCallbacks(heroRotateTask);
            } else {
                scheduleHeroRotation();
            }
        });
        heroCard.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN && heroSlides.size() > 1) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    stepHeroSlide(1);
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    stepHeroSlide(-1);
                    return true;
                }
            }
            return false;
        });

        btnLoadMore.setOnClickListener(v -> {
            if (hasNextPage && (currentTab == TabMode.CATEGORIES || currentTab == TabMode.RANKINGS)) {
                loadCategory(activeCategoryUrl, currentPage + 1, true);
            }
        });

        btnRetry.setOnClickListener(v -> reloadCurrentTab());
        if (btnErrorOfflineLib != null) {
            btnErrorOfflineLib.setOnClickListener(v -> {
                switchTab(TabMode.LIBRARY);
                tabLibrary.requestFocus();
            });
        }

        View[] focusables = {tabHome, tabSchedule, tabRankings, tabCategories, tabLibrary,
                btnAudioPref, btnSearch, btnSettings, btnLoadMore, btnRetry, btnErrorOfflineLib};
        for (View fv : focusables) {
            if (fv == null) continue;
            fv.setOnFocusChangeListener((v, hasFocus) -> UiUtils.applyFocusScale(v, hasFocus, 1.04f, 4f));
        }
    }

    private void showSettingsDialog() {
        String[] options = {
                "Nguồn ưu tiên: " + store.getAudioPrefLabel(),
                store.getAutoNextLabel(),
                store.getAutoDowngradeLabel(),
                WatchStore.formatAudioBoostLabel(store.getAudioBoostDb()),
                "Tên miền nguồn: " + YanParser.getBaseUrl(),
                "Kiểm tra tốc độ máy chủ & trạng thái",
                "Xóa bộ nhớ đệm (" + formatCacheSize(repo.getDiskCacheSizeBytes()) + ")",
                "Sao lưu lịch sử & yêu thích",
                "Khôi phục bản sao lưu"
        };
        new AlertDialog.Builder(this, R.style.Theme_YanTV_Dialog)
                .setTitle("Cài đặt & Chẩn đoán YanHH3D TV v2.0")
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            store.cycleAudioQualityPreference();
                            updateAudioPrefLabel();
                            showToast("Nguồn ưu tiên: " + store.getAudioPrefLabel());
                            break;
                        case 1:
                            store.toggleAutoNextEpisode();
                            showToast(store.getAutoNextLabel());
                            break;
                        case 2:
                            store.toggleAutoDowngradeOnLag();
                            showToast(store.getAutoDowngradeLabel());
                            break;
                        case 3:
                            int db = store.cycleAudioBoostDb();
                            showToast(WatchStore.formatAudioBoostLabel(db));
                            break;
                        case 4:
                            showMirrorUrlDialog();
                            break;
                        case 5:
                            runDiagnosticsPing();
                            break;
                        case 6:
                            ImageLoader.clearMemoryCache();
                            repo.clearAllCaches();
                            showToast("Đã dọn bộ nhớ đệm hình ảnh & trang");
                            break;
                        case 7:
                            exportBackup();
                            break;
                        case 8:
                            importBackup();
                            break;
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void showMirrorUrlDialog() {
        EditText input = new EditText(this);
        input.setText(YanParser.getBaseUrl());
        input.setHint("https://yanhh3d.ee");
        input.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
        input.setHintTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
        int pad = UiUtils.dp(this, 18);
        input.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this, R.style.Theme_YanTV_Dialog)
                .setTitle("Đổi tên miền nguồn phim")
                .setMessage("Nhập tên miền dự phòng nếu nhà mạng chặn tên miền mặc định.")
                .setView(input)
                .setPositiveButton("Lưu & tải lại", (d, w) -> {
                    String val = input.getText().toString().trim();
                    if (!val.isEmpty() && WatchStore.sanitizeBaseUrl(val).isEmpty()) {
                        showToast("Tên miền không hợp lệ (ví dụ: https://yanhh3d.ee)");
                        return;
                    }
                    store.setCustomBaseUrl(val);
                    YanParser.setBaseUrl(store.getCustomBaseUrl());
                    YanRepository.trimHtmlMemoryCacheOnly();
                    repo.clearHomeSnapshot();
                    cachedHome = null;
                    activeCategoryUrl = YanRepository.getDynamicCategories().get(0).url;
                    showToast("Đã đặt nguồn: " + YanParser.getBaseUrl());
                    reloadCurrentTab();
                })
                .setNeutralButton("Mặc định", (d, w) -> {
                    store.setCustomBaseUrl("");
                    YanParser.setBaseUrl(YanParser.BASE_URL);
                    YanRepository.trimHtmlMemoryCacheOnly();
                    repo.clearHomeSnapshot();
                    cachedHome = null;
                    activeCategoryUrl = YanRepository.getDynamicCategories().get(0).url;
                    showToast("Đã khôi phục nguồn mặc định");
                    reloadCurrentTab();
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void runDiagnosticsPing() {
        showToast("Đang đo tốc độ máy chủ...");
        repo.pingSource(new YanRepository.Callback<String>() {
            @Override
            public void onSuccess(String pingResult) {
                if (isFinishing() || isDestroyed()) return;
                String msg = "Phản hồi: " + pingResult
                        + "\nBộ nhớ đệm đĩa: " + formatCacheSize(repo.getDiskCacheSizeBytes())
                        + "\n\nTrạng thái server video:\n" + repo.getHealthTracker().formatSummary();
                new AlertDialog.Builder(MainActivity.this, R.style.Theme_YanTV_Dialog)
                        .setTitle("Chẩn đoán kết nối")
                        .setMessage(msg)
                        .setPositiveButton("Đóng", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(MainActivity.this, R.style.Theme_YanTV_Dialog)
                        .setTitle("Lỗi kết nối nguồn")
                        .setMessage(message + "\n\nThử đổi tên miền dự phòng trong Cài đặt.")
                        .setPositiveButton("Đóng", null)
                        .show();
            }
        });
    }

    private File getBackupFile() {
        File ext = getExternalFilesDir(null);
        return new File(ext != null ? ext : getFilesDir(), BACKUP_FILENAME);
    }

    private boolean runBackupTask(Runnable task) {
        if (isFinishing() || isDestroyed() || backupExecutor.isShutdown()) {
            return false;
        }
        try {
            backupExecutor.execute(task);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }

    private void exportBackup() {
        showToast("Đang tạo bản sao lưu...");
        if (!runBackupTask(() -> {
            try {
                WatchStore.BackupSnapshot snapshot = store.exportBackupSnapshot();
                WatchStore.writeBackupFileAtomically(getBackupFile(), snapshot.json);
                uiHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showToast("Đã sao lưu " + snapshot.historyCount + " lịch sử & " + snapshot.favoriteCount + " yêu thích");
                    }
                });
            } catch (Exception e) {
                uiHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showToast("Không lưu được bản sao lưu: " + e.getMessage());
                    }
                });
            }
        })) {
            showToast("Không thể thực hiện sao lưu lúc này");
        }
    }

    private void importBackup() {
        File f = getBackupFile();
        if (!f.exists()) {
            showToast("Chưa có file sao lưu (" + BACKUP_FILENAME + ")");
            return;
        }
        showToast("Đang khôi phục bản sao lưu...");
        final String prevBase = YanParser.getBaseUrl();
        if (!runBackupTask(() -> {
            try {
                String json = WatchStore.readBackupFileBounded(f, WatchStore.MAX_BACKUP_BYTES);
                WatchStore.ImportResult importResult = store.importBackupDetailed(json);
                int restored = importResult.restoredCount;
                String newBase = store.getCustomBaseUrl();
                if (importResult.isSuccess()) {
                    YanParser.setBaseUrl(newBase.isEmpty() ? YanParser.BASE_URL : newBase);
                }
                boolean baseChanged = importResult.isSuccess() && !prevBase.equals(YanParser.getBaseUrl());
                uiHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (importResult.isSuccess()) {
                        updateAudioPrefLabel();
                        refreshHistorySection();
                        if (currentHero != null) updateHeroCta();
                        if (currentTab == TabMode.LIBRARY) loadLibraryTab();
                        if (baseChanged) {
                            YanRepository.trimHtmlMemoryCacheOnly();
                            repo.clearHomeSnapshot();
                            cachedHome = null;
                            activeCategoryUrl = YanRepository.getDynamicCategories().get(0).url;
                            reloadCurrentTab();
                        }
                        showToast("Đã khôi phục " + restored + " mục thành công!");
                    } else if (importResult.status == WatchStore.ImportStatus.TIMEOUT) {
                        showToast("Ghi dữ liệu khôi phục quá thời gian chờ, hãy thử lại");
                    } else if (importResult.status == WatchStore.ImportStatus.INTERRUPTED) {
                        showToast("Quá trình khôi phục bị gián đoạn");
                    } else if (importResult.status == WatchStore.ImportStatus.IO_FAILURE) {
                        showToast("Không ghi được dữ liệu khôi phục (kiểm tra bộ nhớ TV)");
                    } else {
                        showToast("File sao lưu không hợp lệ");
                    }
                });
            } catch (Exception e) {
                uiHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showToast("Lỗi khôi phục: " + e.getMessage());
                    }
                });
            }
        })) {
            showToast("Không thể khôi phục sao lưu lúc này");
        }
    }

    private static String formatCacheSize(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    private void updateAudioPrefLabel() {
        btnAudioPref.setText(store.getAudioPrefLabel());
    }

    private void updateClock() {
        if (txtTopClock != null) {
            txtTopClock.setText(UiUtils.formatCurrentWallClock());
        }
    }

    private void showToast(String msg) {
        if (txtToastHint == null) return;
        uiHandler.removeCallbacks(hideToastTask);
        txtToastHint.animate().cancel();
        txtToastHint.setText(msg);
        txtToastHint.setVisibility(View.VISIBLE);
        if (UiUtils.isReducedMotion(this)) {
            txtToastHint.setAlpha(1f);
            txtToastHint.setTranslationY(0f);
        } else {
            txtToastHint.setAlpha(0f);
            txtToastHint.setTranslationY(UiUtils.dp(this, 8));
            txtToastHint.animate().alpha(1f).translationY(0f).setDuration(180L).start();
        }
        uiHandler.postDelayed(hideToastTask, 2400L);
    }

    private void scheduleHeroRotation() {
        uiHandler.removeCallbacks(heroRotateTask);
        if (currentTab == TabMode.HOME
                && heroSlides.size() > 1
                && (heroCard == null || !heroCard.hasFocus())
                && !UiUtils.isReducedMotion(this)) {
            uiHandler.postDelayed(heroRotateTask, HERO_ROTATE_INTERVAL_MS);
        }
    }

    private void stepHeroSlide(int delta) {
        if (heroSlides.isEmpty()) return;
        int n = heroSlides.size();
        heroIndex = ((heroIndex + delta) % n + n) % n;
        renderHeroSlide(heroIndex, true);
    }

    private void renderHeroSlide(int index, boolean animate) {
        if (index < 0 || index >= heroSlides.size()) return;
        currentHero = heroSlides.get(index);
        heroTitle.setText(currentHero.title);
        heroBadge.setText(currentHero.badge.isEmpty() ? "YanHH3D 4K" : currentHero.badge);
        heroCard.setContentDescription(currentHero.title + ", " + heroBadge.getText()
                + ". Nhấn trái hoặc phải để đổi phim nổi bật.");
        ImageLoader.getInstance().load(heroPoster, currentHero.posterUrl, 360);
        ImageLoader.getInstance().load(heroPosterBg, currentHero.posterUrl, 720);
        updateHeroCta();
        renderHeroDots(index);

        if (animate && !UiUtils.isReducedMotion(this)) {
            heroTitle.setAlpha(0.35f);
            heroTitle.animate().alpha(1f).setDuration(220L).start();
            heroPoster.setAlpha(0.45f);
            heroPoster.animate().alpha(1f).setDuration(220L).start();
        }
    }

    private void updateHeroCta() {
        if (currentHero == null || heroPlayText == null) return;
        WatchHistoryItem hist = store.findHistoryForSeries(currentHero.url);
        if (hist != null && !hist.epTitle.isEmpty()) {
            heroPlayText.setText(getString(R.string.watch_continue_ep, hist.epTitle));
        } else {
            heroPlayText.setText(R.string.watch_now);
        }
        if (heroProgress != null) {
            int permille = hist != null ? hist.getProgressPermille() : 0;
            if (permille > 0) {
                heroProgress.setVisibility(View.VISIBLE);
                heroProgress.setProgress(permille);
            } else {
                heroProgress.setVisibility(View.GONE);
            }
        }
        if (heroSubtitle != null) {
            if (heroSlides.size() > 1) {
                heroSubtitle.setText(getString(
                        R.string.hero_subtitle_carousel,
                        heroIndex + 1,
                        heroSlides.size()));
            } else {
                heroSubtitle.setText(R.string.hero_subtitle_single);
            }
        }
    }

    private void renderHeroDots(int activeIdx) {
        if (heroDots == null) return;
        heroDots.removeAllViews();
        int count = heroSlides.size();
        if (count <= 1) return;
        for (int i = 0; i < count; i++) {
            View dot = new View(this);
            boolean active = (i == activeIdx);
            int w = UiUtils.dp(this, active ? 20 : 7);
            int h = UiUtils.dp(this, 7);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
            if (i > 0) lp.leftMargin = UiUtils.dp(this, 6);
            dot.setLayoutParams(lp);
            dot.setBackgroundResource(active ? R.drawable.bg_hero_dot_active : R.drawable.bg_hero_dot_inactive);
            heroDots.addView(dot);
        }
    }

    private void cancelActiveRequest() {
        if (activeRequestHandle != null) {
            activeRequestHandle.cancel();
            activeRequestHandle = null;
        }
    }

    private void switchTab(TabMode mode) {
        cancelActiveRequest();
        currentTab = mode;
        tabRequestToken++;
        tabHome.setSelected(mode == TabMode.HOME);
        tabSchedule.setSelected(mode == TabMode.SCHEDULE);
        tabRankings.setSelected(mode == TabMode.RANKINGS);
        tabCategories.setSelected(mode == TabMode.CATEGORIES);
        tabLibrary.setSelected(mode == TabMode.LIBRARY);

        hideOverlays(false);

        if (mode == TabMode.HOME) {
            homeScroll.setVisibility(View.VISIBLE);
            browseContainer.setVisibility(View.GONE);
            if (txtOfflineBanner != null) {
                txtOfflineBanner.setVisibility(homeFromOfflineCache ? View.VISIBLE : View.GONE);
            }
            if (cachedHome == null) {
                loadHomeData(false);
            } else {
                bindHomeData(cachedHome);
            }
        } else {
            if (txtOfflineBanner != null) {
                txtOfflineBanner.setVisibility(View.GONE);
            }
            uiHandler.removeCallbacks(heroRotateTask);
            homeScroll.setVisibility(View.GONE);
            browseContainer.setVisibility(View.VISIBLE);
            btnLoadMore.setVisibility(View.GONE);
            txtBrowseEmpty.setVisibility(View.GONE);

            if (mode == TabMode.SCHEDULE) {
                loadScheduleTab();
            } else if (mode == TabMode.RANKINGS) {
                loadRankingsTab();
            } else if (mode == TabMode.CATEGORIES) {
                loadCategoriesTab();
            } else if (mode == TabMode.LIBRARY) {
                loadLibraryTab();
            }
        }
    }

    private void reloadCurrentTab() {
        if (currentTab == TabMode.HOME) {
            loadHomeData(true);
        } else {
            switchTab(currentTab);
        }
    }

    private void loadHomeData(boolean forceRefresh) {
        cancelActiveRequest();
        final int token = ++tabRequestToken;
        showLoading();
        activeRequestHandle = repo.loadHomeWithSource(forceRefresh, new YanRepository.HomeCallback() {
            @Override
            public void onResult(HomeData result, boolean fromOfflineCache) {
                if (token != tabRequestToken || currentTab != TabMode.HOME || isFinishing() || isDestroyed()) return;
                homeFromOfflineCache = fromOfflineCache;
                if (txtOfflineBanner != null) {
                    txtOfflineBanner.setVisibility(fromOfflineCache ? View.VISIBLE : View.GONE);
                }
                cachedHome = result;
                bindHomeData(result);
                hideOverlays(true);
            }

            @Override
            public void onError(String message) {
                if (token != tabRequestToken || currentTab != TabMode.HOME || isFinishing() || isDestroyed()) return;
                showError(message);
            }
        });
    }

    private void bindHomeData(HomeData data) {
        List<MovieItem> heroes = !data.heroItems.isEmpty() ? data.heroItems : data.updatedItems;
        heroSlides.clear();
        for (int i = 0; i < Math.min(MAX_HERO_SLIDES, heroes.size()); i++) {
            heroSlides.add(heroes.get(i));
        }
        if (!heroSlides.isEmpty()) {
            if (heroIndex >= heroSlides.size()) heroIndex = 0;
            renderHeroSlide(heroIndex, false);
            scheduleHeroRotation();
        }

        refreshHistorySection();
        homeUpdatedAdapter.submitList(data.updatedItems);

        if (data.scheduleItems.isEmpty()) {
            lblHomeSchedule.setVisibility(View.GONE);
            rvHomeSchedule.setVisibility(View.GONE);
        } else {
            lblHomeSchedule.setVisibility(View.VISIBLE);
            rvHomeSchedule.setVisibility(View.VISIBLE);
            homeScheduleAdapter.submitList(data.scheduleItems);
        }

        if (data.topItems.isEmpty()) {
            lblHomeTop.setVisibility(View.GONE);
            rvHomeTop.setVisibility(View.GONE);
        } else {
            lblHomeTop.setVisibility(View.VISIBLE);
            rvHomeTop.setVisibility(View.VISIBLE);
            homeTopAdapter.submitList(data.topItems);
        }
    }

    private void refreshHistorySection() {
        List<MovieItem> history = store.getHistoryAsMovies();
        if (history.isEmpty()) {
            sectionHistory.setVisibility(View.GONE);
        } else {
            sectionHistory.setVisibility(View.VISIBLE);
            homeHistoryAdapter.submitList(history);
        }
    }

    private void loadScheduleTab() {
        rvFilterPills.setVisibility(View.VISIBLE);
        List<PillAdapter.PillItem> days = new ArrayList<>();
        for (CategoryOption opt : YanRepository.WEEK_DAYS) {
            days.add(new PillAdapter.PillItem(opt.slug, opt.label));
        }
        int todayIdx = getTodayScheduleIndex();
        filterPillAdapter.submitList(days, todayIdx);
        loadScheduleDay(YanRepository.WEEK_DAYS.get(todayIdx).slug);
    }

    private void loadScheduleDay(String dayId) {
        cancelActiveRequest();
        final int token = ++tabRequestToken;
        showLoading();
        txtBrowseEmpty.setVisibility(View.GONE);
        activeRequestHandle = repo.loadScheduleDay(dayId, new YanRepository.Callback<List<MovieItem>>() {
            @Override
            public void onSuccess(List<MovieItem> result) {
                if (token != tabRequestToken || currentTab != TabMode.SCHEDULE || isFinishing() || isDestroyed()) return;
                browseAdapter.submitList(result);
                txtBrowseEmpty.setText(R.string.empty_schedule_day);
                txtBrowseEmpty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
                hideOverlays(true);
            }

            @Override
            public void onError(String message) {
                if (token != tabRequestToken || currentTab != TabMode.SCHEDULE || isFinishing() || isDestroyed()) return;
                showError(message);
            }
        });
    }

    private void loadRankingsTab() {
        rvFilterPills.setVisibility(View.GONE);
        activeCategoryUrl = YanRepository.getDynamicCategories().get(1).url;
        currentPage = 1;
        loadCategory(activeCategoryUrl, 1, false);
    }

    private void loadCategoriesTab() {
        rvFilterPills.setVisibility(View.VISIBLE);
        List<CategoryOption> dynamicCats = YanRepository.getDynamicCategories();
        List<PillAdapter.PillItem> cats = new ArrayList<>();
        for (CategoryOption c : dynamicCats) {
            cats.add(new PillAdapter.PillItem(c.slug, c.label));
        }
        filterPillAdapter.submitList(cats, 0);
        activeCategoryUrl = dynamicCats.get(0).url;
        currentPage = 1;
        loadCategory(activeCategoryUrl, 1, false);
    }

    private void loadCategory(String url, int page, boolean append) {
        cancelActiveRequest();
        final int token = ++tabRequestToken;
        showLoading();
        txtBrowseEmpty.setVisibility(View.GONE);
        activeRequestHandle = repo.loadCategoryPage(url, page, new YanRepository.Callback<YanRepository.PageResult>() {
            @Override
            public void onSuccess(YanRepository.PageResult result) {
                if (token != tabRequestToken
                        || (currentTab != TabMode.CATEGORIES && currentTab != TabMode.RANKINGS)
                        || isFinishing() || isDestroyed()) {
                    return;
                }
                currentPage = page;
                hasNextPage = result.hasNext;
                if (append) {
                    browseAdapter.appendItems(result.items);
                } else {
                    browseAdapter.submitList(result.items);
                    rvBrowseGrid.scrollToPosition(0);
                }
                btnLoadMore.setVisibility(hasNextPage ? View.VISIBLE : View.GONE);
                txtBrowseEmpty.setText(R.string.empty_category);
                txtBrowseEmpty.setVisibility((!append && result.items.isEmpty()) ? View.VISIBLE : View.GONE);
                hideOverlays(true);
            }

            @Override
            public void onError(String message) {
                if (token != tabRequestToken
                        || (currentTab != TabMode.CATEGORIES && currentTab != TabMode.RANKINGS)
                        || isFinishing() || isDestroyed()) {
                    return;
                }
                showError(message);
            }
        });
    }

    private void loadLibraryTab() {
        rvFilterPills.setVisibility(View.VISIBLE);
        int histCount = store.getHistory().size();
        int favCount = store.getFavorites().size();
        List<PillAdapter.PillItem> pills = new ArrayList<>();
        pills.add(new PillAdapter.PillItem("history", getString(R.string.history_title_count, histCount)));
        pills.add(new PillAdapter.PillItem("favorites", getString(R.string.favorites_title_count, favCount)));
        if (histCount > 0) {
            pills.add(new PillAdapter.PillItem("clear_history", getString(R.string.clear_history)));
        }
        filterPillAdapter.submitList(pills, libraryMode);
        showLibraryMode(libraryMode);
    }

    private void showLibraryMode(int mode) {
        btnLoadMore.setVisibility(View.GONE);
        List<MovieItem> items = mode == 0 ? store.getHistoryAsMovies() : store.getFavorites();
        browseAdapter.submitList(items);
        txtBrowseEmpty.setText(mode == 0
                ? R.string.empty_history_tv
                : R.string.empty_favorites_hint);
        txtBrowseEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openSeriesDetail(MovieItem item) {
        Intent intent = new Intent(this, DetailActivity.class);
        intent.putExtra(DetailActivity.EXTRA_SERIES_URL, item.url);
        intent.putExtra(DetailActivity.EXTRA_SERIES_TITLE, item.title);
        intent.putExtra(DetailActivity.EXTRA_SERIES_POSTER, item.posterUrl);
        intent.putExtra(DetailActivity.EXTRA_SERIES_BADGE, item.badge);
        startActivity(intent);
    }

    private static int getTodayScheduleIndex() {
        int dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
        switch (dow) {
            case Calendar.MONDAY: return 0;
            case Calendar.TUESDAY: return 1;
            case Calendar.WEDNESDAY: return 2;
            case Calendar.THURSDAY: return 3;
            case Calendar.FRIDAY: return 4;
            case Calendar.SATURDAY: return 5;
            case Calendar.SUNDAY: return 6;
            default: return 0;
        }
    }

    private void showLoading() {
        View cur = getCurrentFocus();
        if (cur != null && cur != loadingView && cur != btnRetry && cur != btnErrorOfflineLib) {
            lastFocusedBeforeOverlay = cur;
        }
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        loadingView.requestFocus();
    }

    private void showError(String msg) {
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        txtError.setText(msg);
        btnRetry.requestFocus();
    }

    private void hideOverlays(boolean restoreFocus) {
        boolean wasVisible = loadingView.getVisibility() == View.VISIBLE
                || errorView.getVisibility() == View.VISIBLE;
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
        if (restoreFocus && wasVisible) {
            uiHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (lastFocusedBeforeOverlay != null && lastFocusedBeforeOverlay.isShown()
                        && lastFocusedBeforeOverlay.isFocusable()) {
                    lastFocusedBeforeOverlay.requestFocus();
                } else if (currentTab == TabMode.HOME && heroCard != null && heroCard.isShown()) {
                    heroCard.requestFocus();
                } else if (currentTab != TabMode.HOME && rvBrowseGrid != null && browseAdapter.getItemCount() > 0) {
                    rvBrowseGrid.requestFocus();
                } else {
                    tabHome.requestFocus();
                }
            });
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (currentTab != TabMode.HOME) {
                switchTab(TabMode.HOME);
                tabHome.requestFocus();
                return true;
            }
            if (homeScroll != null && homeScroll.getScrollY() > 40) {
                homeScroll.smoothScrollTo(0, 0);
                if (heroCard != null) heroCard.requestFocus();
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastBackHomeMs > 2000L) {
                lastBackHomeMs = now;
                showToast("Nhấn Back lần nữa để thoát ứng dụng");
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }
}
