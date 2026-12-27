package com.yanhh3d.tv.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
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
import com.yanhh3d.tv.data.SessionEpisodeStore;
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
import java.util.Set;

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
    private RequestHandle activeLoadHandle;

    private View btnBack, btnPlayMain, btnFavorite, btnServerPref, btnAutoDowngrade, btnAutoNext, btnExpandSynopsis, btnRelatedMovies;
    private View detailResumeContainer;
    private ProgressBar detailResumeProgress;
    private ImageView imgPoster, imgDetailBg, imgFavorite;
    private TextView txtHeaderGenres, txtStatus, txtMetaInfo, txtTitle, txtOriginalTitle, txtDescription, txtResumeHint;
    private TextView txtPlayMain, txtFavorite, txtServerPref, txtAutoDowngrade, txtAutoNext;
    private RecyclerView rvChunks, rvEpisodes;
    private View loadingView, errorView;
    private TextView txtError, btnRetry, btnErrorBack;

    private PillAdapter chunkAdapter;
    private EpisodeAdapter episodeAdapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        repo = YanRepository.getInstance();
        store = WatchStore.getInstance(this);

        seriesUrl = getIntent().getStringExtra(EXTRA_SERIES_URL);
        initialTitle = getIntent().getStringExtra(EXTRA_SERIES_TITLE);
        initialPoster = getIntent().getStringExtra(EXTRA_SERIES_POSTER);
        initialBadge = getIntent().getStringExtra(EXTRA_SERIES_BADGE);

        bindViews();
        setupRecyclerViews();
        setupListeners();

        if (initialTitle != null) txtTitle.setText(initialTitle);
        if (initialPoster != null) {
            ImageLoader.getInstance().load(imgPoster, initialPoster, 380);
            ImageLoader.getInstance().load(imgDetailBg, initialPoster, 720);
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
        UiUtils.refreshReducedMotion(this);
        updateServerPrefUi();
        updateAutoDowngradeUi();
        updateAutoNextUi();
        if (detail != null) {
            refreshPlayButtonText();
            syncChunkToHistory();
            showChunk(activeChunkIndex);
        }
    }

    @Override
    protected void onDestroy() {
        if (activeLoadHandle != null) {
            activeLoadHandle.cancel();
            activeLoadHandle = null;
        }
        super.onDestroy();
    }

    private void bindViews() {
        btnBack = findViewById(R.id.btn_back);
        btnPlayMain = findViewById(R.id.btn_play_main);
        btnFavorite = findViewById(R.id.btn_favorite);
        btnServerPref = findViewById(R.id.btn_server_pref);
        btnAutoDowngrade = findViewById(R.id.btn_auto_downgrade);
        btnAutoNext = findViewById(R.id.btn_auto_next);
        btnExpandSynopsis = findViewById(R.id.btn_expand_synopsis);
        btnRelatedMovies = findViewById(R.id.btn_related_movies);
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
        btnErrorBack = findViewById(R.id.btn_error_back);
    }

    private static void disableChangeAnimations(RecyclerView rv) {
        if (rv != null && rv.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) rv.getItemAnimator()).setSupportsChangeAnimations(false);
        }
    }

    private void setupRecyclerViews() {
        rvChunks.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        disableChangeAnimations(rvChunks);
        chunkAdapter = new PillAdapter((pos, item) -> {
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

        // 5 columns gives Vietnamese episode labels ("Tập 120 TM") ample horizontal breathing room
        rvEpisodes.setLayoutManager(new GridLayoutManager(this, 5));
        disableChangeAnimations(rvEpisodes);
        episodeAdapter = new EpisodeAdapter((pos, ep) -> launchPlayerForEpisode(ep));
        rvEpisodes.setAdapter(episodeAdapter);
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> finish());
        btnRetry.setOnClickListener(v -> loadDetail());
        if (btnErrorBack != null) {
            btnErrorBack.setOnClickListener(v -> finish());
        }

        if (btnExpandSynopsis != null) {
            btnExpandSynopsis.setOnClickListener(v -> showFullSynopsisDialog());
        }
        if (btnRelatedMovies != null) {
            btnRelatedMovies.setOnClickListener(v -> showRelatedMoviesDialog());
        }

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

        View[] focusables = {btnBack, btnAutoNext, btnAutoDowngrade, btnExpandSynopsis, btnRelatedMovies,
                btnPlayMain, btnFavorite, btnServerPref, btnRetry, btnErrorBack};
        for (View fv : focusables) {
            if (fv == null) continue;
            fv.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.04f, 4f));
        }
    }

    private void showFullSynopsisDialog() {
        if (detail == null || detail.description.isEmpty()) return;
        new AlertDialog.Builder(this, R.style.Theme_YanTV_Dialog)
                .setTitle(detail.title.isEmpty() ? "Nội dung phim" : detail.title)
                .setMessage(detail.description)
                .setPositiveButton("Đóng", null)
                .show();
    }

    private void showRelatedMoviesDialog() {
        if (detail == null || detail.relatedMovies.isEmpty()) return;
        String[] labels = new String[detail.relatedMovies.size()];
        for (int i = 0; i < detail.relatedMovies.size(); i++) {
            MovieItem m = detail.relatedMovies.get(i);
            labels[i] = m.badge.isEmpty() ? m.title : (m.title + "  •  " + m.badge);
        }
        new AlertDialog.Builder(this, R.style.Theme_YanTV_Dialog)
                .setTitle(R.string.related_movies)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < detail.relatedMovies.size()) {
                        MovieItem chosen = detail.relatedMovies.get(which);
                        Intent intent = new Intent(this, DetailActivity.class);
                        intent.putExtra(EXTRA_SERIES_URL, chosen.url);
                        intent.putExtra(EXTRA_SERIES_TITLE, chosen.title);
                        intent.putExtra(EXTRA_SERIES_POSTER, chosen.posterUrl);
                        intent.putExtra(EXTRA_SERIES_BADGE, chosen.badge);
                        startActivity(intent);
                    }
                })
                .setNegativeButton("Đóng", null)
                .show();
    }

    private void loadDetail() {
        if (seriesUrl == null || seriesUrl.isEmpty()) {
            showError("Đường dẫn phim không hợp lệ.");
            return;
        }
        if (activeLoadHandle != null) {
            activeLoadHandle.cancel();
        }
        final int token = ++detailLoadToken;
        loadingView.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.GONE);
        loadingView.requestFocus();

        activeLoadHandle = repo.loadSeriesDetail(seriesUrl, new YanRepository.Callback<SeriesDetail>() {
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
                showError(message);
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
            ImageLoader.getInstance().load(imgPoster, d.posterUrl, 380);
            ImageLoader.getInstance().load(imgDetailBg, d.posterUrl, 720);
        }
        txtStatus.setText(!d.status.isEmpty() ? d.status : (!TextUtils.isEmpty(initialBadge) ? initialBadge : "4K"));
        txtHeaderGenres.setText(d.genres.isEmpty() ? "" : TextUtils.join("  •  ", d.genres));

        StringBuilder meta = new StringBuilder();
        if (!d.duration.isEmpty()) meta.append("Thời lượng: ").append(d.duration).append("\n");
        if (!d.schedule.isEmpty()) meta.append(d.schedule).append("\n");
        if (!d.episodes.isEmpty()) meta.append("Tổng số tập: ").append(d.episodes.size());
        txtMetaInfo.setText(meta.toString().trim());

        txtDescription.setText(d.description);
        if (btnExpandSynopsis != null) {
            btnExpandSynopsis.setVisibility(d.description.length() > 160 ? View.VISIBLE : View.GONE);
        }
        if (btnRelatedMovies != null) {
            btnRelatedMovies.setVisibility(d.relatedMovies.isEmpty() ? View.GONE : View.VISIBLE);
        }
        refreshPlayButtonText();
        rebuildOrderedEpisodes();
        if (d.episodes.isEmpty()) {
            btnFavorite.requestFocus();
        } else {
            btnPlayMain.requestFocus();
        }
    }

    private void refreshPlayButtonText() {
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        boolean empty = detail != null && detail.episodes.isEmpty();
        btnPlayMain.setEnabled(!empty);
        btnPlayMain.setFocusable(!empty);
        btnPlayMain.setAlpha(empty ? 0.5f : 1f);
        if (empty) {
            txtPlayMain.setText(R.string.no_episodes);
        } else if (hist != null && !hist.epTitle.isEmpty()) {
            if (hist.hasResumablePosition()) {
                txtPlayMain.setText(getString(
                        R.string.watch_continue_ep_pos,
                        hist.epTitle,
                        UiUtils.formatClockMs(hist.positionMs)));
            } else {
                txtPlayMain.setText(getString(R.string.watch_continue_ep, hist.epTitle));
            }
        } else if (detail != null && !detail.episodes.isEmpty()) {
            txtPlayMain.setText(getString(R.string.watch_ep, detail.episodes.get(0).title));
        } else {
            txtPlayMain.setText(R.string.watch_now);
        }

        if (detailResumeContainer != null && detailResumeProgress != null && txtResumeHint != null) {
            if (hist != null && hist.durationMs > 0L && hist.positionMs > 0L) {
                detailResumeContainer.setVisibility(View.VISIBLE);
                detailResumeProgress.setProgress(hist.getProgressPermille());
                if (hist.isCompleted()) {
                    txtResumeHint.setText(getString(R.string.resume_completed, hist.epTitle));
                } else {
                    long remainMs = Math.max(0L, hist.durationMs - hist.positionMs);
                    long remainMin = Math.max(1L, Math.round(remainMs / 60_000.0));
                    txtResumeHint.setText(getString(
                            R.string.resume_remaining,
                            hist.epTitle,
                            UiUtils.formatClockMs(hist.positionMs),
                            UiUtils.formatClockMs(hist.durationMs),
                            remainMin));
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
            episodeAdapter.submitList(Collections.emptyList(), "", Collections.emptySet());
            return;
        }
        int start = Math.max(0, chunkIdx * CHUNK_SIZE);
        if (start >= orderedEpisodes.size()) {
            start = 0;
        }
        int end = Math.min(orderedEpisodes.size(), start + CHUNK_SIZE);
        WatchHistoryItem hist = store.findHistoryForSeries(seriesUrl);
        String activeSlug = hist != null ? hist.epSlug : "";
        Set<String> watched = store.getWatchedEpisodesForSeries(seriesUrl);
        episodeAdapter.submitList(orderedEpisodes.subList(start, end), activeSlug, watched);
    }

    private void launchPlayerForEpisode(EpisodeItem ep) {
        if (detail == null || ep == null) return;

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
        // Use in-memory SessionEpisodeStore to prevent TransactionTooLargeException on 500–2000 ep Donghua series
        String sessionToken = SessionEpisodeStore.put(ascList, servers);

        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_URL, seriesUrl);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_TITLE, !detail.title.isEmpty() ? detail.title : initialTitle);
        intent.putExtra(PlayerActivity.EXTRA_SERIES_POSTER, !detail.posterUrl.isEmpty() ? detail.posterUrl : initialPoster);
        intent.putExtra(PlayerActivity.EXTRA_POST_ID, !ep.postId.isEmpty() ? ep.postId : detail.postId);
        intent.putExtra(PlayerActivity.EXTRA_EP_INDEX, epIdx);
        intent.putExtra(PlayerActivity.EXTRA_SESSION_TOKEN, sessionToken);
        if (ascList.size() <= SessionEpisodeStore.SAFE_INTENT_EPISODE_LIMIT) {
            intent.putExtra(PlayerActivity.EXTRA_EPISODES, ascList);
            intent.putExtra(PlayerActivity.EXTRA_SERVERS, servers);
        }
        ImageLoader.trimToHalf();
        YanRepository.trimHtmlMemoryCacheOnly();
        startActivity(intent);
    }

    private void updateFavoriteUi() {
        boolean fav = store.isFavorite(seriesUrl);
        imgFavorite.setImageResource(fav ? R.drawable.ic_bookmark_filled : R.drawable.ic_bookmark);
        txtFavorite.setText(fav ? R.string.favorited : R.string.favorite);
    }

    private void updateServerPrefUi() {
        txtServerPref.setText(getString(R.string.source_pref_label, store.getAudioPrefLabel()));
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
