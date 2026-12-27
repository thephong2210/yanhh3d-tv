package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.yanhh3d.tv.R;
import com.yanhh3d.tv.util.UiUtils;

import java.util.ArrayList;
import java.util.List;

public class PillAdapter extends RecyclerView.Adapter<PillAdapter.VH> {

    public static class PillItem {
        public final String id;
        public final String label;

        public PillItem(String id, String label) {
            this.id = id == null ? "" : id;
            this.label = label == null ? "" : label;
        }
    }

    public interface OnPillClickListener {
        void onPillClick(int position, PillItem item);
    }

    private static final Object PAYLOAD_SELECTION = new Object();

    private final List<PillItem> items = new ArrayList<>();
    private final OnPillClickListener listener;
    private int selectedIndex = 0;

    public PillAdapter(OnPillClickListener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        if (position < 0 || position >= items.size()) return RecyclerView.NO_ID;
        String id = items.get(position).id;
        return id.isEmpty() ? RecyclerView.NO_ID : UiUtils.stableId(id);
    }

    public void submitList(List<PillItem> newItems, int selected) {
        List<PillItem> next = newItems == null ? new ArrayList<>() : new ArrayList<>(newItems);
        int oldSelected = this.selectedIndex;
        this.selectedIndex = selected;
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
                return items.get(oldPos).id.equals(next.get(newPos).id);
            }

            @Override
            public boolean areContentsTheSame(int oldPos, int newPos) {
                boolean sameSel = (oldPos == oldSelected) == (newPos == selected);
                return sameSel && items.get(oldPos).label.equals(next.get(newPos).label);
            }

            @Override
            public Object getChangePayload(int oldPos, int newPos) {
                return PAYLOAD_SELECTION;
            }
        });
        items.clear();
        items.addAll(next);
        diff.dispatchUpdatesTo(this);
    }

    public void setSelectedIndex(int idx) {
        if (idx == selectedIndex) {
            return;
        }
        int prev = selectedIndex;
        selectedIndex = idx;
        if (prev >= 0 && prev < items.size()) {
            notifyItemChanged(prev, PAYLOAD_SELECTION);
        }
        if (idx >= 0 && idx < items.size()) {
            notifyItemChanged(idx, PAYLOAD_SELECTION);
        }
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_pill, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        bindItem(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            bindItem(holder, position);
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    private void bindItem(VH holder, int position) {
        PillItem item = items.get(position);
        boolean selected = (position == selectedIndex);
        holder.label.setText(item.label);
        holder.label.setSelected(selected);
        holder.label.setContentDescription(item.label + (selected ? ", đang chọn" : ""));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class VH extends RecyclerView.ViewHolder {
        final TextView label;

        VH(@NonNull View itemView) {
            super(itemView);
            label = itemView.findViewById(R.id.txt_pill);
            label.setOnFocusChangeListener((v, hasFocus) -> UiUtils.applyFocusScale(v, hasFocus, 1.05f, 4f));
            label.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos >= 0 && pos < items.size() && listener != null) {
                    setSelectedIndex(pos);
                    listener.onPillClick(pos, items.get(pos));
                }
            });
        }
    }
}
