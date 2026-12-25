package com.yanhh3d.tv.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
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
            this.id = id;
            this.label = label;
        }
    }

    public interface OnPillClickListener {
        void onPillClick(PillItem item, int position);
    }

    private final List<PillItem> items = new ArrayList<>();
    private final OnPillClickListener listener;
    private int selectedIndex = 0;

    public PillAdapter(OnPillClickListener listener) {
        this.listener = listener;
    }

    public void submitList(List<PillItem> list, int selectedIdx) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        selectedIndex = selectedIdx;
        notifyDataSetChanged();
    }

    public void setSelectedIndex(int idx) {
        int prev = selectedIndex;
        selectedIndex = idx;
        if (prev >= 0 && prev < items.size()) {
            notifyItemChanged(prev);
        }
        if (idx >= 0 && idx < items.size()) {
            notifyItemChanged(idx);
        }
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_pill, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        PillItem item = items.get(position);
        holder.label.setText(item.label);
        holder.label.setSelected(position == selectedIndex);
        holder.itemView.setOnClickListener(v -> {
            setSelectedIndex(holder.getBindingAdapterPosition());
            if (listener != null) {
                listener.onPillClick(item, holder.getBindingAdapterPosition());
            }
        });
        holder.itemView.setOnFocusChangeListener((v, hasFocus) -> UiUtils.applyFocusScale(v, hasFocus, 1.04f));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView label;

        VH(@NonNull View itemView) {
            super(itemView);
            label = itemView.findViewById(R.id.txt_pill);
        }
    }
}
