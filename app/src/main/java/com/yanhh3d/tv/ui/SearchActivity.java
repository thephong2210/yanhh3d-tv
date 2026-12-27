package com.yanhh3d.tv.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.data.RequestHandle;
import com.yanhh3d.tv.data.WatchStore;
import com.yanhh3d.tv.data.YanRepository;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.List;

public class SearchActivity extends AppCompatActivity {

    private static final int REQ_VOICE_SEARCH = 4001;

    private static final String[] QUICK_TAGS = {
            "Tiên Nghịch",
            "Phàm Nhân Tu Tiên",
            "Đấu Phá Thương Khung",
            "Thế Giới Hoàn Mỹ",
            "Thôn Phệ Tinh Không",
            "Mục Thần Ký",
            "Già Thiên",
            "Quang Âm Chi Ngoại",
            "Đấu La Đại Lục"
    };

    private YanRepository repo;
    private WatchStore store;
    private EditText edtSearch;
    private TextView btnDoSearch, txtEmpty, txtResultCount;
    private View btnBack, btnVoiceSearch, btnClearSearch, sectionRecent;
    private ProgressBar progressBar;
    private RecyclerView rvRecentTags, rvTags, rvResults;

    private PillAdapter recentAdapter;
    private MovieCardAdapter resultsAdapter;
    private TextView btnLoadMore;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;
    private RequestHandle activeSearchHandle;
    private int searchToken = 0;
    private String activeQuery = "";
    private int currentPage = 1;
    private boolean hasNextPage = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        repo = YanRepository.getInstance();
        store = WatchStore.getInstance(this);

        btnBack = findViewById(R.id.btn_back);
        btnVoiceSearch = findViewById(R.id.btn_voice_search);
        btnClearSearch = findViewById(R.id.btn_clear_search);
        sectionRecent = findViewById(R.id.section_recent_searches);
        edtSearch = findViewById(R.id.edt_search);
        btnDoSearch = findViewById(R.id.btn_do_search);
        txtEmpty = findViewById(R.id.txt_search_empty);
        txtResultCount = findViewById(R.id.txt_result_count);
        progressBar = findViewById(R.id.progress_search);
        rvRecentTags = findViewById(R.id.rv_recent_tags);
        rvTags = findViewById(R.id.rv_quick_tags);
        rvResults = findViewById(R.id.rv_search_results);
        btnLoadMore = findViewById(R.id.btn_search_load_more);

        btnBack.setOnClickListener(v -> finish());
        btnBack.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.05f, 4f));
        btnClearSearch.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.05f, 4f));
        btnDoSearch.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.04f, 4f));
        btnLoadMore.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.04f, 4f));

        setupVoiceSearch();

        btnClearSearch.setOnClickListener(v -> {
            edtSearch.setText("");
            edtSearch.requestFocus();
        });
        btnLoadMore.setOnClickListener(v -> {
            if (hasNextPage && !activeQuery.isEmpty()) {
                runFullSearchPage(activeQuery, currentPage + 1, true);
            }
        });

        resultsAdapter = new MovieCardAdapter(this::openDetail);
        resultsAdapter.setFillParentWidth(true);
        rvResults.setLayoutManager(new GridLayoutManager(this, computeGridSpanCount()));
        rvResults.setAdapter(resultsAdapter);
        disableChangeAnimations(rvResults);

        recentAdapter = new PillAdapter((pos, item) -> {
            if ("__clear__".equals(item.id)) {
                edtSearch.requestFocus();
                store.clearRecentSearches();
                refreshRecentSearches();
                return;
            }
            edtSearch.setText(item.label);
            edtSearch.setSelection(item.label.length());
            runFullSearch(item.label);
        });
        rvRecentTags.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvRecentTags.setAdapter(recentAdapter);
        disableChangeAnimations(rvRecentTags);
        refreshRecentSearches();

        List<PillAdapter.PillItem> tags = new ArrayList<>();
        for (String t : QUICK_TAGS) {
            tags.add(new PillAdapter.PillItem(t, t));
        }
        PillAdapter tagAdapter = new PillAdapter((pos, item) -> {
            edtSearch.setText(item.label);
            edtSearch.setSelection(item.label.length());
            runFullSearch(item.label);
        });
        rvTags.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rvTags.setAdapter(tagAdapter);
        disableChangeAnimations(rvTags);
        tagAdapter.submitList(tags, -1);

        btnDoSearch.setOnClickListener(v -> runFullSearch(edtSearch.getText().toString()));
        edtSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                runFullSearch(edtSearch.getText().toString());
                return true;
            }
            return false;
        });

        edtSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (pendingSearch != null) {
                    handler.removeCallbacks(pendingSearch);
                }
                String q = s.toString().trim();
                btnClearSearch.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                if (q.length() >= 2) {
                    pendingSearch = () -> runLiveSearch(q);
                    handler.postDelayed(pendingSearch, 400L);
                } else {
                    searchToken++;
                    if (activeSearchHandle != null) activeSearchHandle.cancel();
                    activeQuery = "";
                    hasNextPage = false;
                    progressBar.setVisibility(View.GONE);
                    btnLoadMore.setVisibility(View.GONE);
                    txtResultCount.setVisibility(View.GONE);
                    txtEmpty.setVisibility(View.GONE);
                    resultsAdapter.submitList(new ArrayList<>());
                }
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        edtSearch.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        UiUtils.refreshReducedMotion(this);
    }

    private void disableChangeAnimations(RecyclerView rv) {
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

    private void setupVoiceSearch() {
        if (btnVoiceSearch == null) return;
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        PackageManager pm = getPackageManager();
        if (intent.resolveActivity(pm) != null) {
            btnVoiceSearch.setVisibility(View.VISIBLE);
            btnVoiceSearch.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.05f, 4f));
            btnVoiceSearch.setOnClickListener(v -> {
                try {
                    Intent voiceIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                    voiceIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                    voiceIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
                    voiceIntent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói tên phim hoạt hình 3D...");
                    startActivityForResult(voiceIntent, REQ_VOICE_SEARCH);
                } catch (Throwable ignored) {
                    txtEmpty.setText(R.string.voice_search_unsupported);
                    txtEmpty.setVisibility(View.VISIBLE);
                }
            });
        } else {
            btnVoiceSearch.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOICE_SEARCH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (matches != null && !matches.isEmpty()) {
                String spoken = matches.get(0).trim();
                if (!spoken.isEmpty()) {
                    edtSearch.setText(spoken);
                    edtSearch.setSelection(spoken.length());
                    runFullSearch(spoken);
                }
            }
        }
    }

    private void refreshRecentSearches() {
        List<String> recent = store.getRecentSearches();
        if (recent.isEmpty()) {
            sectionRecent.setVisibility(View.GONE);
            return;
        }
        List<PillAdapter.PillItem> pills = new ArrayList<>();
        for (String q : recent) {
            pills.add(new PillAdapter.PillItem(q, q));
        }
        pills.add(new PillAdapter.PillItem("__clear__", getString(R.string.clear_search_history)));
        recentAdapter.submitList(pills, -1);
        sectionRecent.setVisibility(View.VISIBLE);
    }

    private void runLiveSearch(String query) {
        final int token = ++searchToken;
        btnLoadMore.setVisibility(View.GONE);
        hasNextPage = false;
        progressBar.setVisibility(View.VISIBLE);
        txtEmpty.setVisibility(View.GONE);
        activeSearchHandle = repo.liveSearch(query, new YanRepository.Callback<List<MovieItem>>() {
            @Override
            public void onSuccess(List<MovieItem> result) {
                if (token != searchToken || isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                resultsAdapter.submitList(result);
                updateResultCount(resultsAdapter.getItemCount(), false);
                txtEmpty.setText(R.string.no_results);
                txtEmpty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String message) {
                if (token != searchToken || isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                if (resultsAdapter.getItemCount() == 0) {
                    txtEmpty.setText(message);
                    txtEmpty.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void updateResultCount(int count, boolean hasMore) {
        if (count <= 0) {
            txtResultCount.setVisibility(View.GONE);
            return;
        }
        txtResultCount.setVisibility(View.VISIBLE);
        txtResultCount.setText(getString(
                hasMore ? R.string.search_result_count_more : R.string.search_result_count_exact,
                count));
    }

    private void runFullSearch(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return;
        }
        if (pendingSearch != null) {
            handler.removeCallbacks(pendingSearch);
        }
        store.addRecentSearch(q);
        refreshRecentSearches();
        activeQuery = q;
        runFullSearchPage(q, 1, false);
    }

    private void runFullSearchPage(String q, int page, boolean append) {
        if (activeSearchHandle != null) {
            activeSearchHandle.cancel();
        }
        final int token = ++searchToken;
        progressBar.setVisibility(View.VISIBLE);
        txtEmpty.setVisibility(View.GONE);
        if (!append) {
            btnLoadMore.setVisibility(View.GONE);
        }
        activeSearchHandle = repo.fullSearch(q, page, new YanRepository.Callback<YanRepository.PageResult>() {
            @Override
            public void onSuccess(YanRepository.PageResult result) {
                if (token != searchToken || isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                currentPage = page;
                hasNextPage = result.hasNext;
                if (append) {
                    resultsAdapter.appendItems(result.items);
                } else {
                    resultsAdapter.submitList(result.items);
                    rvResults.scrollToPosition(0);
                    if (!result.items.isEmpty()) {
                        rvResults.post(() -> {
                            if (token != searchToken || isFinishing() || isDestroyed()) return;
                            RecyclerView.ViewHolder vh = rvResults.findViewHolderForAdapterPosition(0);
                            if (vh != null) {
                                vh.itemView.requestFocus();
                            } else {
                                rvResults.requestFocus();
                            }
                        });
                    }
                }
                updateResultCount(resultsAdapter.getItemCount(), hasNextPage);
                btnLoadMore.setVisibility(hasNextPage ? View.VISIBLE : View.GONE);
                txtEmpty.setText(R.string.no_results);
                txtEmpty.setVisibility((!append && result.items.isEmpty()) ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onError(String message) {
                if (token != searchToken || isFinishing() || isDestroyed()) return;
                progressBar.setVisibility(View.GONE);
                if (!append) {
                    txtEmpty.setText(message);
                    txtEmpty.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void openDetail(MovieItem item) {
        Intent intent = new Intent(this, DetailActivity.class);
        intent.putExtra(DetailActivity.EXTRA_SERIES_URL, item.url);
        intent.putExtra(DetailActivity.EXTRA_SERIES_TITLE, item.title);
        intent.putExtra(DetailActivity.EXTRA_SERIES_POSTER, item.posterUrl);
        intent.putExtra(DetailActivity.EXTRA_SERIES_BADGE, item.badge);
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pendingSearch != null) {
            handler.removeCallbacks(pendingSearch);
        }
        if (activeSearchHandle != null) {
            activeSearchHandle.cancel();
            activeSearchHandle = null;
        }
    }
}
