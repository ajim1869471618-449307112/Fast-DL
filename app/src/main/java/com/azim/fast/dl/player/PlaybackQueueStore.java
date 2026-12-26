package com.azim.fast.dl.player;

import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.azim.fast.dl.model.PlaylistInfoResult;
import com.azim.fast.dl.model.PlaylistTrackItem;
import java.util.ArrayList;
import java.util.List;

public final class PlaybackQueueStore {

    public interface QueueListener {
        void onQueueStateChanged();
    }

    private static final Object LOCK = new Object();
    private static final List<PlaybackEntry> ENTRIES = new ArrayList<>();
    private static final List<QueueListener> LISTENERS = new ArrayList<>();
    private static String activeSessionKey = "";
    private static boolean activeIsPlaylist = false;
    private static int currentIndex = 0;

    private PlaybackQueueStore() {}

    public static void addListener(QueueListener l) {
        if (l == null) return;
        synchronized (LOCK) {
            if (!LISTENERS.contains(l)) LISTENERS.add(l);
        }
    }

    public static void removeListener(QueueListener l) {
        synchronized (LOCK) {
            LISTENERS.remove(l);
        }
    }

    private static void notifyListeners() {
        List<QueueListener> copy;
        synchronized (LOCK) {
            copy = new ArrayList<>(LISTENERS);
        }
        for (QueueListener l : copy) {
            l.onQueueStateChanged();
        }
    }

    public static void setSingleTrack(MediaInfoResult info) {
        if (info == null) return;
        PlaybackEntry entry = buildEntryFromInfo(info);
        synchronized (LOCK) {
            ENTRIES.clear();
            ENTRIES.add(entry);
            currentIndex = 0;
            activeIsPlaylist = false;
            activeSessionKey = info.sourceUrl != null ? info.sourceUrl : "";
        }
        notifyListeners();
    }

    public static void setPlaylist(PlaylistInfoResult playlist, int startIndex) {
        if (playlist == null || playlist.tracks == null || playlist.tracks.isEmpty()) return;
        List<PlaybackEntry> list = new ArrayList<>();
        for (PlaylistTrackItem track : playlist.tracks) {
            if (track == null || track.url == null || track.url.isEmpty()) continue;
            PlaybackEntry entry = new PlaybackEntry();
            entry.id = track.videoId != null && !track.videoId.isEmpty() ? track.videoId : track.url;
            entry.sourceUrl = track.url;
            entry.title = track.title != null ? track.title : "Track";
            entry.uploader = track.uploader != null ? track.uploader : playlist.uploader;
            entry.thumbnailUrl = track.thumbnailUrl;
            entry.platformName = "YouTube";
            entry.durationSeconds = track.durationSeconds;
            if (track.cachedFullInfo != null && track.cachedFullInfo.isSuccess()) {
                populateStreamFromInfo(entry, track.cachedFullInfo);
            }
            list.add(entry);
        }
        if (list.isEmpty()) return;
        synchronized (LOCK) {
            ENTRIES.clear();
            ENTRIES.addAll(list);
            currentIndex = Math.max(0, Math.min(startIndex, list.size() - 1));
            activeIsPlaylist = true;
            activeSessionKey = playlist.sourceUrl != null ? playlist.sourceUrl : (playlist.playlistId != null ? playlist.playlistId : "");
        }
        notifyListeners();
    }

    public static PlaybackEntry buildEntryFromInfo(MediaInfoResult info) {
        PlaybackEntry entry = new PlaybackEntry();
        entry.id = info.sourceUrl != null ? info.sourceUrl : String.valueOf(System.currentTimeMillis());
        entry.sourceUrl = info.sourceUrl;
        entry.title = info.title != null ? info.title : "Fast DL Media";
        entry.uploader = info.uploader;
        entry.thumbnailUrl = info.thumbnailUrl;
        entry.platformName = info.platformName;
        entry.durationSeconds = info.durationSeconds;
        populateStreamFromInfo(entry, info);
        return entry;
    }

    public static void populateStreamFromInfo(PlaybackEntry entry, MediaInfoResult info) {
        if (entry == null || info == null) return;
        if (info.title != null && !info.title.isEmpty()) entry.title = info.title;
        if (info.uploader != null && !info.uploader.isEmpty()) entry.uploader = info.uploader;
        if (info.thumbnailUrl != null && !info.thumbnailUrl.isEmpty()) entry.thumbnailUrl = info.thumbnailUrl;
        if (info.durationSeconds > 0) entry.durationSeconds = info.durationSeconds;

        MediaFormatOption opt = info.resolveBestPreviewOption();
        if (opt != null && opt.directStreamUrl != null && !opt.directStreamUrl.isEmpty()) {
            entry.isHls = opt.isHls;
            entry.httpReferer = opt.httpReferer;
            entry.httpUserAgent = opt.httpUserAgent;
            if (opt.kind == MediaFormatOption.MediaKind.AUDIO) {
                entry.directVideoUrl = null;
                entry.directAudioUrl = opt.directStreamUrl;
                entry.isAudioOnly = true;
            } else {
                entry.directVideoUrl = opt.directStreamUrl;
                entry.directAudioUrl = opt.pairedAudioUrl;
                entry.isAudioOnly = false;
            }
        }
    }

    public static boolean matchesSessionKey(String url) {
        if (url == null || url.isEmpty()) return false;
        synchronized (LOCK) {
            return activeSessionKey != null && !activeSessionKey.isEmpty()
                    && activeSessionKey.equals(url)
                    && !ENTRIES.isEmpty();
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            ENTRIES.clear();
            currentIndex = 0;
            activeIsPlaylist = false;
            activeSessionKey = "";
        }
        notifyListeners();
    }

    public static int size() {
        synchronized (LOCK) {
            return ENTRIES.size();
        }
    }

    public static boolean isPlaylist() {
        synchronized (LOCK) {
            return activeIsPlaylist && ENTRIES.size() > 1;
        }
    }

    public static int getCurrentIndex() {
        synchronized (LOCK) {
            return currentIndex;
        }
    }

    public static String getActiveSessionKey() {
        synchronized (LOCK) {
            return activeSessionKey;
        }
    }

    public static PlaybackEntry getCurrentEntry() {
        synchronized (LOCK) {
            if (ENTRIES.isEmpty()) return null;
            int idx = Math.max(0, Math.min(currentIndex, ENTRIES.size() - 1));
            return ENTRIES.get(idx);
        }
    }

    public static PlaybackEntry getEntryAt(int idx) {
        synchronized (LOCK) {
            if (idx < 0 || idx >= ENTRIES.size()) return null;
            return ENTRIES.get(idx);
        }
    }

    public static boolean hasNext() {
        synchronized (LOCK) {
            return !ENTRIES.isEmpty() && currentIndex < ENTRIES.size() - 1;
        }
    }

    public static boolean hasPrevious() {
        synchronized (LOCK) {
            return !ENTRIES.isEmpty() && currentIndex > 0;
        }
    }

    public static PlaybackEntry moveNext() {
        PlaybackEntry next = null;
        synchronized (LOCK) {
            if (currentIndex < ENTRIES.size() - 1) {
                currentIndex++;
                next = ENTRIES.get(currentIndex);
            }
        }
        notifyListeners();
        return next;
    }

    public static PlaybackEntry movePrevious() {
        PlaybackEntry prev = null;
        synchronized (LOCK) {
            if (currentIndex > 0) {
                currentIndex--;
                prev = ENTRIES.get(currentIndex);
            } else if (!ENTRIES.isEmpty()) {
                prev = ENTRIES.get(0);
            }
        }
        notifyListeners();
        return prev;
    }
}
