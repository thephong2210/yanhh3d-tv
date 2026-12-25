package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.List;

public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.VH> {

    public interface OnEpisodeClickListener {
        void onEpisodeClick(EpisodeItem episode);
    }

    private final List<EpisodeItem> items = new ArrayList<>();
    private final OnEpisodeClickListener listener;
    private String activeSlug = "";

    public EpisodeAdapter(OnEpisodeClickListener listener) {
        this.listener = listener;
    }

    public void submitList(List<EpisodeItem> newItems, String activeEpSlug) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        activeSlug = activeEpSlug == null ? "" : activeEpSlug;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_episode_chip, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        EpisodeItem ep = items.get(position);
        holder.label.setText(ep.title);
        holder.label.setSelected(ep.slug.equals(activeSlug));
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onEpisodeClick(ep);
            }
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> UiUtils.applyFocusScale(v, hasFocus, 1.05f));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView label;

        VH(@NonNull View itemView) {
            super(itemView);
            label = itemView.findViewById(R.id.txt_episode);
        }
    }
}
