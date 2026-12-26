package com.azim.fast.dl.model;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

public class PlaylistInfoResult implements Serializable {

    public static final String PRESET_M4A_AUDIO = "preset_m4a_128";
    public static final String PRESET_MP3_128 = "preset_mp3_128";
    public static final String PRESET_MP3_320 = "preset_mp3_320";
    public static final String PRESET_VIDEO_360 = "preset_mp4_360";
    public static final String PRESET_VIDEO_720 = "preset_mp4_720";
    public static final String PRESET_VIDEO_1080 = "preset_mp4_1080";

    public String sourceUrl;
    public String playlistId;
    public String title;
    public String uploader;
    public String thumbnailUrl;
    public long totalCount;
    public List<PlaylistTrackItem> tracks = new ArrayList<>();
    public String errorMessage;

    public PlaylistInfoResult() {}

    public boolean isSuccess() {
        return errorMessage == null && !tracks.isEmpty();
    }

    public int countSelected() {
        int count = 0;
        for (PlaylistTrackItem item : tracks) {
            if (item != null && item.selected) count++;
        }
        return count;
    }

    public long computeSelectedTotalBytes() {
        long sum = 0L;
        for (PlaylistTrackItem item : tracks) {
            if (item != null && item.selected) {
                sum += item.getEstimatedBytes();
            }
        }
        return sum;
    }

    public void applyPresetToAll(String presetKey, boolean respectCustomOverrides) {
        if (presetKey == null) return;
        for (PlaylistTrackItem item : tracks) {
            if (item == null) continue;
            if (respectCustomOverrides && item.customFormatOverridden && item.chosenFormat != null) {
                continue;
            }
            item.customFormatOverridden = false;
            item.chosenFormat = buildPresetOption(presetKey, item.durationSeconds);
        }
    }

    public static MediaFormatOption buildPresetOption(String presetKey, int durationSeconds) {
        MediaFormatOption opt = new MediaFormatOption();
        long dur = Math.max(0L, durationSeconds);
        opt.id = presetKey;
        opt.engineSource = "PLAYLIST_PRESET";
        switch (presetKey) {
            case PRESET_M4A_AUDIO:
                opt.kind = MediaFormatOption.MediaKind.AUDIO;
                opt.extension = "m4a";
                opt.resolutionTag = "128k";
                opt.codecFamily = "aac";
                opt.bitrateKbps = 128;
                opt.transcodeAudio = false;
                opt.formatLabel = "MP4 Audio (M4A 128k)";
                opt.codecSummary = "AAC Audio";
                opt.fileSizeBytes = dur > 0 ? (128L * 1000L / 8L) * dur : 0L;
                break;
            case PRESET_MP3_320:
                opt.kind = MediaFormatOption.MediaKind.AUDIO;
                opt.extension = "mp3";
                opt.resolutionTag = "320k";
                opt.codecFamily = "mp3";
                opt.bitrateKbps = 320;
                opt.transcodeAudio = true;
                opt.formatLabel = "MP3 320k High";
                opt.codecSummary = "MP3 320 kbps";
                opt.fileSizeBytes = dur > 0 ? (320L * 1000L / 8L) * dur : 0L;
                break;
            case PRESET_VIDEO_360:
                opt.kind = MediaFormatOption.MediaKind.VIDEO;
                opt.extension = "mp4";
                opt.codecFamily = "h264";
                opt.heightPx = 360;
                opt.fps = 30;
                opt.resolutionTag = "360p";
                opt.bitrateKbps = 750;
                opt.formatLabel = "360p MP4 SD";
                opt.codecSummary = "H.264 + AAC";
                opt.fileSizeBytes = dur > 0 ? (878L * 1000L / 8L) * dur : 0L;
                break;
            case PRESET_VIDEO_720:
                opt.kind = MediaFormatOption.MediaKind.VIDEO;
                opt.extension = "mp4";
                opt.codecFamily = "h264";
                opt.heightPx = 720;
                opt.fps = 30;
                opt.resolutionTag = "720p";
                opt.bitrateKbps = 2400;
                opt.formatLabel = "720p HD MP4";
                opt.codecSummary = "H.264 + AAC";
                opt.fileSizeBytes = dur > 0 ? (2528L * 1000L / 8L) * dur : 0L;
                break;
            case PRESET_VIDEO_1080:
                opt.kind = MediaFormatOption.MediaKind.VIDEO;
                opt.extension = "mp4";
                opt.codecFamily = "h264";
                opt.heightPx = 1080;
                opt.fps = 30;
                opt.resolutionTag = "1080p";
                opt.bitrateKbps = 4800;
                opt.formatLabel = "1080p Full HD MP4";
                opt.codecSummary = "H.264 + AAC";
                opt.fileSizeBytes = dur > 0 ? (4928L * 1000L / 8L) * dur : 0L;
                break;
            case PRESET_MP3_128:
            default:
                opt.id = PRESET_MP3_128;
                opt.kind = MediaFormatOption.MediaKind.AUDIO;
                opt.extension = "mp3";
                opt.resolutionTag = "128k";
                opt.codecFamily = "mp3";
                opt.bitrateKbps = 128;
                opt.transcodeAudio = true;
                opt.formatLabel = "MP3 128k";
                opt.codecSummary = "MP3 128 kbps";
                opt.fileSizeBytes = dur > 0 ? (128L * 1000L / 8L) * dur : 0L;
                break;
        }
        return opt;
    }

    public static List<MediaFormatOption> buildAllPresetOptions(int durationSeconds) {
        List<MediaFormatOption> list = new ArrayList<>();
        list.add(buildPresetOption(PRESET_M4A_AUDIO, durationSeconds));
        list.add(buildPresetOption(PRESET_MP3_128, durationSeconds));
        list.add(buildPresetOption(PRESET_MP3_320, durationSeconds));
        list.add(buildPresetOption(PRESET_VIDEO_360, durationSeconds));
        list.add(buildPresetOption(PRESET_VIDEO_720, durationSeconds));
        list.add(buildPresetOption(PRESET_VIDEO_1080, durationSeconds));
        return list;
    }
}
