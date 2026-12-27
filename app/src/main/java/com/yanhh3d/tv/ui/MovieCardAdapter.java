package com.yanhh3d.tv.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MovieCardAdapter extends RecyclerView.Adapter<MovieCardAdapter.VH> {

    public interface OnMovieClickListener {
        void onMovieClick(MovieItem item);
    }

    public interface OnMovieLongClickListener {
        boolean onMovieLongClick(MovieItem item);
    }

    private final List<MovieItem> items = new ArrayList<>();
    private final OnMovieClickListener listener;
    private OnMovieLongClickListener longClickListener;
    private boolean fillParentWidth = false;

    public MovieCardAdapter(OnMovieClickListener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    public void setFillParentWidth(boolean fill) {
        this.fillParentWidth = fill;
    }

    public void setOnMovieLongClickListener(OnMovieLongClickListener l) {
        this.longClickListener = l;
    }

    @Override
    public long getItemId(int position) {
        if (position < 0 || position >= items.size()) return RecyclerView.NO_ID;
        MovieItem m = items.get(position);
        return m.url.isEmpty() ? RecyclerView.NO_ID : UiUtils.stableId(m.url);
    }

    public void submitList(List<MovieItem> newItems) {
        List<MovieItem> next = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        if (items.isEmpty() || next.isEmpty()) {
            int oldSize = items.size();
            items.clear();
            items.addAll(next);
            if (oldSize > 0 && next.isEmpty()) {
                notifyItemRangeRemoved(0, oldSize);
            } else {
                notifyItemRangeInserted(0, next.size());
            }
            return;
        }
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return items.size();
            }

            @Override
            public int getNewListSize() {
                return next.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPos, int newPos) {
                return items.get(oldPos).url.equals(next.get(newPos).url);
            }

            @Override
            public boolean areContentsTheSame(int oldPos, int newPos) {
                MovieItem a = items.get(oldPos);
                MovieItem b = next.get(newPos);
                return a.title.equals(b.title)
                        && a.posterUrl.equals(b.posterUrl)
                        && a.badge.equals(b.badge)
                        && a.subBadge.equals(b.subBadge)
                        && a.progressPermille == b.progressPermille;
            }
        });
        items.clear();
        items.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    public void appendItems(List<MovieItem> more) {
        if (more == null || more.isEmpty()) return;
        Set<String> seen = new HashSet<>(Math.max(16, items.size() * 2));
        for (MovieItem existing : items) {
            if (existing != null && existing.url != null && !existing.url.isEmpty()) {
                seen.add(existing.url);
            }
        }
        List<MovieItem> unique = new ArrayList<>(more.size());
        for (MovieItem m : more) {
            if (m != null && m.url != null && !m.url.isEmpty() && seen.add(m.url)) {
                unique.add(m);
            }
        }
        if (unique.isEmpty()) return;
        int start = items.size();
        items.addAll(unique);
        notifyItemRangeInserted(start, unique.size());
    }

    public int getItemCount() {
        return items.size();
    }

    public MovieItem getItemAt(int position) {
        if (position < 0 || position >= items.size()) return null;
        return items.get(position);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_movie_card, parent, false);
        if (fillParentWidth) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    mlp.setMarginEnd(UiUtils.dp(parent.getContext(), 6));
                    mlp.setMarginStart(UiUtils.dp(parent.getContext(), 6));
                }
                v.setLayoutParams(lp);
            }
        }
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        MovieItem m = items.get(position);
        Context ctx = holder.itemView.getContext();
        holder.title.setText(m.title);

        if (!m.badge.isEmpty()) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(m.badge);
            String lower = m.badge.toLowerCase(Locale.ROOT);
            if (lower.contains("mới") || lower.contains("new")) {
                holder.badge.setBackgroundResource(R.drawable.bg_badge_new);
                holder.badge.setTextColor(ctx.getResources().getColor(R.color.badge_new_text, ctx.getTheme()));
            } else {
                holder.badge.setBackgroundResource(R.drawable.bg_badge_4k);
                holder.badge.setTextColor(ctx.getResources().getColor(R.color.accent_gold, ctx.getTheme()));
            }
        } else {
            holder.badge.setVisibility(View.GONE);
        }

        if (!m.subBadge.isEmpty()) {
            holder.subBadge.setVisibility(View.VISIBLE);
            holder.subBadge.setText(m.subBadge);
        } else {
            holder.subBadge.setVisibility(View.GONE);
        }

        if (m.progressPermille > 0) {
            holder.progress.setVisibility(View.VISIBLE);
            holder.progress.setProgress(m.progressPermille);
        } else {
            holder.progress.setVisibility(View.GONE);
        }

        StringBuilder cd = new StringBuilder(m.title);
        if (!m.badge.isEmpty()) cd.append(", ").append(m.badge);
        if (!m.subBadge.isEmpty()) cd.append(", ").append(m.subBadge);
        holder.itemView.setContentDescription(cd.toString());

        ImageLoader.getInstance().load(holder.poster, m.posterUrl, 340);
    }

    final class VH extends RecyclerView.ViewHolder {
        final View posterFrame;
        final ImageView poster;
        final TextView title;
        final TextView badge;
        final TextView subBadge;
        final ProgressBar progress;

        VH(@NonNull View itemView) {
            super(itemView);
            posterFrame = itemView.findViewById(R.id.poster_frame);
            poster = itemView.findViewById(R.id.img_poster);
            title = itemView.findViewById(R.id.txt_title);
            badge = itemView.findViewById(R.id.txt_badge);
            subBadge = itemView.findViewById(R.id.txt_sub_badge);
            progress = itemView.findViewById(R.id.watch_progress);
            posterFrame.setClipToOutline(true);

            itemView.setOnFocusChangeListener((v, hasFocus) -> {
                UiUtils.applyFocusScale(v, hasFocus, 1.05f, 6f);
                title.setTextColor(v.getResources().getColor(
                        hasFocus ? R.color.accent_gold : R.color.text_primary,
                        v.getContext().getTheme()));
            });
            itemView.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos >= 0 && pos < items.size() && listener != null) {
                    listener.onMovieClick(items.get(pos));
                }
            });
            itemView.setOnLongClickListener(v -> {
                int pos = getBindingAdapterPosition();
                return pos >= 0 && pos < items.size()
                        && longClickListener != null
                        && longClickListener.onMovieLongClick(items.get(pos));
            });
        }
    }
}
