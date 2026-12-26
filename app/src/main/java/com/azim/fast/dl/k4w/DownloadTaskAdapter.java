package com.azim.fast.dl.k4w;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import java.util.List;
import java.util.Objects;

public class DownloadTaskAdapter extends ListAdapter<DownloadTaskItem, DownloadTaskAdapter.TaskVH> {

    private static final String PAYLOAD_PROGRESS = "payload_progress";

    public interface TaskActionListener {
        void onPrimaryAction(DownloadTaskItem item);
        void onShareAction(DownloadTaskItem item);
        void onDeleteAction(DownloadTaskItem item);
        void onCardClicked(DownloadTaskItem item);
    }

    private static final DiffUtil.ItemCallback<DownloadTaskItem> DIFF_CB =
            new DiffUtil.ItemCallback<DownloadTaskItem>() {
                @Override
                public boolean areItemsTheSame(@NonNull DownloadTaskItem oldItem, @NonNull DownloadTaskItem newItem) {
                    return Objects.equals(oldItem.taskId, newItem.taskId);
                }

                @Override
                public boolean areContentsTheSame(@NonNull DownloadTaskItem oldItem, @NonNull DownloadTaskItem newItem) {
                    return oldItem.status == newItem.status
                            && oldItem.queuedWaiting == newItem.queuedWaiting
                            && oldItem.progressPercent == newItem.progressPercent
                            && oldItem.downloadedBytes == newItem.downloadedBytes
                            && oldItem.totalBytes == newItem.totalBytes
                            && oldItem.speedBytesPerSec == newItem.speedBytesPerSec
                            && Objects.equals(oldItem.failureReason, newItem.failureReason)
                            && Objects.equals(oldItem.title, newItem.title);
                }

                @Nullable
                @Override
                public Object getChangePayload(@NonNull DownloadTaskItem oldItem, @NonNull DownloadTaskItem newItem) {
                    if (oldItem.status == newItem.status && Objects.equals(oldItem.title, newItem.title)) {
                        return PAYLOAD_PROGRESS;
                    }
                    return null;
                }
            };

    private final Context context;
    private final TaskActionListener listener;

    public DownloadTaskAdapter(Context context, TaskActionListener listener) {
        super(DIFF_CB);
        this.context = context;
        this.listener = listener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        DownloadTaskItem item = getItem(position);
        return item.taskId != null ? item.taskId.hashCode() : position;
    }

    @NonNull
    @Override
    public TaskVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_download_task, parent, false);
        return new TaskVH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskVH holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_PROGRESS)) {
            DownloadTaskItem item = getItem(position);
            bindProgressOnly(holder, item);
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskVH holder, int position) {
        DownloadTaskItem item = getItem(position);
        holder.tvTitle.setText(item.title != null ? item.title : "Media");

        String kindTag = item.mediaKind == MediaFormatOption.MediaKind.AUDIO ? "AUDIO" : "VIDEO";
        String meta = kindTag + " • " + (item.formatLabel != null ? item.formatLabel : item.extension);
        if (item.status == DownloadTaskItem.Status.COMPLETED) {
            meta += " • " + DownloadTaskItem.formatMb(item.totalBytes > 0 ? item.totalBytes : item.downloadedBytes);
        } else if (item.status == DownloadTaskItem.Status.INTERRUPTED && item.failureReason != null && !item.failureReason.isEmpty()) {
            meta += " • " + item.failureReason;
        }
        holder.tvMeta.setText(meta);

        if (item.thumbnailUrl != null && !item.thumbnailUrl.isEmpty()) {
            Glide.with(context)
                    .load(item.thumbnailUrl)
                    .placeholder(item.mediaKind == MediaFormatOption.MediaKind.AUDIO ? R.drawable.ic_music : R.drawable.ic_video)
                    .into(holder.ivThumb);
        } else {
            holder.ivThumb.setImageResource(item.mediaKind == MediaFormatOption.MediaKind.AUDIO ? R.drawable.ic_music : R.drawable.ic_video);
        }

        if (item.status == DownloadTaskItem.Status.COMPLETED) {
            holder.layoutProgress.setVisibility(View.GONE);
            holder.btnPrimary.setText(R.string.play_media);
            holder.btnPrimary.setIconResource(R.drawable.ic_play);
            holder.btnShare.setVisibility(View.VISIBLE);
        } else if (item.status == DownloadTaskItem.Status.RUNNING) {
            holder.layoutProgress.setVisibility(View.VISIBLE);
            bindProgressOnly(holder, item);
            holder.btnPrimary.setText(R.string.pause_download);
            holder.btnPrimary.setIconResource(R.drawable.ic_pause);
            holder.btnShare.setVisibility(View.GONE);
        } else {
            holder.layoutProgress.setVisibility(View.VISIBLE);
            bindProgressOnly(holder, item);
            holder.btnPrimary.setText(R.string.continue_download);
            holder.btnPrimary.setIconResource(R.drawable.ic_resume);
            holder.btnShare.setVisibility(View.GONE);
        }

        holder.btnPrimary.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onPrimaryAction(getItem(pos));
        });
        holder.btnShare.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onShareAction(getItem(pos));
        });
        holder.btnDelete.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onDeleteAction(getItem(pos));
        });
        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) listener.onCardClicked(getItem(pos));
        });
    }

    private void bindProgressOnly(TaskVH holder, DownloadTaskItem item) {
        holder.tvPct.setText(item.progressPercent + "%");
        holder.tvBytes.setText(item.getFormattedProgressMb());
        if (item.status == DownloadTaskItem.Status.RUNNING) {
            if (item.queuedWaiting && item.downloadedBytes == 0 && item.speedBytesPerSec == 0) {
                holder.tvSpeed.setText(R.string.download_queued);
            } else {
                holder.tvSpeed.setText(item.getFormattedSpeed());
            }
        } else {
            holder.tvSpeed.setText("");
        }
        holder.pbProgress.setProgress(item.progressPercent);
    }

    static class TaskVH extends RecyclerView.ViewHolder {
        final ImageView ivThumb;
        final TextView tvTitle;
        final TextView tvMeta;
        final View layoutProgress;
        final TextView tvPct;
        final TextView tvBytes;
        final TextView tvSpeed;
        final ProgressBar pbProgress;
        final MaterialButton btnPrimary;
        final MaterialButton btnShare;
        final MaterialButton btnDelete;

        TaskVH(@NonNull View itemView) {
            super(itemView);
            ivThumb = itemView.findViewById(R.id.iv_item_thumb);
            tvTitle = itemView.findViewById(R.id.tv_item_title);
            tvMeta = itemView.findViewById(R.id.tv_item_meta);
            layoutProgress = itemView.findViewById(R.id.layout_item_progress);
            tvPct = itemView.findViewById(R.id.tv_item_pct);
            tvBytes = itemView.findViewById(R.id.tv_item_bytes);
            tvSpeed = itemView.findViewById(R.id.tv_item_speed);
            pbProgress = itemView.findViewById(R.id.pb_item_progress);
            btnPrimary = itemView.findViewById(R.id.btn_item_primary_action);
            btnShare = itemView.findViewById(R.id.btn_item_share);
            btnDelete = itemView.findViewById(R.id.btn_item_delete);
        }
    }
}
