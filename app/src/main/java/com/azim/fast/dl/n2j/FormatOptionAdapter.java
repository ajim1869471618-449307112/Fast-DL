package com.azim.fast.dl.n2j;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.MediaFormatOption;
import java.util.ArrayList;
import java.util.List;

public class FormatOptionAdapter extends RecyclerView.Adapter<FormatOptionAdapter.FormatVH> {

    public interface OnFormatSelectedListener {
        void onFormatSelected(MediaFormatOption option);
    }

    private final List<MediaFormatOption> options = new ArrayList<>();
    private final OnFormatSelectedListener listener;
    private String selectedId = null;

    public FormatOptionAdapter(OnFormatSelectedListener listener) {
        this.listener = listener;
    }

    public void setOptions(List<MediaFormatOption> list) {
        options.clear();
        if (list != null) options.addAll(list);
        notifyDataSetChanged();
    }

    public void setSelectedId(String id) {
        this.selectedId = id;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public FormatVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_format_option, parent, false);
        return new FormatVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull FormatVH holder, int position) {
        MediaFormatOption opt = options.get(position);
        holder.tvTitle.setText(opt.formatLabel);
        holder.tvCodec.setText(opt.codecSummary != null ? opt.codecSummary : opt.extension.toUpperCase());
        holder.tvSize.setText(opt.getFormattedSize());

        boolean isSelected = opt.id != null && opt.id.equals(selectedId);
        holder.root.setBackgroundResource(isSelected ? R.drawable.bg_format_selected : R.drawable.bg_format_default);

        holder.root.setOnClickListener(v -> {
            selectedId = opt.id;
            notifyDataSetChanged();
            listener.onFormatSelected(opt);
        });
    }

    @Override
    public int getItemCount() {
        return options.size();
    }

    static class FormatVH extends RecyclerView.ViewHolder {
        final View root;
        final TextView tvTitle;
        final TextView tvCodec;
        final TextView tvSize;

        FormatVH(@NonNull View itemView) {
            super(itemView);
            root = itemView.findViewById(R.id.format_tile_root);
            tvTitle = itemView.findViewById(R.id.tv_fmt_title);
            tvCodec = itemView.findViewById(R.id.tv_fmt_codec);
            tvSize = itemView.findViewById(R.id.tv_fmt_size);
        }
    }
}
