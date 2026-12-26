package com.azim.fast.dl.n2j;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.PlaylistTrackItem;
import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import java.util.ArrayList;
import java.util.List;

public class PlaylistTrackAdapter extends RecyclerView.Adapter<PlaylistTrackAdapter.TrackVH> {

    public interface TrackListener {
        void onTrackSelectionChanged(PlaylistTrackItem item);
        void onTrackFormatClicked(PlaylistTrackItem item, int position);
    }

    private final Context context;
    private final TrackListener listener;
    private final List<PlaylistTrackItem> items = new ArrayList<>();

    public PlaylistTrackAdapter(Context context, TrackListener listener) {
        this.context = context;
        this.listener = listener;
        setHasStableIds(true);
    }

    public void setTracks(List<PlaylistTrackItem> list) {
        items.clear();
        if (list != null) {
            items.addAll(list);
        }
        notifyDataSetChanged();
    }

    public List<PlaylistTrackItem> getTracks() {
        return items;
    }

    @Override
    public long getItemId(int position) {
        PlaylistTrackItem item = items.get(position);
        String key = item.videoId != null && !item.videoId.isEmpty() ? item.videoId : (item.url != null ? item.url : String.valueOf(position));
        return key.hashCode();
    }

    @NonNull
    @Override
    public TrackVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_playlist_track, parent, false);
        return new TrackVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull TrackVH holder, int position) {
        PlaylistTrackItem item = items.get(position);
        holder.cbSelect.setOnCheckedChangeListener(null);
        holder.cbSelect.setChecked(item.selected);
        holder.cbSelect.setOnCheckedChangeListener((btn, isChecked) -> {
            item.selected = isChecked;
            if (listener != null) listener.onTrackSelectionChanged(item);
        });

        String labelTitle = item.index + ". " + (item.title != null ? item.title : "Track");
        holder.tvTitle.setText(labelTitle);

        String sub = item.getFormattedDuration();
        if (item.uploader != null && !item.uploader.isEmpty()) {
            sub = sub + " • " + item.uploader;
        }
        holder.tvDuration.setText(sub);

        if (item.thumbnailUrl != null && !item.thumbnailUrl.isEmpty()) {
            Glide.with(context)
                    .load(item.thumbnailUrl)
                    .placeholder(R.drawable.ic_video)
                    .into(holder.ivThumb);
        } else {
            holder.ivThumb.setImageResource(R.drawable.ic_video);
        }

        MediaFormatOption fmt = item.chosenFormat;
        if (fmt != null) {
            String shortName = compactLabel(fmt);
            String sizeText = fmt.fileSizeBytes > 0 ? fmt.getFormattedSize() : "~";
            holder.btnFormat.setText(shortName + "\n" + sizeText);
        } else {
            holder.btnFormat.setText("M4A\n~");
        }

        holder.btnFormat.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && listener != null) {
                listener.onTrackFormatClicked(items.get(pos), pos);
            }
        });

        holder.itemView.setOnClickListener(v -> holder.cbSelect.toggle());
    }

    private static String compactLabel(MediaFormatOption fmt) {
        if (fmt.kind == MediaFormatOption.MediaKind.AUDIO) {
            String ext = fmt.extension != null ? fmt.extension.toUpperCase() : "AUDIO";
            if (fmt.bitrateKbps > 0) return ext + " " + fmt.bitrateKbps + "k";
            return ext;
        }
        if (fmt.resolutionTag != null && !fmt.resolutionTag.isEmpty()) {
            return fmt.resolutionTag;
        }
        return fmt.heightPx > 0 ? (fmt.heightPx + "p") : "MP4";
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class TrackVH extends RecyclerView.ViewHolder {
        final CheckBox cbSelect;
        final ImageView ivThumb;
        final TextView tvTitle;
        final TextView tvDuration;
        final MaterialButton btnFormat;

        TrackVH(@NonNull View itemView) {
            super(itemView);
            cbSelect = itemView.findViewById(R.id.cb_track_select);
            ivThumb = itemView.findViewById(R.id.iv_track_thumb);
            tvTitle = itemView.findViewById(R.id.tv_track_title);
            tvDuration = itemView.findViewById(R.id.tv_track_duration);
            btnFormat = itemView.findViewById(R.id.btn_track_format);
        }
    }
}
