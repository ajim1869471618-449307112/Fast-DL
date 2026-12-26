package com.azim.fast.dl.engine;

import android.content.Context;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class MediaExtractionCoordinator {

    private MediaExtractionCoordinator() {}

    public static MediaInfoResult extractWithFallback(Context context, String rawInput) {
        String cleanUrl = NativeCoreBridge.extractFirstUrl(rawInput);
        if (cleanUrl.isEmpty() && rawInput != null && (rawInput.startsWith("http://") || rawInput.startsWith("https://"))) {
            cleanUrl = rawInput.trim();
        }
        if (cleanUrl.isEmpty()) {
            MediaInfoResult invalid = new MediaInfoResult();
            invalid.errorMessage = "No valid HTTP/HTTPS link found";
            return invalid;
        }

        String low = cleanUrl.toLowerCase(Locale.US);
        boolean isNewPipeSupported = low.contains("youtube.com")
                || low.contains("youtu.be")
                || low.contains("soundcloud.com")
                || low.contains("bandcamp.com");

        MediaInfoResult best;

        if (isNewPipeSupported) {
            // 1. Fast pure-Java NewPipeExtractor
            best = NewPipeExtractionEngine.extract(cleanUrl);
            if (!best.isSuccess()) {
                // 2. Direct Innertube multi-client API
                best = DirectPlatformExtractor.extract(cleanUrl);
            }
            if (!best.isSuccess()) {
                // 3. Lazy yt-dlp fallback
                best = YoutubeDlEngine.extract(context, cleanUrl);
            }
            if (!best.isSuccess()) {
                // 4. Remote Relay fallback
                best = RelayApiExtractor.extract(cleanUrl);
            }
        } else {
            // Suno AI, StarMaker, TikTok, Facebook, Instagram, Reddit, Pinterest, X, Chrome Web URLs:
            MediaInfoResult direct = DirectPlatformExtractor.extract(cleanUrl);
            boolean preferDirect = direct.isSuccess() && (
                    low.contains("tiktok.com")
                            || low.contains("facebook.com")
                            || low.contains("fb.watch")
                            || low.contains("suno.com")
                            || low.contains("suno.ai")
                            || low.contains("starmakerstudios.com")
            );
            if (preferDirect) {
                best = direct;
            } else {
                MediaInfoResult ydl = YoutubeDlEngine.extract(context, cleanUrl);
                if (ydl.isSuccess()) {
                    best = ydl;
                } else if (direct.isSuccess()) {
                    best = direct;
                } else {
                    best = RelayApiExtractor.extract(cleanUrl);
                }
            }
        }

        if (best != null && best.isSuccess()) {
            ensureCompleteFormatLadder(best);
        }
        return best;
    }

    /**
     * Refreshes expired stream URLs (HTTP 403/410) or lazily resolves queued playlist tracks right at download time.
     */
    public static boolean refreshStreamUrlsForTask(Context context, DownloadTaskItem task) {
        if (task == null || task.sourceUrl == null || task.sourceUrl.isEmpty()) return false;
        MediaInfoResult fresh = extractWithFallback(context, task.sourceUrl);
        if (fresh == null || !fresh.isSuccess()) return false;

        if ((task.title == null || task.title.isEmpty() || "Playlist Track".equals(task.title))
                && fresh.title != null && !fresh.title.isEmpty()) {
            task.title = fresh.title;
        }
        if ((task.thumbnailUrl == null || task.thumbnailUrl.isEmpty()) && fresh.thumbnailUrl != null) {
            task.thumbnailUrl = fresh.thumbnailUrl;
        }

        List<MediaFormatOption> pool = (task.mediaKind == MediaFormatOption.MediaKind.AUDIO)
                ? fresh.audioOptions
                : fresh.videoOptions;
        if (pool == null || pool.isEmpty()) return false;

        MediaFormatOption match = findClosestOptionForTask(task, pool);
        if (match == null) return false;

        if (match.directStreamUrl != null && !match.directStreamUrl.isEmpty()) {
            task.directStreamUrl = match.directStreamUrl;
            task.pairedAudioUrl = match.pairedAudioUrl;
            task.pairedAudioExt = match.pairedAudioExt;
            task.pairedAudioCodec = match.pairedAudioCodec;
            task.transcodeAudio = match.transcodeAudio;
            task.isHls = match.isHls;
            task.httpReferer = match.httpReferer;
            task.httpUserAgent = match.httpUserAgent;
            if (task.lazyResolve) {
                if (match.extension != null && !match.extension.isEmpty()) {
                    task.extension = match.extension;
                }
                if (match.codecFamily != null && !match.codecFamily.isEmpty()) {
                    task.codecFamily = match.codecFamily;
                }
                if (match.formatLabel != null && !match.formatLabel.isEmpty()) {
                    task.formatLabel = match.formatLabel;
                }
                if (match.resolutionTag != null) {
                    task.resolutionTag = match.resolutionTag;
                }
                if (match.heightPx > 0) task.heightPx = match.heightPx;
                if (match.fps > 0) task.fps = match.fps;
                if (match.bitrateKbps > 0) task.bitrateKbps = match.bitrateKbps;
                if (match.fileSizeBytes > 0) {
                    task.totalBytes = match.fileSizeBytes;
                }
            } else if (match.fileSizeBytes > 0 && task.totalBytes <= 0) {
                task.totalBytes = match.fileSizeBytes;
            }
            if (match.ytDlpFormatExpr != null && !match.ytDlpFormatExpr.isEmpty()) {
                task.ytDlpFormatExpr = match.ytDlpFormatExpr;
            }
            return true;
        }
        return false;
    }

    private static MediaFormatOption findClosestOptionForTask(DownloadTaskItem task, List<MediaFormatOption> pool) {
        String ext = task.extension != null ? task.extension.toLowerCase(Locale.US) : "";
        String resTag = task.resolutionTag != null ? task.resolutionTag.toLowerCase(Locale.US) : "";
        String lang = task.audioLanguage != null ? task.audioLanguage.toLowerCase(Locale.US) : "";

        // 1. Exact extension + resolutionTag + audioLanguage
        for (MediaFormatOption o : pool) {
            String oExt = o.extension != null ? o.extension.toLowerCase(Locale.US) : "";
            String oTag = o.resolutionTag != null ? o.resolutionTag.toLowerCase(Locale.US) : "";
            String oLang = o.audioLanguage != null ? o.audioLanguage.toLowerCase(Locale.US) : "";
            if (oExt.equals(ext) && (resTag.isEmpty() || oTag.equals(resTag)) && (lang.isEmpty() || oLang.equals(lang))) {
                return o;
            }
        }
        // 2. Nearest height/bitrate in same extension, else any
        MediaFormatOption bestSameExt = null;
        int bestExtDist = Integer.MAX_VALUE;
        MediaFormatOption bestAny = pool.get(0);
        int bestAnyDist = Integer.MAX_VALUE;

        int targetMetric = task.mediaKind == MediaFormatOption.MediaKind.AUDIO ? task.bitrateKbps : task.heightPx;
        for (MediaFormatOption o : pool) {
            int val = task.mediaKind == MediaFormatOption.MediaKind.AUDIO ? o.bitrateKbps : o.heightPx;
            int dist = Math.abs(val - targetMetric);
            String oExt = o.extension != null ? o.extension.toLowerCase(Locale.US) : "";
            if (oExt.equals(ext) && dist < bestExtDist) {
                bestExtDist = dist;
                bestSameExt = o;
            }
            if (dist < bestAnyDist) {
                bestAnyDist = dist;
                bestAny = o;
            }
        }
        return bestSameExt != null ? bestSameExt : bestAny;
    }

    public static void ensureCompleteFormatLadder(MediaInfoResult res) {
        int realDur = Math.max(res.durationSeconds, 0);

        Map<String, MediaFormatOption> audioMap = new LinkedHashMap<>();
        String refDirectHigh = null;
        String refDirectCompact = null;
        int refHighBr = -1;
        int refCompactBr = Integer.MAX_VALUE;
        String refReferer = null;
        String refUa = null;

        for (MediaFormatOption opt : res.audioOptions) {
            String langKey = opt.audioLanguage != null ? opt.audioLanguage.toLowerCase(Locale.US) : "";
            String key = opt.extension + "_" + opt.bitrateKbps + "_" + langKey;
            if (!audioMap.containsKey(key)) {
                audioMap.put(key, opt);
            }
            if (opt.directStreamUrl != null && !opt.directStreamUrl.isEmpty() && !opt.isHls) {
                boolean defaultLang = opt.audioLanguage == null || "Original".equalsIgnoreCase(opt.audioTrackType);
                if (defaultLang || refDirectHigh == null) {
                    if (opt.bitrateKbps > refHighBr) {
                        refHighBr = opt.bitrateKbps;
                        refDirectHigh = opt.directStreamUrl;
                        refReferer = opt.httpReferer;
                        refUa = opt.httpUserAgent;
                    }
                    if (opt.bitrateKbps > 0 && opt.bitrateKbps < refCompactBr) {
                        refCompactBr = opt.bitrateKbps;
                        refDirectCompact = opt.directStreamUrl;
                    }
                }
            }
        }

        // Fallback ref from progressive video if audio-only streams absent (e.g. FB/TikTok/Web MP4)
        if (refDirectHigh == null) {
            for (MediaFormatOption v : res.videoOptions) {
                if (v.directStreamUrl != null && !v.directStreamUrl.isEmpty() && v.pairedAudioUrl == null && !v.isHls) {
                    refDirectHigh = v.directStreamUrl;
                    refDirectCompact = v.directStreamUrl;
                    refReferer = v.httpReferer;
                    refUa = v.httpUserAgent;
                    break;
                }
            }
        }

        // Synthesize missing bitrates ONLY with transcode = true so lower bitrates NEVER download giant unmodified files
        if (refDirectHigh != null) {
            String lowSrc = refDirectCompact != null ? refDirectCompact : refDirectHigh;
            addTranscodeAudioIfTierMissing(audioMap, "m4a", 48, "MP4 Audio (M4A 48k)", "aac", "MP4 AAC • Feature Phone",
                    realDur, lowSrc, refReferer, refUa, true, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "m4a", 128, "MP4 Audio (M4A 128k)", "aac", "MP4 AAC • Standard",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "m4a", 256, "MP4 Audio (M4A 256k)", "aac", "MP4 AAC • High Quality",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);

            addTranscodeAudioIfTierMissing(audioMap, "mp3", 48, "MP3 48k", "mp3", "MP3 • Feature Phone",
                    realDur, lowSrc, refReferer, refUa, true, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "mp3", 64, "MP3 64k", "mp3", "MP3 • Compact",
                    realDur, lowSrc, refReferer, refUa, true, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "mp3", 128, "MP3 128k", "mp3", "MP3 • Standard",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "mp3", 192, "MP3 192k", "mp3", "MP3 • High Quality",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);
            addTranscodeAudioIfTierMissing(audioMap, "mp3", 320, "MP3 320k", "mp3", "MP3 • Ultra HD",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);

            addTranscodeAudioIfTierMissing(audioMap, "wav", 1411, "WAV Lossless", "pcm", "PCM WAV • Studio",
                    realDur, refDirectHigh, refReferer, refUa, false, res.engineUsed);
        }

        List<MediaFormatOption> sortedAudio = new ArrayList<>(audioMap.values());
        // Strict order: MP4/M4A (0) -> MP3 (1) -> WEBM/OPUS (2) -> WAV/OGG/Others (3)
        // Within group: default/original track first, then language name, then bitrate ascending
        Collections.sort(sortedAudio, (a, b) -> {
            int ga = audioGroupRank(a.extension);
            int gb = audioGroupRank(b.extension);
            if (ga != gb) return Integer.compare(ga, gb);

            boolean aDefault = a.audioLanguage == null || "Original".equalsIgnoreCase(a.audioTrackType);
            boolean bDefault = b.audioLanguage == null || "Original".equalsIgnoreCase(b.audioTrackType);
            if (aDefault != bDefault) return aDefault ? -1 : 1;

            String la = a.audioLanguage != null ? a.audioLanguage : "";
            String lb = b.audioLanguage != null ? b.audioLanguage : "";
            int lcmp = la.compareToIgnoreCase(lb);
            if (lcmp != 0) return lcmp;

            return Integer.compare(a.bitrateKbps, b.bitrateKbps);
        });
        res.audioOptions = sortedAudio;

        // Deduplicate video preserving unique (height, fps, codecFamily, isHdr, extension) variants
        Map<String, MediaFormatOption> videoMap = new LinkedHashMap<>();
        for (MediaFormatOption v : res.videoOptions) {
            String key = v.heightPx + "_" + (v.fps >= 48 ? 60 : 30) + "_"
                    + (v.codecFamily != null ? v.codecFamily : "") + "_" + (v.isHdr ? "hdr" : "sdr") + "_" + v.extension;
            if (!videoMap.containsKey(key)) {
                videoMap.put(key, v);
            }
        }

        // Only ensure 144p 3GP / 240p 3GP yt-dlp options when engine extracted YouTube-style platform without direct web video-only
        String srcLow = res.sourceUrl != null ? res.sourceUrl.toLowerCase(Locale.US) : "";
        boolean isYtOrGeneral = srcLow.contains("youtube.com") || srcLow.contains("youtu.be");
        if (isYtOrGeneral) {
            if (!hasVideoTier(videoMap, 144, "3gp")) {
                MediaFormatOption gp = new MediaFormatOption();
                gp.id = "std_144_3gp";
                gp.kind = MediaFormatOption.MediaKind.VIDEO;
                gp.heightPx = 144;
                gp.fps = 30;
                gp.codecFamily = "3gp";
                gp.extension = "3gp";
                gp.resolutionTag = "144p";
                gp.formatLabel = "144p 3GP";
                gp.codecSummary = "3GP • Feature Phone";
                gp.fileSizeBytes = realDur > 0 ? NativeCoreBridge.estimateMediaBytes(realDur, 180) : 0L;
                gp.ytDlpFormatExpr = "worst[ext=3gp]/worstvideo[height<=144]+worstaudio/worst";
                gp.isFeaturePhone = true;
                gp.engineSource = res.engineUsed;
                videoMap.put("144_30_3gp_sdr_3gp", gp);
            }
            if (!hasVideoTier(videoMap, 240, "3gp")) {
                MediaFormatOption gp2 = new MediaFormatOption();
                gp2.id = "std_240_3gp";
                gp2.kind = MediaFormatOption.MediaKind.VIDEO;
                gp2.heightPx = 240;
                gp2.fps = 30;
                gp2.codecFamily = "3gp";
                gp2.extension = "3gp";
                gp2.resolutionTag = "240p";
                gp2.formatLabel = "240p 3GP";
                gp2.codecSummary = "3GP • Compact";
                gp2.fileSizeBytes = realDur > 0 ? NativeCoreBridge.estimateMediaBytes(realDur, 320) : 0L;
                gp2.ytDlpFormatExpr = "best[height<=240][ext=3gp]/bestvideo[height<=240]+bestaudio/best[height<=240]/worst";
                gp2.isFeaturePhone = true;
                gp2.engineSource = res.engineUsed;
                videoMap.put("240_30_3gp_sdr_3gp", gp2);
            }
        }

        List<MediaFormatOption> sortedVideo = new ArrayList<>(videoMap.values());
        Collections.sort(sortedVideo, (a, b) -> {
            if (a.heightPx != b.heightPx) return Integer.compare(a.heightPx, b.heightPx);
            if (a.fps != b.fps) return Integer.compare(a.fps, b.fps);
            int extOrderA = videoExtRank(a.extension);
            int extOrderB = videoExtRank(b.extension);
            if (extOrderA != extOrderB) return Integer.compare(extOrderA, extOrderB);
            if (a.isHdr != b.isHdr) return a.isHdr ? 1 : -1;
            return String.valueOf(a.codecFamily).compareTo(String.valueOf(b.codecFamily));
        });
        res.videoOptions = sortedVideo;
    }

    public static int audioGroupRank(String ext) {
        if (ext == null) return 3;
        String low = ext.toLowerCase(Locale.US);
        if ("m4a".equals(low) || "mp4".equals(low)) return 0; // 1. MP4/M4A FIRST
        if ("mp3".equals(low)) return 1;                      // 2. MP3 SECOND
        if ("webm".equals(low) || "opus".equals(low)) return 2; // 3. WEBM/OPUS THIRD
        return 3;                                             // 4. WAV & others
    }

    private static int videoExtRank(String ext) {
        if ("3gp".equals(ext)) return 0;
        if ("mp4".equals(ext)) return 1;
        if ("webm".equals(ext)) return 2;
        return 3;
    }

    private static boolean hasVideoTier(Map<String, MediaFormatOption> map, int h, String ext) {
        for (MediaFormatOption v : map.values()) {
            if (v.heightPx == h && ext.equalsIgnoreCase(v.extension)) return true;
        }
        return false;
    }

    private static void addTranscodeAudioIfTierMissing(
            Map<String, MediaFormatOption> map,
            String ext, int kbps, String label, String codecFam, String codec,
            int realDurSec, String sourceUrl, String referer, String ua,
            boolean featurePhone, String engine
    ) {
        // Check if any real stream in same ext already matches within +-20kbps on default language
        for (MediaFormatOption existing : map.values()) {
            boolean isDefault = existing.audioLanguage == null || "Original".equalsIgnoreCase(existing.audioTrackType);
            if (isDefault && ext.equalsIgnoreCase(existing.extension)
                    && Math.abs(existing.bitrateKbps - kbps) <= 20) {
                return;
            }
        }
        String key = ext + "_" + kbps + "_";
        MediaFormatOption opt = new MediaFormatOption();
        opt.id = "std_" + key;
        opt.kind = MediaFormatOption.MediaKind.AUDIO;
        opt.formatLabel = label;
        opt.extension = ext;
        opt.resolutionTag = kbps + "k";
        opt.codecFamily = codecFam;
        opt.codecSummary = codec;
        opt.bitrateKbps = kbps;
        opt.fileSizeBytes = realDurSec > 0 ? NativeCoreBridge.estimateMediaBytes(realDurSec, kbps) : 0L;
        opt.directStreamUrl = sourceUrl;
        opt.httpReferer = referer;
        opt.httpUserAgent = ua;
        opt.transcodeAudio = true;
        opt.isFeaturePhone = featurePhone;
        opt.ytDlpFormatExpr = "m4a".equals(ext) ? "bestaudio[ext=m4a]/bestaudio" : "bestaudio/best";
        opt.engineSource = engine;
        map.put(key, opt);
    }
}
