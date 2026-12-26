package com.azim.fast.dl.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class MediaInfoResult implements Serializable {
    public String sourceUrl;
    public String title;
    public String uploader;
    public String thumbnailUrl;
    public String platformName;
    public String engineUsed;
    public int durationSeconds;
    public List<MediaFormatOption> audioOptions = new ArrayList<>();
    public List<MediaFormatOption> videoOptions = new ArrayList<>();
    public boolean isPlaylist;
    public String playlistId;
    public String errorMessage;

    public boolean isSuccess() {
        return (!audioOptions.isEmpty() || !videoOptions.isEmpty());
    }

    public String resolvePreviewStreamUrl() {
        for (MediaFormatOption v : videoOptions) {
            if (v.directStreamUrl != null && !v.directStreamUrl.isEmpty() && v.pairedAudioUrl == null) {
                return v.directStreamUrl;
            }
        }
        for (MediaFormatOption a : audioOptions) {
            if (a.directStreamUrl != null && !a.directStreamUrl.isEmpty()) {
                return a.directStreamUrl;
            }
        }
        for (MediaFormatOption v : videoOptions) {
            if (v.directStreamUrl != null && !v.directStreamUrl.isEmpty()) {
                return v.directStreamUrl;
            }
        }
        return null;
    }

    public String resolvePreviewAudioUrl() {
        for (MediaFormatOption a : audioOptions) {
            if (a.directStreamUrl != null && !a.directStreamUrl.isEmpty()) {
                return a.directStreamUrl;
            }
        }
        return resolvePreviewStreamUrl();
    }

    public MediaFormatOption resolveBestPreviewOption() {
        MediaFormatOption bestProgressive = null;
        for (MediaFormatOption v : videoOptions) {
            if (v != null && v.directStreamUrl != null && !v.directStreamUrl.isEmpty() && v.pairedAudioUrl == null) {
                if (bestProgressive == null || (v.heightPx >= 360 && v.heightPx <= 720
                        && (bestProgressive.heightPx < 360 || bestProgressive.heightPx > 720))) {
                    bestProgressive = v;
                }
            }
        }
        if (bestProgressive != null) return bestProgressive;

        for (MediaFormatOption v : videoOptions) {
            if (v != null && v.directStreamUrl != null && !v.directStreamUrl.isEmpty()
                    && v.pairedAudioUrl != null && !v.pairedAudioUrl.isEmpty()) {
                return v;
            }
        }
        for (MediaFormatOption a : audioOptions) {
            if (a != null && a.directStreamUrl != null && !a.directStreamUrl.isEmpty() && !a.transcodeAudio) {
                return a;
            }
        }
        for (MediaFormatOption a : audioOptions) {
            if (a != null && a.directStreamUrl != null && !a.directStreamUrl.isEmpty()) {
                return a;
            }
        }
        for (MediaFormatOption v : videoOptions) {
            if (v != null && v.directStreamUrl != null && !v.directStreamUrl.isEmpty()) {
                return v;
            }
        }
        return null;
    }
}
