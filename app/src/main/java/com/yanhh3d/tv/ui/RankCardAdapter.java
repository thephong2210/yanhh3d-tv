package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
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
    }

    public void submitList(List<MovieItem> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_rank_card, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        MovieItem item = items.get(position);
        int rankNum = item.rank > 0 ? item.rank : (position + 1);
        holder.rank.setText(String.valueOf(rankNum));
        holder.title.setText(item.title);
        holder.badge.setText(item.badge);
        ImageLoader.getInstance().load(holder.poster, item.posterUrl);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onMovieClick(item);
            }
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> {
            v.setTranslationZ(hasFocus ? UiUtils.dp(v.getContext(), 4) : 0f);
            UiUtils.applyFocusScale(v, hasFocus, 1.04f);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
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
        }
    }
}
