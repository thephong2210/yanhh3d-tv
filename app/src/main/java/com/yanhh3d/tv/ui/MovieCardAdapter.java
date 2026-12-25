package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.model.MovieItem;
import com.yanhh3d.tv.util.ImageLoader;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.List;

public class MovieCardAdapter extends RecyclerView.Adapter<MovieCardAdapter.VH> {

    public interface OnMovieClickListener {
        void onMovieClick(MovieItem item);
    }

    public interface OnMovieLongClickListener {
        void onMovieLongClick(MovieItem item);
    }

    private final List<MovieItem> items = new ArrayList<>();
    private final OnMovieClickListener listener;
    private OnMovieLongClickListener longClickListener;

    public MovieCardAdapter(OnMovieClickListener listener) {
        this.listener = listener;
    }

    public void setOnMovieLongClickListener(OnMovieLongClickListener longClickListener) {
        this.longClickListener = longClickListener;
    }

    public void submitList(List<MovieItem> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public void appendList(List<MovieItem> moreItems) {
        if (moreItems == null || moreItems.isEmpty()) {
            return;
        }
        int start = items.size();
        items.addAll(moreItems);
        notifyItemRangeInserted(start, moreItems.size());
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_movie_card, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        MovieItem item = items.get(position);
        holder.title.setText(item.title);

        if (!item.badge.isEmpty()) {
            holder.badge.setVisibility(View.VISIBLE);
            holder.badge.setText(item.badge);
        } else {
            holder.badge.setVisibility(View.GONE);
        }

        if (!item.subBadge.isEmpty()) {
            holder.subBadge.setVisibility(View.VISIBLE);
            holder.subBadge.setText(item.subBadge);
        } else {
            holder.subBadge.setVisibility(View.GONE);
        }

        if (item.progressPermille > 0) {
            holder.watchProgress.setVisibility(View.VISIBLE);
            holder.watchProgress.setProgress(item.progressPermille);
        } else {
            holder.watchProgress.setVisibility(View.GONE);
        }

        String a11y = item.badge.isEmpty() ? item.title : (item.title + ", " + item.badge);
        holder.itemView.setContentDescription(a11y);

        ImageLoader.getInstance().load(holder.poster, item.posterUrl);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onMovieClick(item);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) {
                longClickListener.onMovieLongClick(item);
                return true;
            }
            return false;
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            v.setTranslationZ(hasFocus ? UiUtils.dp(v.getContext(), 4) : 0f);
            UiUtils.applyFocusScale(v, hasFocus, 1.05f);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final View posterFrame;
        final ImageView poster;
        final TextView title;
        final TextView badge;
        final TextView subBadge;
        final ProgressBar watchProgress;

        VH(@NonNull View itemView) {
            super(itemView);
            posterFrame = itemView.findViewById(R.id.poster_frame);
            if (posterFrame != null) {
                posterFrame.setClipToOutline(true);
            }
            poster = itemView.findViewById(R.id.img_poster);
            title = itemView.findViewById(R.id.txt_title);
            badge = itemView.findViewById(R.id.txt_badge);
            subBadge = itemView.findViewById(R.id.txt_sub_badge);
            watchProgress = itemView.findViewById(R.id.watch_progress);
        }
    }
}
