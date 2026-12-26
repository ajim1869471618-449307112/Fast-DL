package com.azim.fast.dl.model;

import java.io.Serializable;

public class DownloadTaskItem implements Serializable {

    public enum Status {
        RUNNING,
        INTERRUPTED,
        COMPLETED
    }

    public String taskId;
    public String sourceUrl;
    public String title;
    public String thumbnailUrl;
    public String platformName;
    public MediaFormatOption.MediaKind mediaKind;
    public String formatLabel;
    public String extension;
    public int heightPx;
    public int fps;
    public String codecFamily;
    public String resolutionTag;
    public String audioLanguage;
    public String pairedAudioExt;
    public String pairedAudioCodec;
    public String directStreamUrl;
    public String pairedAudioUrl;
    public String ytDlpFormatExpr;
    public boolean transcodeAudio;
    public boolean isHls;
    public boolean lazyResolve;
    public String httpReferer;
    public String httpUserAgent;
    public int bitrateKbps;
    public String engineSource;
    public String batchGroupId;

    public Status status = Status.RUNNING;
    public boolean queuedWaiting;
    public int progressPercent;
    public long downloadedBytes;
    public long totalBytes;
    public long speedBytesPerSec;
    public long etaSeconds = -1;

    public String tempFilePath;
    public String finalFilePath;
    public String finalContentUri;
    public String failureReason;
    public long createdAtMs;
    public long updatedAtMs;

    public DownloadTaskItem() {}

    public String getFormattedProgressMb() {
        String doneStr = formatMb(downloadedBytes);
        String totalStr = totalBytes > 0 ? formatMb(totalBytes) : "? MB";
        return doneStr + " / " + totalStr;
    }

    public static String formatMb(long bytes) {
        if (bytes <= 0) return "0.0 MB";
        if (bytes < 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    public String getFormattedSpeed() {
        if (speedBytesPerSec <= 0) return "";
        if (speedBytesPerSec < 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f KB/s", speedBytesPerSec / 1024.0);
        }
        return String.format(java.util.Locale.US, "%.1f MB/s", speedBytesPerSec / (1024.0 * 1024.0));
    }
}
