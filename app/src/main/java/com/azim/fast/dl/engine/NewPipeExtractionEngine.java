package com.azim.fast.dl.engine;

import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.services.youtube.ItagItem;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;

public final class NewPipeExtractionEngine {

    private static volatile boolean sInitialized = false;

    private NewPipeExtractionEngine() {}

    public static synchronized void ensureInit() {
        if (!sInitialized) {
            NewPipe.init(NewPipeOkHttpDownloader.getInstance());
            sInitialized = true;
        }
    }

    public static MediaInfoResult extract(String url) {
        MediaInfoResult result = new MediaInfoResult();
        result.sourceUrl = url;
        result.engineUsed = "NewPipe";
        try {
            ensureInit();
            StreamInfo info = StreamInfo.getInfo(url);
            result.title = info.getName() != null ? info.getName() : "Media";
            result.uploader = info.getUploaderName() != null ? info.getUploaderName() : "";
            result.durationSeconds = (int) Math.max(0L, info.getDuration());
            result.platformName = detectPlatformName(url);

            List<Image> thumbs = info.getThumbnails();
            if (thumbs != null && !thumbs.isEmpty()) {
                result.thumbnailUrl = thumbs.get(thumbs.size() - 1).getUrl();
            }

            AudioStream primaryM4a = null;
            AudioStream primaryWebm = null;
            AudioStream primaryBest = null;
            AudioStream smallestAny = null;
            int smallestBitrate = Integer.MAX_VALUE;

            List<AudioStream> audioStreams = info.getAudioStreams();
            if (audioStreams != null) {
                for (AudioStream as : audioStreams) {
                    if (as.getContent() == null || as.getContent().isEmpty()) continue;

                    MediaFormat fmt = as.getFormat();
                    String rawSuffix = (fmt != null && fmt.getSuffix() != null)
                            ? fmt.getSuffix().toLowerCase(Locale.US) : "m4a";
                    String ext = normalizeAudioExt(rawSuffix, as.getCodec());
                    int br = resolveAudioBitrate(as);
                    long realBytes = resolveStreamSize(as.getItagItem(), result.durationSeconds, br);

                    String langDisplay = formatAudioLanguage(as);
                    String trackTypeLabel = formatTrackType(as.getAudioTrackType());
                    boolean isDefaultOrOriginal = (as.getAudioTrackType() == null
                            || as.getAudioTrackType() == AudioTrackType.ORIGINAL
                            || langDisplay.isEmpty());

                    if (br < smallestBitrate) {
                        smallestBitrate = br;
                        smallestAny = as;
                    }
                    if (isDefaultOrOriginal || primaryBest == null) {
                        if (primaryBest == null || br > resolveAudioBitrate(primaryBest)) {
                            primaryBest = as;
                        }
                    }
                    if ("m4a".equals(ext) && (isDefaultOrOriginal || primaryM4a == null)) {
                        if (primaryM4a == null || br > resolveAudioBitrate(primaryM4a)) {
                            primaryM4a = as;
                        }
                    }
                    if ("webm".equals(ext) && (isDefaultOrOriginal || primaryWebm == null)) {
                        if (primaryWebm == null || br > resolveAudioBitrate(primaryWebm)) {
                            primaryWebm = as;
                        }
                    }

                    MediaFormatOption nativeAudio = new MediaFormatOption();
                    nativeAudio.id = "np_a_" + ext + "_" + br + "_" + sanitizeId(langDisplay) + "_" + as.getItag();
                    nativeAudio.kind = MediaFormatOption.MediaKind.AUDIO;
                    nativeAudio.extension = ext;
                    nativeAudio.bitrateKbps = br;
                    nativeAudio.resolutionTag = br + "k";
                    nativeAudio.codecFamily = "m4a".equals(ext) ? "aac" : ("webm".equals(ext) ? "opus" : ext);
                    nativeAudio.audioLanguage = langDisplay.isEmpty() ? null : langDisplay;
                    nativeAudio.audioTrackType = trackTypeLabel.isEmpty() ? null : trackTypeLabel;
                    nativeAudio.formatLabel = buildAudioLabel(ext, br, langDisplay, trackTypeLabel);
                    nativeAudio.codecSummary = buildAudioCodecSummary(ext, nativeAudio.codecFamily, br, langDisplay, trackTypeLabel);
                    nativeAudio.fileSizeBytes = realBytes;
                    nativeAudio.directStreamUrl = as.getContent();
                    nativeAudio.transcodeAudio = false;
                    nativeAudio.isFeaturePhone = br <= 64;
                    nativeAudio.ytDlpFormatExpr = as.getItag() > 0
                            ? String.valueOf(as.getItag())
                            : ("m4a".equals(ext) ? "bestaudio[ext=m4a]/bestaudio" : "bestaudio[ext=webm]/bestaudio");
                    nativeAudio.engineSource = "NewPipe";
                    result.audioOptions.add(nativeAudio);
                }
            }

            String primaryAudioUrl = primaryM4a != null ? primaryM4a.getContent()
                    : (primaryBest != null ? primaryBest.getContent() : null);
            String compactAudioUrl = (smallestAny != null) ? smallestAny.getContent() : primaryAudioUrl;

            // Only create transcode presets if there is a real audio source stream
            if (primaryAudioUrl != null) {
                int[] mp3Rates = {48, 64, 128, 192, 320};
                String[] mp3Descs = {
                        "MP3 • Feature Phone",
                        "MP3 • Compact",
                        "MP3 • Standard",
                        "MP3 • High Quality",
                        "MP3 • Studio 320k"
                };
                for (int i = 0; i < mp3Rates.length; i++) {
                    int kbps = mp3Rates[i];
                    String srcForBitrate = (kbps <= smallestBitrate + 16 && compactAudioUrl != null)
                            ? compactAudioUrl : primaryAudioUrl;
                    long estBytes = estimateRealBytes(result.durationSeconds, kbps);
                    result.audioOptions.add(buildAudioTranscode(
                            "np_mp3_" + kbps,
                            "MP3 " + kbps + "k",
                            "mp3",
                            kbps + "k",
                            "mp3",
                            mp3Descs[i],
                            kbps,
                            estBytes,
                            srcForBitrate,
                            "bestaudio/best",
                            kbps <= 64
                    ));
                }

                result.audioOptions.add(buildAudioTranscode(
                        "np_wav",
                        "WAV Lossless",
                        "wav",
                        "1411k",
                        "pcm",
                        "PCM WAV • Studio",
                        1411,
                        estimateRealBytes(result.durationSeconds, 1411),
                        primaryAudioUrl,
                        "bestaudio/best",
                        false
                ));
            }

            // Video Options: preserve ALL genuine heights, fps (30 vs 60), HDR, H.264/MP4, VP9/AV1/WebM
            Map<String, MediaFormatOption> videoBuckets = new HashMap<>();

            List<VideoStream> progStreams = info.getVideoStreams();
            if (progStreams != null) {
                for (VideoStream vs : progStreams) {
                    if (vs.getContent() == null || vs.getContent().isEmpty()) continue;
                    int h = parseHeight(vs);
                    int fps = vs.getFps() > 0 ? vs.getFps() : 30;
                    String rawExt = vs.getFormat() != null ? vs.getFormat().getSuffix().toLowerCase(Locale.US) : "mp4";
                    String ext = "3gp".equals(rawExt) ? "3gp" : ("webm".equals(rawExt) ? "webm" : "mp4");
                    String codecFam = normalizeVideoCodec(vs.getCodec(), ext);
                    boolean isHdr = isHdrStream(vs);

                    String fpsKey = fps >= 48 ? "60" : "30";
                    String key = h + "_" + fpsKey + "_" + codecFam + "_" + (isHdr ? "hdr" : "sdr") + "_" + ext;

                    MediaFormatOption opt = new MediaFormatOption();
                    opt.id = "np_p_" + key + "_" + vs.getItag();
                    opt.kind = MediaFormatOption.MediaKind.VIDEO;
                    opt.heightPx = h;
                    opt.fps = fps;
                    opt.isHdr = isHdr;
                    opt.codecFamily = codecFam;
                    opt.extension = ext;
                    opt.resolutionTag = h + (fps >= 48 ? "p60" : "p");
                    opt.formatLabel = formatVideoTitle(h, fps, isHdr, ext, codecFam);
                    opt.codecSummary = formatVideoCodecSummary(codecFam, fps, isHdr, ext, true);
                    opt.isFeaturePhone = "3gp".equals(ext) || h <= 240;
                    opt.fileSizeBytes = resolveStreamSize(vs.getItagItem(), result.durationSeconds, estimateVideoBitrate(h, fps));
                    opt.directStreamUrl = vs.getContent();
                    opt.ytDlpFormatExpr = vs.getItag() > 0
                            ? String.valueOf(vs.getItag())
                            : ("3gp".equals(ext) ? "worst[ext=3gp]/worst[height<=" + h + "]" : "best[height<=" + h + "][ext=mp4]/best[height<=" + h + "]");
                    opt.engineSource = "NewPipe";
                    videoBuckets.put(key, opt);
                }
            }

            List<VideoStream> adaptiveStreams = info.getVideoOnlyStreams();
            if (adaptiveStreams != null) {
                for (VideoStream vs : adaptiveStreams) {
                    if (vs.getContent() == null || vs.getContent().isEmpty()) continue;
                    int h = parseHeight(vs);
                    if (h < 144) continue;
                    int fps = vs.getFps() > 0 ? vs.getFps() : 30;
                    String rawExt = vs.getFormat() != null ? vs.getFormat().getSuffix().toLowerCase(Locale.US) : "mp4";
                    if (!"mp4".equals(rawExt) && !"webm".equals(rawExt)) continue;

                    String codecFam = normalizeVideoCodec(vs.getCodec(), rawExt);
                    boolean isHdr = isHdrStream(vs);

                    // Match best paired audio by container compatibility to guarantee crash-free fast muxing
                    AudioStream chosenAudio;
                    String pairedExt;
                    String pairedCodec;
                    String outContainer;
                    if ("webm".equals(rawExt) || "vp9".equals(codecFam)) {
                        chosenAudio = primaryWebm != null ? primaryWebm : (primaryM4a != null ? primaryM4a : primaryBest);
                        if (chosenAudio == primaryWebm && primaryWebm != null) {
                            pairedExt = "webm";
                            pairedCodec = "opus";
                            outContainer = "webm";
                        } else {
                            pairedExt = "m4a";
                            pairedCodec = "aac";
                            outContainer = "mkv";
                        }
                    } else {
                        chosenAudio = primaryM4a != null ? primaryM4a : (primaryBest != null ? primaryBest : primaryWebm);
                        if (chosenAudio == primaryM4a && primaryM4a != null) {
                            pairedExt = "m4a";
                            pairedCodec = "aac";
                            outContainer = "mp4";
                        } else {
                            pairedExt = "webm";
                            pairedCodec = "opus";
                            outContainer = "mkv";
                        }
                    }

                    String fpsKey = fps >= 48 ? "60" : "30";
                    String key = h + "_" + fpsKey + "_" + codecFam + "_" + (isHdr ? "hdr" : "sdr") + "_" + outContainer;
                    if (videoBuckets.containsKey(key)) continue;

                    long vBytes = resolveStreamSize(vs.getItagItem(), result.durationSeconds, estimateVideoBitrate(h, fps));
                    long aBytes = chosenAudio != null
                            ? resolveStreamSize(chosenAudio.getItagItem(), result.durationSeconds, resolveAudioBitrate(chosenAudio))
                            : 0L;
                    long totalBytes = (vBytes > 0 && aBytes > 0) ? (vBytes + aBytes) : vBytes;

                    MediaFormatOption opt = new MediaFormatOption();
                    opt.id = "np_a_" + key + "_" + vs.getItag();
                    opt.kind = MediaFormatOption.MediaKind.VIDEO;
                    opt.heightPx = h;
                    opt.fps = fps;
                    opt.isHdr = isHdr;
                    opt.codecFamily = codecFam;
                    opt.extension = outContainer;
                    opt.resolutionTag = h + (fps >= 48 ? "p60" : "p");
                    opt.formatLabel = formatVideoTitle(h, fps, isHdr, outContainer, codecFam);
                    opt.codecSummary = formatVideoCodecSummary(codecFam, fps, isHdr, outContainer, false)
                            + " + " + pairedCodec.toUpperCase(Locale.US);
                    opt.fileSizeBytes = totalBytes;
                    opt.directStreamUrl = vs.getContent();
                    opt.pairedAudioUrl = chosenAudio != null ? chosenAudio.getContent() : null;
                    opt.pairedAudioExt = pairedExt;
                    opt.pairedAudioCodec = pairedCodec;
                    opt.isFeaturePhone = h <= 240;
                    opt.ytDlpFormatExpr = vs.getItag() > 0 && chosenAudio != null && chosenAudio.getItag() > 0
                            ? (vs.getItag() + "+" + chosenAudio.getItag() + "/bestvideo[height<=" + h + "]+bestaudio/best[height<=" + h + "]")
                            : ("bestvideo[height<=" + h + "][ext=" + rawExt + "]+bestaudio/bestvideo[height<=" + h + "]+bestaudio/best[height<=" + h + "]");
                    opt.engineSource = "NewPipe";
                    videoBuckets.put(key, opt);
                }
            }

            result.videoOptions.addAll(videoBuckets.values());
            Collections.sort(result.videoOptions, (a, b) -> {
                if (a.heightPx != b.heightPx) return Integer.compare(a.heightPx, b.heightPx);
                if (a.fps != b.fps) return Integer.compare(a.fps, b.fps);
                return String.valueOf(a.formatLabel).compareTo(String.valueOf(b.formatLabel));
            });
        } catch (Throwable t) {
            result.errorMessage = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        }
        return result;
    }

    private static MediaFormatOption buildAudioTranscode(
            String id, String label, String ext, String tag, String codecFam, String codec,
            int kbps, long bytes, String directUrl, String ytDlpExpr, boolean featurePhone
    ) {
        MediaFormatOption opt = new MediaFormatOption();
        opt.id = id;
        opt.kind = MediaFormatOption.MediaKind.AUDIO;
        opt.formatLabel = label;
        opt.extension = ext;
        opt.resolutionTag = tag;
        opt.codecFamily = codecFam;
        opt.codecSummary = codec;
        opt.bitrateKbps = kbps;
        opt.fileSizeBytes = bytes;
        opt.directStreamUrl = directUrl;
        opt.ytDlpFormatExpr = ytDlpExpr;
        opt.transcodeAudio = true;
        opt.isFeaturePhone = featurePhone;
        opt.engineSource = "NewPipe";
        return opt;
    }

    private static String normalizeAudioExt(String rawSuffix, String codec) {
        if ("mp4".equals(rawSuffix) || "m4a".equals(rawSuffix)) return "m4a";
        if ("webm".equals(rawSuffix) || (codec != null && codec.toLowerCase(Locale.US).contains("opus"))) return "webm";
        if ("ogg".equals(rawSuffix) || "opus".equals(rawSuffix)) return "ogg";
        return rawSuffix.isEmpty() ? "m4a" : rawSuffix;
    }

    private static int resolveAudioBitrate(AudioStream as) {
        int avg = as.getAverageBitrate();
        if (avg > 0) return avg;
        int br = as.getBitrate();
        if (br > 0) return br >= 1000 ? (br / 1000) : br;
        return 128;
    }

    private static String formatAudioLanguage(AudioStream as) {
        Locale loc = as.getAudioLocale();
        if (loc != null) {
            String disp = loc.getDisplayLanguage(Locale.ENGLISH);
            if (disp != null && !disp.trim().isEmpty() && !"und".equalsIgnoreCase(disp)) {
                return capitalizeFirst(disp.trim());
            }
        }
        String tn = as.getAudioTrackName();
        if (tn != null && !tn.trim().isEmpty()) {
            return tn.trim();
        }
        return "";
    }

    private static String formatTrackType(AudioTrackType type) {
        if (type == null) return "";
        if (type == AudioTrackType.ORIGINAL) return "Original";
        if (type == AudioTrackType.DUBBED) return "Dubbed";
        if (type == AudioTrackType.DESCRIPTIVE) return "Descriptive";
        if (type == AudioTrackType.SECONDARY) return "Secondary";
        return "";
    }

    private static String buildAudioLabel(String ext, int br, String lang, String trackType) {
        String base = "m4a".equals(ext) ? ("MP4 Audio (M4A " + br + "k)") : (ext.toUpperCase(Locale.US) + " " + br + "k");
        if (!lang.isEmpty()) {
            return base + " • " + lang;
        }
        if ("Dubbed".equals(trackType)) {
            return base + " • Dubbed";
        }
        return base;
    }

    private static String buildAudioCodecSummary(String ext, String codecFam, int br, String lang, String trackType) {
        StringBuilder sb = new StringBuilder();
        sb.append("m4a".equals(ext) ? "MP4 AAC" : codecFam.toUpperCase(Locale.US));
        if (!lang.isEmpty()) {
            sb.append(" • ").append(lang);
            if (!trackType.isEmpty()) {
                sb.append(" (").append(trackType).append(")");
            }
        } else if (!trackType.isEmpty()) {
            sb.append(" • ").append(trackType);
        } else if (br <= 64) {
            sb.append(" • Compact");
        }
        return sb.toString();
    }

    private static String capitalizeFirst(String s) {
        if (s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String sanitizeId(String s) {
        return s == null ? "" : s.replaceAll("[^A-Za-z0-9]", "");
    }

    private static int parseHeight(VideoStream vs) {
        int h = vs.getHeight();
        if (h > 0) return h;
        String res = vs.getResolution();
        if (res != null) {
            String digits = res.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                try {
                    return Integer.parseInt(digits);
                } catch (NumberFormatException ignored) {}
            }
        }
        return 360;
    }

    private static String normalizeVideoCodec(String codec, String ext) {
        if (codec != null) {
            String low = codec.toLowerCase(Locale.US);
            if (low.contains("av01") || low.contains("av1")) return "av1";
            if (low.contains("vp09") || low.contains("vp9") || low.contains("vp8")) return "vp9";
            if (low.contains("avc") || low.contains("h264")) return "h264";
            if (low.contains("hvc") || low.contains("hev")) return "hevc";
        }
        if ("3gp".equals(ext)) return "3gp";
        if ("webm".equals(ext)) return "vp9";
        return "h264";
    }

    private static boolean isHdrStream(VideoStream vs) {
        ItagItem it = vs.getItagItem();
        String resStr = it != null ? it.getResolutionString() : vs.getResolution();
        if (resStr != null && resStr.toUpperCase(Locale.US).contains("HDR")) return true;
        String codec = vs.getCodec();
        if (codec != null) {
            String low = codec.toLowerCase(Locale.US);
            if (low.startsWith("vp09.02") || low.contains(".10.") || low.contains(".12.")) {
                return true;
            }
        }
        return false;
    }

    private static long resolveStreamSize(ItagItem item, int durationSec, int fallbackKbps) {
        if (item != null && item.getContentLength() > 0) {
            return item.getContentLength();
        }
        int br = (item != null && item.getBitrate() > 0) ? (item.getBitrate() / 1000) : fallbackKbps;
        return estimateRealBytes(durationSec, Math.max(br, 48));
    }

    private static long estimateRealBytes(int durationSec, int bitrateKbps) {
        if (durationSec <= 0 || bitrateKbps <= 0) return 0L;
        return NativeCoreBridge.estimateMediaBytes(durationSec, bitrateKbps);
    }

    private static int estimateVideoBitrate(int height, int fps) {
        int base;
        if (height <= 144) base = 180;
        else if (height <= 240) base = 350;
        else if (height <= 360) base = 700;
        else if (height <= 480) base = 1200;
        else if (height <= 720) base = 2600;
        else if (height <= 1080) base = 5200;
        else if (height <= 1440) base = 10500;
        else base = 18000;
        return fps >= 48 ? (int) (base * 1.45) : base;
    }

    private static String formatVideoTitle(int height, int fps, boolean hdr, String ext, String codecFam) {
        StringBuilder sb = new StringBuilder();
        sb.append(height).append("p");
        if (fps >= 48) sb.append("60");
        if (height >= 2160) sb.append(" 4K");
        else if (height >= 1440) sb.append(" 2K");
        else if (height >= 1080) sb.append(" Full HD");
        else if (height >= 720) sb.append(" HD");
        if (hdr) sb.append(" HDR");
        sb.append(" ").append(ext.toUpperCase(Locale.US));
        if ("av1".equals(codecFam)) sb.append(" (AV1)");
        else if ("vp9".equals(codecFam) && !"webm".equals(ext)) sb.append(" (VP9)");
        return sb.toString();
    }

    private static String formatVideoCodecSummary(String codecFam, int fps, boolean hdr, String ext, boolean progressive) {
        String c = "h264".equals(codecFam) ? "H.264"
                : ("vp9".equals(codecFam) ? "VP9" : ("av1".equals(codecFam) ? "AV1" : codecFam.toUpperCase(Locale.US)));
        StringBuilder sb = new StringBuilder(c);
        if (fps >= 48) sb.append(" • ").append(fps).append("fps");
        if (hdr) sb.append(" • HDR");
        if ("3gp".equals(ext)) sb.append(" • Feature Phone");
        else if (progressive) sb.append(" • Direct");
        return sb.toString();
    }

    public static String detectPlatformName(String url) {
        if (url == null) return "Web Media";
        String low = url.toLowerCase(Locale.US);
        if (low.contains("youtube.com") || low.contains("youtu.be")) return "YouTube";
        if (low.contains("tiktok.com")) return "TikTok";
        if (low.contains("facebook.com") || low.contains("fb.watch") || low.contains("fb.com")) return "Facebook";
        if (low.contains("instagram.com")) return "Instagram";
        if (low.contains("twitter.com") || low.contains("x.com")) return "X / Twitter";
        if (low.contains("reddit.com") || low.contains("redd.it") || low.contains("v.redd.it")) return "Reddit";
        if (low.contains("pinterest.com") || low.contains("pin.it")) return "Pinterest";
        if (low.contains("suno.com") || low.contains("suno.ai")) return "Suno AI";
        if (low.contains("starmakerstudios.com")) return "StarMaker";
        if (low.contains("soundcloud.com")) return "SoundCloud";
        if (low.contains("vimeo.com")) return "Vimeo";
        return "Web Media";
    }
}
