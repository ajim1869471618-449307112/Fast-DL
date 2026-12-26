package com.azim.fast.dl.engine;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.azim.fast.dl.service.StorageOrganizer;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.mapper.VideoFormat;
import com.yausername.youtubedl_android.mapper.VideoInfo;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class YoutubeDlEngine {

    private static volatile boolean sInitialized = false;
    private static final Object INIT_LOCK = new Object();
    private static final String PREF_YTDLP = "fastdl_ytdlp_meta";
    private static final String KEY_LAST_UPDATE = "last_ytdlp_upd_ms";
    private static final long UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L;

    private YoutubeDlEngine() {}

    public static boolean isInitialized() {
        return sInitialized;
    }

    public static void ensureInitialized(Context context) throws Exception {
        if (sInitialized) return;
        synchronized (INIT_LOCK) {
            if (!sInitialized) {
                Context app = context.getApplicationContext();
                try {
                    YoutubeDL.getInstance().init(app);
                    FFmpeg.getInstance().init(app);
                    sInitialized = true;
                } catch (Throwable firstErr) {
                    File ydlDir = new File(app.getNoBackupFilesDir(), "youtubedl-android");
                    StorageOrganizer.deleteRecursively(ydlDir);
                    YoutubeDL.getInstance().init(app);
                    FFmpeg.getInstance().init(app);
                    sInitialized = true;
                }
            }
        }
    }

    public static boolean isUnmeteredWifi(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network active = cm.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(active);
        if (caps == null) return false;
        boolean hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        boolean unmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                && !cm.isActiveNetworkMetered();
        return hasWifi && unmetered;
    }

    /**
     * Lazy auto-update strictly gated to unmetered Wi-Fi.
     */
    public static void autoUpdateYoutubeDlIfDue(Context context) {
        try {
            Context app = context.getApplicationContext();
            if (!isUnmeteredWifi(app)) return;
            SharedPreferences sp = app.getSharedPreferences(PREF_YTDLP, Context.MODE_PRIVATE);
            long last = sp.getLong(KEY_LAST_UPDATE, 0L);
            long now = System.currentTimeMillis();
            if (now - last < UPDATE_INTERVAL_MS) return;

            ensureInitialized(app);
            YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel._STABLE);
            sp.edit().putLong(KEY_LAST_UPDATE, now).apply();
        } catch (Throwable ignored) {}
    }

    public static boolean transcodeAudioLocally(
            Context context,
            File inputAudio,
            File outputFile,
            String targetExt,
            int bitrateKbps
    ) {
        try {
            ensureInitialized(context);
            List<String> args = new ArrayList<>();
            args.add("-y");
            args.add("-i");
            args.add(inputAudio.getAbsolutePath());
            args.add("-vn");
            String ext = targetExt != null ? targetExt.toLowerCase(Locale.US) : "mp3";
            if ("mp3".equals(ext)) {
                args.add("-c:a");
                args.add("libmp3lame");
                args.add("-b:a");
                args.add(Math.max(48, bitrateKbps) + "k");
            } else if ("wav".equals(ext)) {
                args.add("-c:a");
                args.add("pcm_s16le");
            } else if ("m4a".equals(ext) || "mp4".equals(ext)) {
                args.add("-c:a");
                args.add("aac");
                args.add("-b:a");
                args.add(Math.max(48, bitrateKbps) + "k");
                args.add("-f");
                args.add("ipod");
            } else if ("webm".equals(ext) || "ogg".equals(ext)) {
                args.add("-c:a");
                args.add("libopus");
                args.add("-b:a");
                args.add(Math.max(48, bitrateKbps) + "k");
            }
            args.add(outputFile.getAbsolutePath());
            return runFfmpeg(context, args) && outputFile.exists() && outputFile.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Container-aware zero-transcode (-c copy) muxing so VP9/AV1/WebM/Opus never crash or reject MP4 containers.
     * Returns actual muxed File (.mp4, .webm, or .mkv) matching stream codecs cleanly.
     */
    public static File muxVideoAndAudioSmart(
            Context context,
            File videoFile,
            File audioFile,
            String videoExt,
            String videoCodecFamily,
            String audioExt,
            String audioCodecFamily,
            File stagingDir
    ) {
        try {
            ensureInitialized(context);
            String vExt = videoExt != null ? videoExt.toLowerCase(Locale.US) : "mp4";
            String vCodec = videoCodecFamily != null ? videoCodecFamily.toLowerCase(Locale.US) : "";
            String aCodec = audioCodecFamily != null ? audioCodecFamily.toLowerCase(Locale.US) : "";
            String aExt = audioExt != null ? audioExt.toLowerCase(Locale.US) : "m4a";

            boolean videoWebmLike = "webm".equals(vExt) || "vp9".equals(vCodec);
            boolean audioOpusLike = "webm".equals(aExt) || "opus".equals(aCodec) || "ogg".equals(aExt);

            String targetExt;
            if (videoWebmLike && audioOpusLike) {
                targetExt = "webm";
            } else if (!videoWebmLike && !audioOpusLike && !"av1".equals(vCodec)) {
                targetExt = "mp4";
            } else {
                // Mixed H264+Opus or AV1+Opus/AAC cleanly muxed without transcoding into Matroska (.mkv)
                targetExt = "mkv";
            }

            File outFile = new File(stagingDir, "muxed." + targetExt);
            if (outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }

            List<String> args = new ArrayList<>();
            args.add("-y");
            args.add("-i");
            args.add(videoFile.getAbsolutePath());
            args.add("-i");
            args.add(audioFile.getAbsolutePath());
            args.add("-c");
            args.add("copy");
            if ("mp4".equals(targetExt)) {
                args.add("-movflags");
                args.add("+faststart");
            }
            args.add(outFile.getAbsolutePath());

            if (runFfmpeg(context, args) && outFile.exists() && outFile.length() > 0) {
                return outFile;
            }

            // Last-resort container rescue to MKV if MP4/WebM container rejected an exotic codec tag
            if (!"mkv".equals(targetExt)) {
                File mkvFallback = new File(stagingDir, "muxed.mkv");
                if (mkvFallback.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    mkvFallback.delete();
                }
                List<String> mkvArgs = new ArrayList<>();
                mkvArgs.add("-y");
                mkvArgs.add("-i");
                mkvArgs.add(videoFile.getAbsolutePath());
                mkvArgs.add("-i");
                mkvArgs.add(audioFile.getAbsolutePath());
                mkvArgs.add("-c");
                mkvArgs.add("copy");
                mkvArgs.add(mkvFallback.getAbsolutePath());
                if (runFfmpeg(context, mkvArgs) && mkvFallback.exists() && mkvFallback.length() > 0) {
                    return mkvFallback;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static boolean downloadHlsStream(Context context, String hlsUrl, File outFile, String referer, String ua) {
        try {
            ensureInitialized(context);
            List<String> args = new ArrayList<>();
            args.add("-y");
            if (ua != null && !ua.isEmpty()) {
                args.add("-user_agent");
                args.add(ua);
            }
            if (referer != null && !referer.isEmpty()) {
                args.add("-headers");
                args.add("Referer: " + referer + "\r\n");
            }
            args.add("-i");
            args.add(hlsUrl);
            args.add("-c");
            args.add("copy");
            String lowOut = outFile.getName().toLowerCase(Locale.US);
            if (lowOut.endsWith(".mp4") || lowOut.endsWith(".m4a")) {
                args.add("-bsf:a");
                args.add("aac_adtstoasc");
            }
            args.add(outFile.getAbsolutePath());
            return runFfmpeg(context, args) && outFile.exists() && outFile.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean runFfmpeg(Context context, List<String> ffmpegArgs) throws IOException, InterruptedException {
        File nativeDir = new File(context.getApplicationInfo().nativeLibraryDir);
        File ffmpegBin = new File(nativeDir, "libffmpeg.so");
        if (!ffmpegBin.exists()) return false;

        File baseDir = new File(context.getNoBackupFilesDir(), "youtubedl-android");
        File pkgsDir = new File(baseDir, "packages");
        String ldPath = new File(pkgsDir, "ffmpeg/usr/lib").getAbsolutePath()
                + ":" + new File(pkgsDir, "python/usr/lib").getAbsolutePath();

        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegBin.getAbsolutePath());
        cmd.addAll(ffmpegArgs);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.environment().put("LD_LIBRARY_PATH", ldPath);
        Process p = pb.start();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            while (br.readLine() != null) {
                // Drain stream
            }
        }
        int exit = p.waitFor();
        return exit == 0;
    }

    public static MediaInfoResult extract(Context context, String url) {
        MediaInfoResult result = new MediaInfoResult();
        result.sourceUrl = url;
        result.engineUsed = "yt-dlp";
        try {
            ensureInitialized(context);
            autoUpdateYoutubeDlIfDue(context);

            YoutubeDLRequest req = new YoutubeDLRequest(url);
            req.addOption("--no-playlist");
            req.addOption("--no-warnings");
            req.addOption("--ignore-errors");
            req.addOption("--force-ipv4");
            VideoInfo info = YoutubeDL.getInstance().getInfo(req);

            result.title = info.getTitle() != null && !info.getTitle().isEmpty()
                    ? info.getTitle()
                    : (info.getFulltitle() != null ? info.getFulltitle() : "Media");
            result.uploader = info.getUploader() != null ? info.getUploader() : "";
            result.thumbnailUrl = info.getThumbnail();
            result.durationSeconds = Math.max(0, info.getDuration());
            result.platformName = info.getExtractorKey() != null && !info.getExtractorKey().isEmpty()
                    ? info.getExtractorKey()
                    : NewPipeExtractionEngine.detectPlatformName(url);

            List<VideoFormat> formats = info.getFormats();
            long bestM4aSize = 0;
            String bestM4aUrl = null;
            long bestWebmAudioSize = 0;
            String bestWebmAudioUrl = null;
            String smallestAudioUrl = null;
            int smallestBr = Integer.MAX_VALUE;

            if (formats != null) {
                for (VideoFormat f : formats) {
                    boolean hasVideo = f.getVcodec() != null && !"none".equalsIgnoreCase(f.getVcodec());
                    boolean hasAudio = f.getAcodec() != null && !"none".equalsIgnoreCase(f.getAcodec());
                    if (hasVideo || !hasAudio || f.getUrl() == null || f.getUrl().isEmpty()) continue;

                    int br = f.getAbr() > 0 ? f.getAbr() : (f.getTbr() > 0 ? f.getTbr() : 128);
                    long sz = resolveRealFormatSize(f, result.durationSeconds, br);
                    String rawExt = f.getExt() != null ? f.getExt().toLowerCase(Locale.US) : "m4a";
                    String ext = ("mp4".equals(rawExt) || "m4a".equals(rawExt)) ? "m4a"
                            : ("webm".equals(rawExt) || "opus".equals(rawExt) ? "webm" : rawExt);
                    String codecFam = "m4a".equals(ext) ? "aac" : ("webm".equals(ext) ? "opus" : ext);
                    String note = f.getFormatNote() != null ? f.getFormatNote().trim() : "";

                    if (br < smallestBr) {
                        smallestBr = br;
                        smallestAudioUrl = f.getUrl();
                    }
                    if ("m4a".equals(ext) && (bestM4aUrl == null || sz > bestM4aSize)) {
                        bestM4aUrl = f.getUrl();
                        bestM4aSize = sz;
                    }
                    if ("webm".equals(ext) && (bestWebmAudioUrl == null || sz > bestWebmAudioSize)) {
                        bestWebmAudioUrl = f.getUrl();
                        bestWebmAudioSize = sz;
                    }

                    MediaFormatOption ao = new MediaFormatOption();
                    ao.id = "ydl_a_" + ext + "_" + br + "_" + (f.getFormatId() != null ? f.getFormatId() : "");
                    ao.kind = MediaFormatOption.MediaKind.AUDIO;
                    ao.extension = ext;
                    ao.resolutionTag = br + "k";
                    ao.bitrateKbps = br;
                    ao.codecFamily = codecFam;
                    ao.formatLabel = ("m4a".equals(ext) ? "MP4 Audio (M4A " + br + "k)" : ext.toUpperCase(Locale.US) + " " + br + "k")
                            + (!note.isEmpty() && !note.equalsIgnoreCase("medium") && !note.equalsIgnoreCase("low") ? " • " + note : "");
                    ao.codecSummary = ("m4a".equals(ext) ? "MP4 AAC" : codecFam.toUpperCase(Locale.US));
                    ao.fileSizeBytes = sz;
                    ao.directStreamUrl = f.getUrl();
                    ao.transcodeAudio = false;
                    ao.isFeaturePhone = br <= 64;
                    ao.ytDlpFormatExpr = f.getFormatId() != null ? f.getFormatId() : "bestaudio/best";
                    ao.engineSource = "yt-dlp";
                    result.audioOptions.add(ao);
                }

                String mainAudioUrl = bestM4aUrl != null ? bestM4aUrl : bestWebmAudioUrl;
                String compactUrl = smallestAudioUrl != null ? smallestAudioUrl : mainAudioUrl;

                // Populate MP3 & WAV transcode options tied accurately to smallest/main audio source
                result.audioOptions.add(makeTranscodeAudio("ydl_mp3_48", "MP3 48k", "mp3", "48k", "MP3 • Feature Phone", 48,
                        estimateRealBytes(result.durationSeconds, 48), compactUrl != null ? compactUrl : mainAudioUrl, true));
                result.audioOptions.add(makeTranscodeAudio("ydl_mp3_64", "MP3 64k", "mp3", "64k", "MP3 • Compact", 64,
                        estimateRealBytes(result.durationSeconds, 64), compactUrl != null ? compactUrl : mainAudioUrl, true));
                result.audioOptions.add(makeTranscodeAudio("ydl_mp3_128", "MP3 128k", "mp3", "128k", "MP3 • Standard", 128,
                        estimateRealBytes(result.durationSeconds, 128), mainAudioUrl, false));
                result.audioOptions.add(makeTranscodeAudio("ydl_mp3_192", "MP3 192k", "mp3", "192k", "MP3 • High Quality", 192,
                        estimateRealBytes(result.durationSeconds, 192), mainAudioUrl, false));
                result.audioOptions.add(makeTranscodeAudio("ydl_mp3_320", "MP3 320k", "mp3", "320k", "MP3 • Studio 320k", 320,
                        estimateRealBytes(result.durationSeconds, 320), mainAudioUrl, false));
                result.audioOptions.add(makeTranscodeAudio("ydl_wav", "WAV Lossless", "wav", "1411k", "PCM WAV • Studio", 1411,
                        estimateRealBytes(result.durationSeconds, 1411), mainAudioUrl, false));

                Map<String, MediaFormatOption> videoBuckets = new HashMap<>();
                for (VideoFormat f : formats) {
                    boolean hasVideo = f.getVcodec() != null && !"none".equalsIgnoreCase(f.getVcodec());
                    if (!hasVideo) continue;
                    int h = f.getHeight() > 0 ? f.getHeight() : 360;
                    int fps = f.getFps() > 0 ? f.getFps() : 30;
                    String rawExt = f.getExt() != null ? f.getExt().toLowerCase(Locale.US) : "mp4";
                    if (!"mp4".equals(rawExt) && !"3gp".equals(rawExt) && !"webm".equals(rawExt)) continue;

                    String vcodec = f.getVcodec() != null ? f.getVcodec().toLowerCase(Locale.US) : "";
                    String codecFam = vcodec.contains("av01") || vcodec.contains("av1") ? "av1"
                            : (vcodec.contains("vp09") || vcodec.contains("vp9") || "webm".equals(rawExt) ? "vp9"
                            : ("3gp".equals(rawExt) ? "3gp" : "h264"));
                    String note = f.getFormatNote() != null ? f.getFormatNote().toUpperCase(Locale.US) : "";
                    boolean isHdr = note.contains("HDR") || vcodec.contains(".10.");

                    boolean hasAudio = f.getAcodec() != null && !"none".equalsIgnoreCase(f.getAcodec());
                    long rawSz = resolveRealFormatSize(f, result.durationSeconds, estimateVideoKbps(h, fps));

                    String outExt = rawExt;
                    String pairedUrl = null;
                    String pairedExt = null;
                    String pairedCodec = null;
                    long totalEst = rawSz;

                    if (!hasAudio) {
                        if ("webm".equals(rawExt) || "vp9".equals(codecFam)) {
                            if (bestWebmAudioUrl != null) {
                                pairedUrl = bestWebmAudioUrl;
                                pairedExt = "webm";
                                pairedCodec = "opus";
                                outExt = "webm";
                                totalEst = (rawSz > 0 && bestWebmAudioSize > 0) ? (rawSz + bestWebmAudioSize) : rawSz;
                            } else if (bestM4aUrl != null) {
                                pairedUrl = bestM4aUrl;
                                pairedExt = "m4a";
                                pairedCodec = "aac";
                                outExt = "mkv";
                                totalEst = (rawSz > 0 && bestM4aSize > 0) ? (rawSz + bestM4aSize) : rawSz;
                            }
                        } else {
                            if (bestM4aUrl != null) {
                                pairedUrl = bestM4aUrl;
                                pairedExt = "m4a";
                                pairedCodec = "aac";
                                outExt = "mp4";
                                totalEst = (rawSz > 0 && bestM4aSize > 0) ? (rawSz + bestM4aSize) : rawSz;
                            } else if (bestWebmAudioUrl != null) {
                                pairedUrl = bestWebmAudioUrl;
                                pairedExt = "webm";
                                pairedCodec = "opus";
                                outExt = "mkv";
                                totalEst = (rawSz > 0 && bestWebmAudioSize > 0) ? (rawSz + bestWebmAudioSize) : rawSz;
                            }
                        }
                    }

                    String fpsKey = fps >= 48 ? "60" : "30";
                    String key = h + "_" + fpsKey + "_" + codecFam + "_" + (isHdr ? "hdr" : "sdr") + "_" + outExt;
                    if (videoBuckets.containsKey(key)) continue;

                    MediaFormatOption opt = makeVideoPreset(
                            "ydl_v_" + key,
                            h,
                            fps,
                            isHdr,
                            codecFam,
                            outExt,
                            formatLabel(h, fps, isHdr, outExt, codecFam),
                            codecFam.toUpperCase(Locale.US) + (fps >= 48 ? " " + fps + "fps" : "") + (isHdr ? " HDR" : ""),
                            totalEst,
                            hasAudio && f.getFormatId() != null
                                    ? f.getFormatId()
                                    : (f.getFormatId() != null ? f.getFormatId() + "+bestaudio/best[height<=" + h + "]" : "bestvideo[height<=" + h + "]+bestaudio/best[height<=" + h + "]"),
                            "3gp".equals(outExt) || h <= 240
                    );
                    if (f.getUrl() != null && !f.getUrl().isEmpty() && (hasAudio || pairedUrl != null)) {
                        opt.directStreamUrl = f.getUrl();
                        opt.pairedAudioUrl = pairedUrl;
                        opt.pairedAudioExt = pairedExt != null ? pairedExt : "m4a";
                        opt.pairedAudioCodec = pairedCodec != null ? pairedCodec : "aac";
                    }
                    videoBuckets.put(key, opt);
                }
                result.videoOptions.addAll(videoBuckets.values());
            }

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

    private static MediaFormatOption makeTranscodeAudio(
            String id, String label, String ext, String tag, String codec,
            int kbps, long bytes, String directUrl, boolean featurePhone
    ) {
        MediaFormatOption opt = new MediaFormatOption();
        opt.id = id;
        opt.kind = MediaFormatOption.MediaKind.AUDIO;
        opt.formatLabel = label;
        opt.extension = ext;
        opt.resolutionTag = tag;
        opt.codecFamily = "wav".equals(ext) ? "pcm" : ext;
        opt.codecSummary = codec;
        opt.bitrateKbps = kbps;
        opt.fileSizeBytes = bytes;
        opt.directStreamUrl = directUrl;
        opt.transcodeAudio = true;
        opt.isFeaturePhone = featurePhone;
        opt.ytDlpFormatExpr = "bestaudio/best";
        opt.engineSource = "yt-dlp";
        return opt;
    }

    private static MediaFormatOption makeVideoPreset(
            String id, int height, int fps, boolean isHdr, String codecFam, String ext,
            String label, String codec, long bytes, String expr, boolean featurePhone
    ) {
        MediaFormatOption opt = new MediaFormatOption();
        opt.id = id;
        opt.kind = MediaFormatOption.MediaKind.VIDEO;
        opt.heightPx = height;
        opt.fps = fps;
        opt.isHdr = isHdr;
        opt.codecFamily = codecFam;
        opt.extension = ext;
        opt.resolutionTag = height + (fps >= 48 ? "p60" : "p");
        opt.formatLabel = label;
        opt.codecSummary = codec;
        opt.fileSizeBytes = bytes;
        opt.ytDlpFormatExpr = expr;
        opt.isFeaturePhone = featurePhone;
        opt.engineSource = "yt-dlp";
        return opt;
    }

    private static long resolveRealFormatSize(VideoFormat f, int durationSec, int fallbackKbps) {
        if (f.getFileSize() > 0) return f.getFileSize();
        if (f.getFileSizeApproximate() > 0) return f.getFileSizeApproximate();
        int br = f.getTbr() > 0 ? f.getTbr() : fallbackKbps;
        return estimateRealBytes(durationSec, br);
    }

    private static long estimateRealBytes(int durSec, int kbps) {
        if (durSec <= 0 || kbps <= 0) return 0L;
        return NativeCoreBridge.estimateMediaBytes(durSec, kbps);
    }

    private static int estimateVideoKbps(int h, int fps) {
        int base = h <= 144 ? 180 : (h <= 240 ? 350 : (h <= 360 ? 700 : (h <= 480 ? 1200 : (h <= 720 ? 2600 : (h <= 1080 ? 5200 : 11000)))));
        return fps >= 48 ? (int) (base * 1.45) : base;
    }

    private static String formatLabel(int height, int fps, boolean hdr, String ext, String codecFam) {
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
        return sb.toString();
    }
}
