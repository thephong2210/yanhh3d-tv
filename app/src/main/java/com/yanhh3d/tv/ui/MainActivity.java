package com.yanhh3d.tv.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.model.CategoryOption;
import com.yanhh3d.tv.model.HomeData;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.WatchHistoryItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private enum TabMode { HOME, SCHEDULE, RANKINGS, CATEGORIES, LIBRARY }

    private YanRepository repo;
    private WatchStore store;

    private TextView tabHome, tabSchedule, tabRankings, tabCategories, tabLibrary;
    private TextView btnAudioPref, txtTopClock, txtToastHint;
    private View btnSearch;

    private ScrollView homeScroll;
    private View heroCard;
    private ImageView heroPosterBg, heroPoster;
    private TextView heroBadge, heroTitle, heroSubtitle, heroPlayText;
    private LinearLayout heroDots;
    private LinearLayout sectionHistory;
    private TextView lblHomeSchedule, lblHomeTop;
    private RecyclerView rvHomeHistory, rvHomeUpdated, rvHomeSchedule, rvHomeTop;

    private LinearLayout browseContainer;
    private RecyclerView rvFilterPills, rvBrowseGrid;
    private TextView txtBrowseEmpty, btnLoadMore;

    private View loadingView, errorView;
    private TextView txtError, btnRetry;

    private MovieCardAdapter homeHistoryAdapter, homeUpdatedAdapter, homeScheduleAdapter, browseAdapter;
    private RankCardAdapter homeTopAdapter;
    private PillAdapter filterPillAdapter;

    private static final int MAX_HERO_SLIDES = 5;
    private static final long HERO_ROTATE_INTERVAL_MS = 8000L;
    private static final long CLOCK_INTERVAL_MS = 30_000L;

    private TabMode currentTab = TabMode.HOME;
    private HomeData cachedHome;
    private final List<MovieItem> heroSlides = new ArrayList<>();
    private int heroIndex = 0;
    private MovieItem currentHero;
    private String activeCategoryUrl = YanRepository.CATEGORIES.get(0).url;
    private int currentPage = 1;
    private boolean hasNextPage = false;
    private int libraryMode = 0;
    private int tabRequestToken = 0;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideToastTask = () -> {
        if (txtToastHint != null) txtToastHint.setVisibility(View.GONE);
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
        store = new WatchStore(this);

        bindViews();
        setupRecyclerViews();
        setupListeners();
        updateAudioPrefLabel();
        switchTab(TabMode.HOME);
    }

    @Override
    protected void onResume() {
        super.onResume();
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
        uiHandler.removeCallbacksAndMessages(null);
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
        txtTopClock = findViewById(R.id.txt_top_clock);
        txtToastHint = findViewById(R.id.txt_toast_hint);

        homeScroll = findViewById(R.id.home_scroll);
        heroCard = findViewById(R.id.hero_card);
        heroPosterBg = findViewById(R.id.hero_poster_bg);
        heroPoster = findViewById(R.id.hero_poster);
        heroBadge = findViewById(R.id.hero_badge);
        heroTitle = findViewById(R.id.hero_title);
        heroSubtitle = findViewById(R.id.hero_subtitle);
        heroPlayText = findViewById(R.id.hero_play_text);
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
    }

    private void setupRecyclerViews() {
        MovieCardAdapter.OnMovieClickListener openMovie = this::openSeriesDetail;

        homeHistoryAdapter = new MovieCardAdapter(openMovie);
        homeHistoryAdapter.setOnMovieLongClickListener(item -> {
            store.removeHistory(item.url);
            refreshHistorySection();
            showToast("Đã xóa \"" + item.title + "\" khỏi lịch sử");
        });
        homeUpdatedAdapter = new MovieCardAdapter(openMovie);
        homeScheduleAdapter = new MovieCardAdapter(openMovie);
        homeTopAdapter = new RankCardAdapter(openMovie);
        browseAdapter = new MovieCardAdapter(openMovie);
        browseAdapter.setOnMovieLongClickListener(item -> {
            if (currentTab == TabMode.LIBRARY && libraryMode == 0) {
                store.removeHistory(item.url);
                loadLibraryTab();
                showToast("Đã xóa \"" + item.title + "\" khỏi lịch sử");
            } else if (currentTab == TabMode.LIBRARY && libraryMode == 1) {
                store.toggleFavorite(item);
                loadLibraryTab();
                showToast("Đã bỏ yêu thích \"" + item.title + "\"");
            }
        });

        rvHomeHistory.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeHistory.setAdapter(homeHistoryAdapter);

        RecyclerView.RecycledViewPool sharedCardPool = new RecyclerView.RecycledViewPool();
        sharedCardPool.setMaxRecycledViews(0, 12);
        rvHomeHistory.setRecycledViewPool(sharedCardPool);

        rvHomeUpdated.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeUpdated.setAdapter(homeUpdatedAdapter);
        rvHomeUpdated.setRecycledViewPool(sharedCardPool);

        rvHomeSchedule.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeSchedule.setAdapter(homeScheduleAdapter);
        rvHomeSchedule.setRecycledViewPool(sharedCardPool);

        rvHomeTop.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvHomeTop.setAdapter(homeTopAdapter);

        rvFilterPills.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        filterPillAdapter = new PillAdapter((item, pos) -> {
            if (pos < 0) return;
            if (currentTab == TabMode.SCHEDULE) {
                loadScheduleDay(item.id);
            } else if (currentTab == TabMode.CATEGORIES) {
                if (pos < YanRepository.CATEGORIES.size()) {
                    CategoryOption cat = YanRepository.CATEGORIES.get(pos);
                    activeCategoryUrl = cat.url;
                    currentPage = 1;
                    loadCategory(activeCategoryUrl, 1, false);
                }
            } else if (currentTab == TabMode.LIBRARY) {
                if ("clear_history".equals(item.id)) {
                    store.clearHistory();
                    showToast("Đã xóa toàn bộ lịch sử xem");
                    loadLibraryTab();
                } else {
                    libraryMode = pos == 1 ? 1 : 0;
                    showLibraryMode(libraryMode);
                }
            }
        });
        rvFilterPills.setAdapter(filterPillAdapter);

        rvBrowseGrid.setLayoutManager(new GridLayoutManager(this, 5));
        rvBrowseGrid.setAdapter(browseAdapter);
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

        heroCard.setClipToOutline(true);
        heroCard.setOnClickListener(v -> {
            if (currentHero != null) {
                openSeriesDetail(currentHero);
            }
        });
        heroCard.setOnFocusChangeListener((v, hasFocus) -> {
            UiUtils.applyFocusScale(v, hasFocus, 1.015f);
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

        View[] focusables = {tabHome, tabSchedule, tabRankings, tabCategories, tabLibrary, btnAudioPref, btnSearch, btnLoadMore, btnRetry};
        for (View fv : focusables) {
            fv.setOnFocusChangeListener((v, hasFocus) -> UiUtils.applyFocusScale(v, hasFocus, 1.04f));
        }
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
        txtToastHint.setText(msg);
        txtToastHint.setVisibility(View.VISIBLE);
        uiHandler.postDelayed(hideToastTask, 2200L);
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
        ImageLoader.getInstance().load(heroPoster, currentHero.posterUrl);
        ImageLoader.getInstance().load(heroPosterBg, currentHero.posterUrl);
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
            heroPlayText.setText("Xem tiếp " + hist.epTitle);
        } else {
            heroPlayText.setText(R.string.watch_now);
        }
        if (heroSubtitle != null) {
            if (heroSlides.size() > 1) {
                heroSubtitle.setText("◀ ▶ Đổi phim nổi bật (" + (heroIndex + 1) + "/" + heroSlides.size()
                        + ")  •  Nhấn OK để xem thông tin & chọn tập");
            } else {
                heroSubtitle.setText("Nhấn OK để xem thông tin & chọn tập nhanh");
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

    private void switchTab(TabMode mode) {
        currentTab = mode;
        tabRequestToken++;
        tabHome.setSelected(mode == TabMode.HOME);
        tabSchedule.setSelected(mode == TabMode.SCHEDULE);
        tabRankings.setSelected(mode == TabMode.RANKINGS);
        tabCategories.setSelected(mode == TabMode.CATEGORIES);
        tabLibrary.setSelected(mode == TabMode.LIBRARY);

        hideOverlays();

        if (mode == TabMode.HOME) {
            homeScroll.setVisibility(View.VISIBLE);
            browseContainer.setVisibility(View.GONE);
            if (cachedHome == null) {
                loadHomeData(false);
            } else {
                bindHomeData(cachedHome);
            }
        } else {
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
        final int token = ++tabRequestToken;
        showLoading();
        repo.loadHome(forceRefresh, new YanRepository.Callback<HomeData>() {
            @Override
            public void onSuccess(HomeData result) {
                if (token != tabRequestToken || currentTab != TabMode.HOME || isFinishing() || isDestroyed()) return;
                hideOverlays();
                cachedHome = result;
                bindHomeData(result);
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
        final int token = ++tabRequestToken;
        showLoading();
        txtBrowseEmpty.setVisibility(View.GONE);
        repo.loadScheduleDay(dayId, new YanRepository.Callback<List<MovieItem>>() {
            @Override
            public void onSuccess(List<MovieItem> result) {
                if (token != tabRequestToken || currentTab != TabMode.SCHEDULE || isFinishing() || isDestroyed()) return;
                hideOverlays();
                browseAdapter.submitList(result);
                txtBrowseEmpty.setText("Không có lịch chiếu cho ngày này.");
                txtBrowseEmpty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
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
        activeCategoryUrl = YanParserUrlRankings();
        currentPage = 1;
        loadCategory(activeCategoryUrl, 1, false);
    }

    private String YanParserUrlRankings() {
        return YanRepository.CATEGORIES.get(1).url;
    }

    private void loadCategoriesTab() {
        rvFilterPills.setVisibility(View.VISIBLE);
        List<PillAdapter.PillItem> cats = new ArrayList<>();
        for (CategoryOption c : YanRepository.CATEGORIES) {
            cats.add(new PillAdapter.PillItem(c.slug, c.label));
        }
        filterPillAdapter.submitList(cats, 0);
        activeCategoryUrl = YanRepository.CATEGORIES.get(0).url;
        currentPage = 1;
        loadCategory(activeCategoryUrl, 1, false);
    }

    private void loadCategory(String url, int page, boolean append) {
        final int token = ++tabRequestToken;
        showLoading();
        txtBrowseEmpty.setVisibility(View.GONE);
        repo.loadCategoryPage(url, page, new YanRepository.Callback<YanRepository.PageResult>() {
            @Override
            public void onSuccess(YanRepository.PageResult result) {
                if (token != tabRequestToken
                        || (currentTab != TabMode.CATEGORIES && currentTab != TabMode.RANKINGS)
                        || isFinishing() || isDestroyed()) {
                    return;
                }
                hideOverlays();
                currentPage = page;
                hasNextPage = result.hasNext;
                if (append) {
                    browseAdapter.appendList(result.items);
                } else {
                    browseAdapter.submitList(result.items);
                    rvBrowseGrid.scrollToPosition(0);
                }
                btnLoadMore.setVisibility(hasNextPage ? View.VISIBLE : View.GONE);
                txtBrowseEmpty.setText("Chưa có phim nào trong mục này.");
                txtBrowseEmpty.setVisibility((!append && result.items.isEmpty()) ? View.VISIBLE : View.GONE);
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
        pills.add(new PillAdapter.PillItem("history", "Lịch sử đã xem (" + histCount + ")"));
        pills.add(new PillAdapter.PillItem("favorites", "Phim yêu thích (" + favCount + ")"));
        if (histCount > 0) {
            pills.add(new PillAdapter.PillItem("clear_history", "Xóa lịch sử"));
        }
        filterPillAdapter.submitList(pills, libraryMode);
        showLibraryMode(libraryMode);
    }

    private void showLibraryMode(int mode) {
        btnLoadMore.setVisibility(View.GONE);
        List<MovieItem> items = mode == 0 ? store.getHistoryAsMovies() : store.getFavorites();
        browseAdapter.submitList(items);
        txtBrowseEmpty.setText(mode == 0
                ? "Bạn chưa xem bộ phim nào trên TV."
                : "Chưa có phim yêu thích. Nhấn Yêu thích trong trang chi tiết phim.");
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
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
    }

    private void showError(String msg) {
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        txtError.setText(msg);
        btnRetry.requestFocus();
    }

    private void hideOverlays() {
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.GONE);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && currentTab != TabMode.HOME) {
            switchTab(TabMode.HOME);
            tabHome.requestFocus();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
