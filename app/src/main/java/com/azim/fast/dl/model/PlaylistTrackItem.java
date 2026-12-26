package com.azim.fast.dl.model;

import java.io.Serializable;
import java.util.Locale;

public class PlaylistTrackItem implements Serializable {
    public String videoId;
    public String url;
    public String title;
    public String uploader;
    public String thumbnailUrl;
    public int durationSeconds;
    public int index;
    public boolean selected = true;
    public boolean customFormatOverridden = false;
    public MediaFormatOption chosenFormat;
    public MediaInfoResult cachedFullInfo;

    public PlaylistTrackItem() {}

    public long getEstimatedBytes() {
        return chosenFormat != null ? Math.max(0L, chosenFormat.fileSizeBytes) : 0L;
    }

    public String getFormattedDuration() {
        if (durationSeconds <= 0) return "--:--";
        int hrs = durationSeconds / 3600;
        int mins = (durationSeconds % 3600) / 60;
        int secs = durationSeconds % 60;
        if (hrs > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }
}
