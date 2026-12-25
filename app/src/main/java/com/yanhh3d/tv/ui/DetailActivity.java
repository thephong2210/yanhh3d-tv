package com.yanhh3d.tv.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanParser;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.model.SeriesDetail;
import com.yanhh3d.tv.model.ServerOption;
import com.yanhh3d.tv.model.WatchHistoryItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DetailActivity extends AppCompatActivity {

    public static final String EXTRA_SERIES_URL = "extra_series_url";
    public static final String EXTRA_SERIES_TITLE = "extra_series_title";
    public static final String EXTRA_SERIES_POSTER = "extra_series_poster";
    public static final String EXTRA_SERIES_BADGE = "extra_series_badge";

    private static final int CHUNK_SIZE = 30;

    private YanRepository repo;
    private WatchStore store;

    private String seriesUrl, initialTitle, initialPoster, initialBadge;
    private SeriesDetail detail;
    private final List<EpisodeItem> orderedEpisodes = new ArrayList<>();
    private boolean newestFirst = true;
    private int activeChunkIndex = 0;
    private int detailLoadToken = 0;

    private View btnBack, btnPlayMain, btnFavorite, btnServerPref, btnAutoDowngrade, btnAutoNext;
    private View detailResumeContainer;
    private ProgressBar detailResumeProgress;
    private ImageView imgPoster, imgDetailBg, imgFavorite;
    private TextView txtHeaderGenres, txtStatus, txtMetaInfo, txtTitle, txtOriginalTitle, txtDescription, txtResumeHint;
    private TextView txtPlayMain, txtFavorite, txtServerPref, txtAutoDowngrade, txtAutoNext;
    private RecyclerView rvChunks, rvEpisodes;
    private View loadingView, errorView;
    private TextView txtError, btnRetry;

    private PillAdapter chunkAdapter;
    private EpisodeAdapter episodeAdapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        repo = YanRepository.getInstance();
        store = new WatchStore(this);

        seriesUrl = getIntent().getStringExtra(EXTRA_SERIES_URL);
        initialTitle = getIntent().getStringExtra(EXTRA_SERIES_TITLE);
        initialPoster = getIntent().getStringExtra(EXTRA_SERIES_POSTER);
        initialBadge = getIntent().getStringExtra(EXTRA_SERIES_BADGE);

        bindViews();
        setupRecyclerViews();
        setupListeners();

        if (initialTitle != null) txtTitle.setText(initialTitle);
        if (initialPoster != null) {
            ImageLoader.getInstance().load(imgPoster, initialPoster);
            ImageLoader.getInstance().load(imgDetailBg, initialPoster);
        }
        if (initialBadge != null && !initialBadge.isEmpty()) txtStatus.setText(initialBadge);
        updateFavoriteUi();
        updateServerPrefUi();
        updateAutoDowngradeUi();
        updateAutoNextUi();

        loadDetail();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateServerPrefUi();
        updateAutoDowngradeUi();
        updateAutoNextUi();
        if (detail != null) {
            refreshPlayButtonText();
            syncChunkToHistory();
            showChunk(activeChunkIndex);
        }
    }

    private void bindViews() {
        btnBack = findViewById(R.id.btn_back);
        btnPlayMain = findViewById(R.id.btn_play_main);
        btnFavorite = findViewById(R.id.btn_favorite);
        btnServerPref = findViewById(R.id.btn_server_pref);
        btnAutoDowngrade = findViewById(R.id.btn_auto_downgrade);
        btnAutoNext = findViewById(R.id.btn_auto_next);
        detailResumeContainer = findViewById(R.id.detail_resume_container);
        detailResumeProgress = findViewById(R.id.detail_resume_progress);

        imgPoster = findViewById(R.id.img_poster);
        imgPoster.setClipToOutline(true);
        imgDetailBg = findViewById(R.id.img_detail_bg);
        imgFavorite = findViewById(R.id.img_favorite);
        txtHeaderGenres = findViewById(R.id.txt_header_genres);
        txtStatus = findViewById(R.id.txt_status);
        txtMetaInfo = findViewById(R.id.txt_meta_info);
        txtTitle = findViewById(R.id.txt_title);
        txtOriginalTitle = findViewById(R.id.txt_original_title);
        txtDescription = findViewById(R.id.txt_description);
        txtResumeHint = findViewById(R.id.txt_resume_hint);
        txtPlayMain = findViewById(R.id.txt_play_main);
        txtFavorite = findViewById(R.id.txt_favorite);
        txtServerPref = findViewById(R.id.txt_server_pref);
        txtAutoDowngrade = findViewById(R.id.txt_auto_downgrade);
        txtAutoNext = findViewById(R.id.txt_auto_next);

        rvChunks = findViewById(R.id.rv_ep_chunks);
        rvEpisodes = findViewById(R.id.rv_episodes);
        loadingView = findViewById(R.id.loading_view);
        errorView = findViewById(R.id.error_view);
        txtError = findViewById(R.id.txt_error);
        btnRetry = findViewById(R.id.btn_retry);
    }

    private void setupRecyclerViews() {
        rvChunks.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        chunkAdapter = new PillAdapter((item, pos) -> {
            if ("toggle_order".equals(item.id)) {
                newestFirst = !newestFirst;
                rebuildOrderedEpisodes();
                return;
            }
            int chunkIdx = pos - 1;
            if (chunkIdx >= 0) {
                activeChunkIndex = chunkIdx;
                showChunk(activeChunkIndex);
            }
        });
        rvChunks.setAdapter(chunkAdapter);

        rvEpisodes.setLayoutManager(new GridLayoutManager(this, 6));
        episodeAdapter = new EpisodeAdapter(this::launchPlayerForEpisode);
        rvEpisodes.setAdapter(episodeAdapter);
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> finish());
        btnRetry.setOnClickListener(v -> loadDetail());

        btnFavorite.setOnClickListener(v -> {
            String title = detail != null && !detail.title.isEmpty() ? detail.title : (initialTitle == null ? "" : initialTitle);
            String poster = detail != null && !detail.posterUrl.isEmpty() ? detail.posterUrl : (initialPoster == null ? "" : initialPoster);
            String badge = detail != null && !detail.status.isEmpty() ? detail.status : (initialBadge == null ? "" : initialBadge);
            store.toggleFavorite(new MovieItem(title, seriesUrl, poster, badge, "", 0));
            updateFavoriteUi();
        });

        btnServerPref.setOnClickListener(v -> {
            store.cycleAudioQualityPreference();
            updateServerPrefUi();
        });

        btnAutoDowngrade.setOnClickListener(v -> {
            store.toggleAutoDowngradeOnLag();
            updateAutoDowngradeUi();
        });

        btnAutoNext.setOnClickListener(v -> {
            store.toggleAutoNextEpisode();
            updateAutoNextUi();
        });

        btnPlayMain.setOnClickListener(v -> {
            if (detail == null || detail.episodes.isEmpty()) {
                return;
            }
            EpisodeItem target = findPrimaryEpisode();
            if (target != null) {
                launchPlayerForEpisode(target);
            }
        });

        View[] focusables = {btnBack, btnAutoNext, btnAutoDowngrade, btnPlayMain, btnFavorite, btnServerPref, btnRetry};
        for (View fv : focusables) {
            fv.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.04f));
        }
    }

    private void loadDetail() {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            showError("Đường dẫn phim không hợp lệ.");
            return;
        }
        final int token = ++detailLoadToken;
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);

        repo.loadSeriesDetail(seriesUrl, new YanRepository.Callback<SeriesDetail>() {
            @Override
            public void onSuccess(SeriesDetail result) {
                if (token != detailLoadToken || isFinishing() || isDestroyed()) return;
                loadingView.setVisibility(View.GONE);
                detail = result;
                bindDetail(result);
            }

            @Override
            public void onError(String message) {
                if (token != detailLoadToken || isFinishing() || isDestroyed()) return;
                loadingView.setVisibility(View.GONE);
                errorView.setVisibility(View.VISIBLE);
                txtError.setText(message);
                btnRetry.requestFocus();
            }
        });
    }

    private void bindDetail(SeriesDetail d) {
        if (!d.title.isEmpty()) txtTitle.setText(d.title);
        if (!d.originalTitle.isEmpty()) {
            txtOriginalTitle.setVisibility(View.VISIBLE);
            txtOriginalTitle.setText(d.originalTitle);
        } else {
            txtOriginalTitle.setVisibility(View.GONE);
        }
        if (!d.posterUrl.isEmpty()) {
            ImageLoader.getInstance().load(imgPoster, d.posterUrl);
            ImageLoader.getInstance().load(imgDetailBg, d.posterUrl);
        }
        txtStatus.setText(!d.status.isEmpty() ? d.status : (!TextUtils.isEmpty(initialBadge) ? initialBadge : "4K"));
        txtHeaderGenres.setText(d.genres.isEmpty() ? "" : TextUtils.join("  •  ", d.genres));

        StringBuilder meta = new StringBuilder();
        if (!d.duration.isEmpty()) meta.append("Thời lượng: ").append(d.duration).append("\n");
        if (!d.schedule.isEmpty()) meta.append(d.schedule).append("\n");
        if (!d.episodes.isEmpty()) meta.append("Tổng số tập: ").append(d.episodes.size());
        txtMetaInfo.setText(meta.toString().trim());

        txtDescription.setText(d.description);
        refreshPlayButtonText();
        rebuildOrderedEpisodes();
        btnPlayMain.requestFocus();
    }

    private void refreshPlayButtonText() {
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        boolean empty = detail != null && detail.episodes.isEmpty();
        btnPlayMain.setEnabled(!empty);
        btnPlayMain.setAlpha(empty ? 0.5f : 1f);
        if (empty) {
            txtPlayMain.setText("Chưa có tập phim");
        } else if (hist != null && !hist.epTitle.isEmpty()) {
            if (hist.hasResumablePosition()) {
                txtPlayMain.setText("Xem tiếp " + hist.epTitle + " (" + UiUtils.formatClockMs(hist.positionMs) + ")");
            } else {
                txtPlayMain.setText("Xem tiếp " + hist.epTitle);
            }
        } else if (detail != null && !detail.episodes.isEmpty()) {
            txtPlayMain.setText("Xem " + detail.episodes.get(0).title);
        } else {
            txtPlayMain.setText(R.string.watch_now);
        }

        if (detailResumeContainer != null && detailResumeProgress != null && txtResumeHint != null) {
            if (hist != null && hist.durationMs > 0L && hist.positionMs > 0L) {
                detailResumeContainer.setVisibility(View.VISIBLE);
                detailResumeProgress.setProgress(hist.getProgressPermille());
                if (hist.isCompleted()) {
                    txtResumeHint.setText("Đã xem xong " + hist.epTitle);
                } else {
                    long remainMs = Math.max(0L, hist.durationMs - hist.positionMs);
                    long remainMin = Math.max(1L, Math.round(remainMs / 60_000.0));
                    txtResumeHint.setText(hist.epTitle + "  •  " + UiUtils.formatClockMs(hist.positionMs)
                            + " / " + UiUtils.formatClockMs(hist.durationMs)
                            + "  (còn ~" + remainMin + " phút)");
                }
            } else {
                detailResumeContainer.setVisibility(View.GONE);
            }
        }
    }

    private EpisodeItem findPrimaryEpisode() {
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        if (hist != null && detail != null) {
            for (EpisodeItem ep : detail.episodes) {
                if (ep.slug.equals(hist.epSlug)) {
                    return ep;
                }
            }
        }
        return (detail != null && !detail.episodes.isEmpty()) ? detail.episodes.get(0) : null;
    }

    private void rebuildOrderedEpisodes() {
        if (detail == null) return;
        orderedEpisodes.clear();
        orderedEpisodes.addAll(detail.episodes);

        // Normalize ordering according to newestFirst toggle
        if (orderedEpisodes.size() > 1) {
            boolean currentlyNewestFirst = YanParser.isNewestFirstOrder(orderedEpisodes);
            if (newestFirst != currentlyNewestFirst) {
                Collections.reverse(orderedEpisodes);
            }
        }

        List<PillAdapter.PillItem> pills = new ArrayList<>();
        pills.add(new PillAdapter.PillItem("toggle_order", newestFirst ? "Thứ tự: Mới → Cũ" : "Thứ tự: Cũ → Mới"));

        int total = orderedEpisodes.size();
        for (int start = 0; start < total; start += CHUNK_SIZE) {
            int end = Math.min(total - 1, start + CHUNK_SIZE - 1);
            String label = orderedEpisodes.get(start).title + " - " + orderedEpisodes.get(end).title;
            if (start == end) {
                label = orderedEpisodes.get(start).title;
            }
            pills.add(new PillAdapter.PillItem("chunk_" + start, label));
        }

        activeChunkIndex = 0;
        syncChunkToHistory();
        chunkAdapter.submitList(pills, pills.size() > 1 ? (1 + activeChunkIndex) : -1);
        showChunk(activeChunkIndex);
    }

    private void syncChunkToHistory() {
        if (orderedEpisodes.isEmpty()) return;
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        if (hist == null || hist.epSlug.isEmpty()) return;
        for (int i = 0; i < orderedEpisodes.size(); i++) {
            if (hist.epSlug.equals(orderedEpisodes.get(i).slug)) {
                int targetChunk = i / CHUNK_SIZE;
                if (targetChunk != activeChunkIndex) {
                    activeChunkIndex = targetChunk;
                    chunkAdapter.setSelectedIndex(1 + activeChunkIndex);
                }
                return;
            }
        }
    }

    private void showChunk(int chunkIdx) {
        if (orderedEpisodes.isEmpty()) {
            episodeAdapter.submitList(Collections.emptyList(), "");
            return;
        }
        int start = Math.max(0, chunkIdx * CHUNK_SIZE);
        if (start >= orderedEpisodes.size()) {
            start = 0;
        }
        int end = Math.min(orderedEpisodes.size(), start + CHUNK_SIZE);
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        String activeSlug = hist != null ? hist.epSlug : "";
        episodeAdapter.submitList(orderedEpisodes.subList(start, end), activeSlug);
    }

    private void launchPlayerForEpisode(EpisodeItem ep) {
        if (detail == null || ep == null) return;

        // Build ascending episode list (1 -> N) for natural Prev/Next episode navigation
        ArrayList<EpisodeItem> ascList = new ArrayList<>(detail.episodes);
        if (ascList.size() > 1 && YanParser.isNewestFirstOrder(ascList)) {
            Collections.reverse(ascList);
        }

        int epIdx = 0;
        for (int i = 0; i < ascList.size(); i++) {
            if (ascList.get(i).slug.equals(ep.slug)) {
                epIdx = i;
                break;
            }
        }

        ArrayList<ServerOption> servers = new ArrayList<>(detail.servers);

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_URL, seriesUrl);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_TITLE, !detail.title.isEmpty() ? detail.title : initialTitle);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_POSTER, !detail.posterUrl.isEmpty() ? detail.posterUrl : initialPoster);
        intent.putExtra(PlayerActivity.EXTRA_POST_ID, !ep.postId.isEmpty() ? ep.postId : detail.postId);
        intent.putExtra(PlayerActivity.EXTRA_EPISODES, ascList);
        intent.putExtra(PlayerActivity.EXTRA_EP_INDEX, epIdx);
        intent.putExtra(PlayerActivity.EXTRA_SERVERS, servers);
        ImageLoader.clearMemoryCache();
        YanRepository.trimMemoryCache();
        startActivity(intent);
    }

    private void updateFavoriteUi() {
        boolean fav = store.isFavorite(seriesUrl);
        imgFavorite.setImageResource(fav ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark);
        txtFavorite.setText(fav ? "Đã thích" : "Yêu thích");
    }

    private void updateServerPrefUi() {
        txtServerPref.setText("Nguồn: " + store.getAudioPrefLabel());
    }

    private void updateAutoDowngradeUi() {
        if (txtAutoDowngrade != null) {
            txtAutoDowngrade.setText(store.getAutoDowngradeLabel());
            txtAutoDowngrade.setTextColor(getResources().getColor(
                    store.isAutoDowngradeOnLag() ? R.color.accent_gold : R.color.text_secondary,
                    getTheme()));
        }
    }

    private void updateAutoNextUi() {
        if (txtAutoNext != null) {
            txtAutoNext.setText(store.getAutoNextLabel());
            txtAutoNext.setTextColor(getResources().getColor(
                    store.isAutoNextEpisode() ? R.color.accent_gold : R.color.text_secondary,
                    getTheme()));
        }
    }

    private void showError(String msg) {
        loadingView.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
        txtError.setText(msg);
        btnRetry.requestFocus();
    }
}
