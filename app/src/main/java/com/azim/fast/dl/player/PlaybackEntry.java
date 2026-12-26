package com.azim.fast.dl.player;

import java.io.Serializable;

public class PlaybackEntry implements Serializable {
    public String id;
    public String sourceUrl;
    public String title;
    public String uploader;
    public String thumbnailUrl;
    public String platformName;
    public int durationSeconds;

    public String directVideoUrl;
    public String directAudioUrl;
    public boolean isAudioOnly;
    public boolean isHls;
    public String httpReferer;
    public String httpUserAgent;

    public PlaybackEntry() {}

    public boolean hasPlayableStream() {
        return (directVideoUrl != null && !directVideoUrl.isEmpty())
                || (directAudioUrl != null && !directAudioUrl.isEmpty());
    }
}
