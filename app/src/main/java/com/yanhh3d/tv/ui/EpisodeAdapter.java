package com.yanhh3d.tv.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.model.EpisodeItem;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class EpisodeAdapter extends RecyclerView.Adapter<EpisodeAdapter.VH> {

    public interface OnEpisodeClickListener {
        void onEpisodeClick(int position, EpisodeItem item);
    }

    private static final Object PAYLOAD_STATE = new Object();

    private final List<EpisodeItem> items = new ArrayList<>();
    private final OnEpisodeClickListener listener;
    private String highlightSlug = "";
    private Set<String> watchedSlugs = Collections.emptySet();

    public EpisodeAdapter(OnEpisodeClickListener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        if (position < 0 || position >= items.size()) return RecyclerView.NO_ID;
        EpisodeItem e = items.get(position);
        String key = e.slug + "|" + e.url;
        return key.equals("|") ? RecyclerView.NO_ID : UiUtils.stableId(key);
    }

    public void submitList(List<EpisodeItem> newItems, String activeSlug) {
        submitList(newItems, activeSlug, watchedSlugs);
    }

    public void submitList(List<EpisodeItem> newItems, String activeSlug, Set<String> watched) {
        List<EpisodeItem> next = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        String nextActive = activeSlug == null ? "" : activeSlug;
        Set<String> nextWatched = watched == null ? Collections.emptySet() : new HashSet<>(watched);
        String oldActive = this.highlightSlug;
        Set<String> oldWatched = this.watchedSlugs;

        this.highlightSlug = nextActive;
        this.watchedSlugs = nextWatched;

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
                EpisodeItem a = items.get(oldPos);
                EpisodeItem b = next.get(newPos);
                return a.slug.equals(b.slug) && a.url.equals(b.url);
            }

            @Override
            public boolean areContentsTheSame(int oldPos, int newPos) {
                EpisodeItem a = items.get(oldPos);
                EpisodeItem b = next.get(newPos);
                boolean selSame = oldActive.equals(a.slug) == nextActive.equals(b.slug);
                boolean watchSame = oldWatched.contains(a.slug) == nextWatched.contains(b.slug);
                return selSame && watchSame && a.title.equals(b.title);
            }

            @Override
            public Object getChangePayload(int oldPos, int newPos) {
                return PAYLOAD_STATE;
            }
        });
        items.clear();
        items.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_episode_chip, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        bindState(holder, items.get(position));
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            bindState(holder, items.get(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    private void bindState(VH holder, EpisodeItem ep) {
        Context ctx = holder.itemView.getContext();
        boolean isSelected = !highlightSlug.isEmpty() && highlightSlug.equals(ep.slug);
        boolean isWatched = watchedSlugs.contains(ep.slug);
        holder.label.setSelected(isSelected);
        holder.label.setBackgroundResource(isWatched && !isSelected
                ? R.drawable.bg_ep_chip_watched
                : R.drawable.bg_ep_chip);
        holder.label.setText(isWatched ? ("✓ " + ep.title) : ep.title);
        holder.label.setTextColor(ctx.getResources().getColor(
                isSelected ? R.color.text_primary : (isWatched ? R.color.text_secondary : R.color.text_primary),
                ctx.getTheme()));
        String cd = ep.title + (isSelected ? ", đang chọn" : (isWatched ? ", đã xem" : ""));
        holder.label.setContentDescription(cd);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class VH extends RecyclerView.ViewHolder {
        final TextView label;

        VH(@NonNull View itemView) {
            super(itemView);
            label = itemView.findViewById(R.id.txt_episode);
            label.setOnFocusChangeListener((v, f) -> UiUtils.applyFocusScale(v, f, 1.06f, 4f));
            label.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos >= 0 && pos < items.size() && listener != null) {
                    listener.onEpisodeClick(pos, items.get(pos));
                }
            });
        }
    }
}
