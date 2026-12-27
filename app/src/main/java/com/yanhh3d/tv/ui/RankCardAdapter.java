package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.List;

public class RankCardAdapter extends RecyclerView.Adapter<RankCardAdapter.VH> {

    private final List<MovieItem> items = new ArrayList<>();
    private final MovieCardAdapter.OnMovieClickListener listener;

    public RankCardAdapter(MovieCardAdapter.OnMovieClickListener listener) {
        this.listener = listener;
        setHasStableIds(true);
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
            int old = items.size();
            items.clear();
            items.addAll(next);
            if (old > 0 && next.isEmpty()) {
                notifyItemRangeRemoved(0, old);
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
                return a.rank == b.rank
                        && a.title.equals(b.title)
                        && a.badge.equals(b.badge)
                        && a.posterUrl.equals(b.posterUrl);
            }
        });
        items.clear();
        items.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_rank_card, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        MovieItem m = items.get(position);
        int displayRank = m.rank > 0 ? m.rank : (position + 1);
        holder.rank.setText(String.valueOf(displayRank));
        holder.rank.setTextColor(holder.itemView.getResources().getColor(
                displayRank <= 3 ? R.color.accent_gold : R.color.text_secondary,
                holder.itemView.getContext().getTheme()));
        holder.title.setText(m.title);
        holder.badge.setText(m.badge);
        holder.itemView.setContentDescription("Hạng " + displayRank + ", " + m.title
                + (m.badge.isEmpty() ? "" : ", " + m.badge));
        ImageLoader.getInstance().load(holder.poster, m.posterUrl, 180);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class VH extends RecyclerView.ViewHolder {
        final TextView rank;
        final ImageView poster;
        final TextView title;
        final TextView badge;

        VH(@NonNull View itemView) {
            super(itemView);
            rank = itemView.findViewById(R.id.txt_rank);
            poster = itemView.findViewById(R.id.img_poster);
            title = itemView.findViewById(R.id.txt_title);
            badge = itemView.findViewById(R.id.txt_badge);
            poster.setClipToOutline(true);

            itemView.setOnFocusChangeListener((v, hasFocus) -> {
                UiUtils.applyFocusScale(v, hasFocus, 1.04f, 6f);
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
        }
    }
}
