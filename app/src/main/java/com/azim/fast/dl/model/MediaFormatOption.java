package com.azim.fast.dl.model;

import java.io.Serializable;

public class MediaFormatOption implements Serializable {
    public enum MediaKind {
        AUDIO,
        VIDEO
    }

    public String id;
    public MediaKind kind;
    public String formatLabel;     // e.g. "MP4 Audio (M4A 128k)", "MP3 320k", "1080p60 Full HD MP4"
    public String extension;       // e.g. "m4a", "mp3", "webm", "wav", "3gp", "mp4", "mkv"
    public String resolutionTag;   // e.g. "48k", "128k", "320k", "144p", "720p60", "1080p", "2160p"
    public String codecSummary;    // e.g. "AAC • English (Original)", "H.264 + AAC", "VP9 + OPUS • 60fps"
    public long fileSizeBytes;     // exact or duration*bitrate estimated bytes (0 -> unknown "~")
    public int bitrateKbps;        // for audio / estimation
    public int heightPx;           // for video sorting (144, 240, 360, 480, 720, 1080, 1440, 2160)
    public int fps;                // frame rate (30, 60, etc.)
    public boolean isHdr;          // HDR stream flag
    public String codecFamily = ""; // "h264", "vp9", "av1", "aac", "mp3", "opus", "pcm", "3gp"
    public String audioLanguage;   // e.g. "English", "Hindi", "Bangla" (for multi-language tracks)
    public String audioTrackType;  // e.g. "Original", "Dubbed", "Descriptive"
    public String pairedAudioExt = "m4a";
    public String pairedAudioCodec = "aac";
    public String directStreamUrl; // non-null if direct HTTP URL available
    public String pairedAudioUrl;  // non-null if adaptive video needs audio muxing
    public String ytDlpFormatExpr; // yt-dlp -f selector expression
    public boolean transcodeAudio; // true for synthesized MP3 / WAV / custom bitrate AAC transcodes
    public boolean isFeaturePhone; // highlight 48k MP3 / 144p-240p 3GP compatibility
    public boolean isHls;          // true for .m3u8 HLS playlists
    public String httpReferer;     // optional CDN Referer
    public String httpUserAgent;   // optional CDN User-Agent
    public String engineSource;    // internal engine tag

    public MediaFormatOption() {}

    public String getFormattedSize() {
        if (fileSizeBytes <= 0) return "~";
        if (fileSizeBytes < 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f KB", fileSizeBytes / 1024.0);
        }
        if (fileSizeBytes < 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f MB", fileSizeBytes / (1024.0 * 1024.0));
        }
        return String.format(java.util.Locale.US, "%.2f GB", fileSizeBytes / (1024.0 * 1024.0 * 1024.0));
    }
}
