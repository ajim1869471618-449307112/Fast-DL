package com.azim.fast.dl.engine;

import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

public final class DirectPlatformExtractor {

    private static final Pattern YT_ID_PATTERN = Pattern.compile(
            "(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})"
    );
    private static final Pattern DIRECT_MEDIA_URL_PATTERN = Pattern.compile(
            "(https?:\\\\?/\\\\?/[^\"'\\s<>]+?\\.(?:mp4|mp3|m4a|wav|webm|ogg|aac|m3u8)(?:\\?[^\"'\\s<>]*)?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern FB_HD_PATTERN = Pattern.compile(
            "\"(?:browser_native_hd_url|playable_url_quality_hd|hd_src)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern FB_SD_PATTERN = Pattern.compile(
            "\"(?:browser_native_sd_url|playable_url|sd_src)\"\\s*:\\s*\"([^\"]+)\""
    );
    private static final Pattern SUNO_AUDIO_PATTERN = Pattern.compile(
            "\"(?:audio_url|audioUrl|mp3_url)\"\\s*:\\s*\"(https?://[^\"\\s]+)\""
    );
    private static final Pattern SUNO_VIDEO_PATTERN = Pattern.compile(
            "\"(?:video_url|videoUrl|mp4_url)\"\\s*:\\s*\"(https?://[^\"\\s]+)\""
    );
    private static final Pattern SUNO_DURATION_PATTERN = Pattern.compile(
            "\"duration\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)"
    );
    private static final Pattern STARMAKER_MEDIA_PATTERN = Pattern.compile(
            "\"(?:mediaUrl|videoUrl|audioUrl|recordUrl|playUrl|mp4Url|mp3Url|media_url|video_url)\"\\s*:\\s*\"(https?:\\\\?/\\\\?/[^\"\\s]+)\""
    );

    private DirectPlatformExtractor() {}

    public static MediaInfoResult extract(String url) {
        MediaInfoResult result = new MediaInfoResult();
        result.sourceUrl = url;
        result.engineUsed = "DirectNative";
        result.platformName = NewPipeExtractionEngine.detectPlatformName(url);

        try {
            String low = url.toLowerCase(Locale.US);
            if (low.contains("youtube.com") || low.contains("youtu.be")) {
                MediaInfoResult yt = extractYouTubeInnertubeMultiClient(url);
                if (yt.isSuccess()) return yt;
            }
            if (low.contains("tiktok.com")) {
                MediaInfoResult tt = extractTikTokDual(url);
                if (tt.isSuccess()) return tt;
            }
            if (low.contains("facebook.com") || low.contains("fb.watch") || low.contains("fb.com")) {
                MediaInfoResult fb = extractFacebookDirect(url);
                if (fb.isSuccess()) return fb;
            }
            if (low.contains("suno.com") || low.contains("suno.ai")) {
                MediaInfoResult suno = extractSunoAi(url);
                if (suno.isSuccess()) return suno;
            }
            if (low.contains("starmakerstudios.com")) {
                MediaInfoResult sm = extractStarMaker(url);
                if (sm.isSuccess()) return sm;
            }
            return extractHtmlOpenGraph(url);
        } catch (Throwable t) {
            result.errorMessage = t.getMessage();
            return result;
        }
    }

    private static MediaInfoResult extractYouTubeInnertubeMultiClient(String url) {
        Matcher m = YT_ID_PATTERN.matcher(url);
        if (!m.find()) {
            MediaInfoResult empty = new MediaInfoResult();
            empty.sourceUrl = url;
            empty.errorMessage = "Video ID not found";
            return empty;
        }
        String videoId = m.group(1);

        String[][] clients = {
                {"ANDROID_VR", "1.60.19", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 13; en_US)"},
                {"IOS", "19.45.4", "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1 like Mac OS X)"},
                {"TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", OkHttpClientProvider.DESKTOP_UA}
        };

        MediaInfoResult lastAttempt = new MediaInfoResult();
        for (String[] cfg : clients) {
            lastAttempt = queryInnertubeClient(url, videoId, cfg[0], cfg[1], cfg[2]);
            if (lastAttempt.isSuccess()) {
                return lastAttempt;
            }
        }
        return lastAttempt;
    }

    private static MediaInfoResult queryInnertubeClient(
            String originalUrl, String videoId, String clientName, String clientVersion, String userAgent
    ) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = originalUrl;
        res.platformName = "YouTube";
        res.engineUsed = "Innertube-" + clientName;

        try {
            JsonObject client = new JsonObject();
            client.addProperty("clientName", clientName);
            client.addProperty("clientVersion", clientVersion);
            client.addProperty("hl", "en");
            client.addProperty("gl", "US");
            if (clientName.startsWith("ANDROID")) {
                client.addProperty("androidSdkVersion", 34);
            }

            JsonObject context = new JsonObject();
            context.add("client", client);
            if (clientName.contains("EMBEDDED")) {
                JsonObject tp = new JsonObject();
                tp.addProperty("embedUrl", "https://www.youtube.com/");
                context.add("thirdParty", tp);
            }

            JsonObject payload = new JsonObject();
            payload.add("context", context);
            payload.addProperty("videoId", videoId);

            Request req = new Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .addHeader("User-Agent", userAgent)
                    .post(RequestBody.create(payload.toString(), MediaType.parse("application/json; charset=utf-8")))
                    .build();

            try (Response response = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    res.errorMessage = "HTTP " + response.code();
                    return res;
                }
                JsonObject root = JsonParser.parseString(response.body().string()).getAsJsonObject();
                JsonObject details = root.has("videoDetails") ? root.getAsJsonObject("videoDetails") : null;
                if (details != null) {
                    res.title = details.has("title") ? details.get("title").getAsString() : "YouTube Video";
                    res.uploader = details.has("author") ? details.get("author").getAsString() : "";
                    if (details.has("lengthSeconds")) {
                        res.durationSeconds = Math.max(0, Integer.parseInt(details.get("lengthSeconds").getAsString()));
                    }
                    if (details.has("thumbnail") && details.getAsJsonObject("thumbnail").has("thumbnails")) {
                        JsonArray thumbs = details.getAsJsonObject("thumbnail").getAsJsonArray("thumbnails");
                        if (thumbs.size() > 0) {
                            res.thumbnailUrl = thumbs.get(thumbs.size() - 1).getAsJsonObject().get("url").getAsString();
                        }
                    }
                }
                JsonObject streaming = root.has("streamingData") ? root.getAsJsonObject("streamingData") : null;
                if (streaming == null) {
                    res.errorMessage = "No streamingData";
                    return res;
                }

                String bestM4aUrl = null;
                long bestM4aBytes = 0;
                int bestM4aBr = 0;

                String bestWebmAudioUrl = null;
                long bestWebmAudioBytes = 0;
                int bestWebmAudioBr = 0;

                String smallestAudioUrl = null;
                int smallestAudioBr = Integer.MAX_VALUE;

                if (streaming.has("adaptiveFormats")) {
                    JsonArray arr = streaming.getAsJsonArray("adaptiveFormats");
                    for (JsonElement el : arr) {
                        JsonObject f = el.getAsJsonObject();
                        if (!f.has("url")) continue;
                        String mime = f.has("mimeType") ? f.get("mimeType").getAsString().toLowerCase(Locale.US) : "";
                        if (!mime.startsWith("audio/")) continue;

                        String u = f.get("url").getAsString();
                        int rawBr = f.has("averageBitrate") ? f.get("averageBitrate").getAsInt()
                                : (f.has("bitrate") ? f.get("bitrate").getAsInt() : 128000);
                        int brKbps = Math.max(32, rawBr / 1000);
                        long cl = parseContentLength(f, res.durationSeconds, brKbps);
                        int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;

                        String ext = mime.contains("mp4") ? "m4a" : (mime.contains("webm") || mime.contains("opus") ? "webm" : "m4a");
                        String codecFam = "m4a".equals(ext) ? "aac" : "opus";

                        String langDisplay = "";
                        boolean isOriginal = true;
                        if (f.has("audioTrack") && f.get("audioTrack").isJsonObject()) {
                            JsonObject at = f.getAsJsonObject("audioTrack");
                            if (at.has("displayName")) langDisplay = at.get("displayName").getAsString();
                            if (at.has("audioIsDefault")) isOriginal = at.get("audioIsDefault").getAsBoolean();
                        }

                        if (brKbps < smallestAudioBr) {
                            smallestAudioBr = brKbps;
                            smallestAudioUrl = u;
                        }
                        if ("m4a".equals(ext) && (isOriginal || bestM4aUrl == null) && brKbps >= bestM4aBr) {
                            bestM4aBr = brKbps;
                            bestM4aUrl = u;
                            bestM4aBytes = cl;
                        }
                        if ("webm".equals(ext) && (isOriginal || bestWebmAudioUrl == null) && brKbps >= bestWebmAudioBr) {
                            bestWebmAudioBr = brKbps;
                            bestWebmAudioUrl = u;
                            bestWebmAudioBytes = cl;
                        }

                        MediaFormatOption ao = new MediaFormatOption();
                        ao.id = "it_a_" + ext + "_" + brKbps + "_" + itag + "_" + langDisplay.replaceAll("[^A-Za-z0-9]", "");
                        ao.kind = MediaFormatOption.MediaKind.AUDIO;
                        ao.extension = ext;
                        ao.bitrateKbps = brKbps;
                        ao.resolutionTag = brKbps + "k";
                        ao.codecFamily = codecFam;
                        ao.audioLanguage = langDisplay.isEmpty() ? null : langDisplay;
                        ao.audioTrackType = langDisplay.isEmpty() ? null : (isOriginal ? "Original" : "Dubbed");
                        ao.formatLabel = ("m4a".equals(ext) ? "MP4 Audio (M4A " + brKbps + "k)" : "WEBM / OPUS " + brKbps + "k")
                                + (langDisplay.isEmpty() ? "" : " • " + langDisplay);
                        ao.codecSummary = ("m4a".equals(ext) ? "MP4 AAC" : "WEBM OPUS")
                                + (langDisplay.isEmpty() ? "" : " • " + langDisplay);
                        ao.fileSizeBytes = cl;
                        ao.directStreamUrl = u;
                        ao.transcodeAudio = false;
                        ao.isFeaturePhone = brKbps <= 64;
                        ao.httpUserAgent = userAgent;
                        ao.ytDlpFormatExpr = itag > 0 ? String.valueOf(itag) : "bestaudio/best";
                        ao.engineSource = res.engineUsed;
                        res.audioOptions.add(ao);
                    }
                }

                String bestAudioUrl = bestM4aUrl != null ? bestM4aUrl : bestWebmAudioUrl;
                if (bestAudioUrl != null) {
                    populateAudioTranscodePresets(
                            res, res.durationSeconds,
                            bestAudioUrl,
                            smallestAudioUrl != null ? smallestAudioUrl : bestAudioUrl,
                            smallestAudioBr,
                            res.engineUsed,
                            userAgent
                    );
                }

                Map<String, MediaFormatOption> videoBuckets = new HashMap<>();
                if (streaming.has("formats")) {
                    for (JsonElement el : streaming.getAsJsonArray("formats")) {
                        JsonObject f = el.getAsJsonObject();
                        if (!f.has("url")) continue;
                        int h = f.has("height") ? f.get("height").getAsInt() : 360;
                        int fps = f.has("fps") ? f.get("fps").getAsInt() : 30;
                        int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;
                        String mime = f.has("mimeType") ? f.get("mimeType").getAsString().toLowerCase(Locale.US) : "video/mp4";
                        String ext = mime.contains("3gpp") ? "3gp" : (mime.contains("webm") ? "webm" : "mp4");
                        String codecFam = extractCodecFamily(mime, ext);
                        long cl = parseContentLength(f, res.durationSeconds, estimateVideoBitrate(h, fps));
                        String fpsKey = fps >= 48 ? "60" : "30";
                        String key = h + "_" + fpsKey + "_" + codecFam + "_sdr_" + ext;

                        MediaFormatOption opt = new MediaFormatOption();
                        opt.id = "it_p_" + key + "_" + itag;
                        opt.kind = MediaFormatOption.MediaKind.VIDEO;
                        opt.heightPx = h;
                        opt.fps = fps;
                        opt.codecFamily = codecFam;
                        opt.extension = ext;
                        opt.resolutionTag = h + (fps >= 48 ? "p60" : "p");
                        opt.formatLabel = formatVideoLabel(h, fps, false, ext, codecFam);
                        opt.codecSummary = codecFam.toUpperCase(Locale.US) + " • Direct";
                        opt.fileSizeBytes = cl;
                        opt.directStreamUrl = f.get("url").getAsString();
                        opt.httpUserAgent = userAgent;
                        opt.isFeaturePhone = "3gp".equals(ext) || h <= 240;
                        opt.ytDlpFormatExpr = itag > 0 ? String.valueOf(itag) : ("best[height<=" + h + "]/best");
                        opt.engineSource = res.engineUsed;
                        videoBuckets.put(key, opt);
                    }
                }

                if (streaming.has("adaptiveFormats")) {
                    for (JsonElement el : streaming.getAsJsonArray("adaptiveFormats")) {
                        JsonObject f = el.getAsJsonObject();
                        if (!f.has("url")) continue;
                        String mime = f.has("mimeType") ? f.get("mimeType").getAsString().toLowerCase(Locale.US) : "";
                        if (!mime.startsWith("video/")) continue;

                        int h = f.has("height") ? f.get("height").getAsInt() : 0;
                        if (h < 144) continue;
                        int fps = f.has("fps") ? f.get("fps").getAsInt() : 30;
                        int itag = f.has("itag") ? f.get("itag").getAsInt() : 0;

                        String rawExt = mime.contains("webm") ? "webm" : "mp4";
                        String codecFam = extractCodecFamily(mime, rawExt);
                        boolean isHdr = isInnertubeHdr(f, mime);

                        String pairedUrl;
                        long pairedBytes;
                        String pairedExt;
                        String pairedCodec;
                        String outExt;
                        if ("webm".equals(rawExt) || "vp9".equals(codecFam)) {
                            if (bestWebmAudioUrl != null) {
                                pairedUrl = bestWebmAudioUrl;
                                pairedBytes = bestWebmAudioBytes;
                                pairedExt = "webm";
                                pairedCodec = "opus";
                                outExt = "webm";
                            } else {
                                pairedUrl = bestM4aUrl;
                                pairedBytes = bestM4aBytes;
                                pairedExt = "m4a";
                                pairedCodec = "aac";
                                outExt = "mkv";
                            }
                        } else {
                            if (bestM4aUrl != null) {
                                pairedUrl = bestM4aUrl;
                                pairedBytes = bestM4aBytes;
                                pairedExt = "m4a";
                                pairedCodec = "aac";
                                outExt = "mp4";
                            } else {
                                pairedUrl = bestWebmAudioUrl;
                                pairedBytes = bestWebmAudioBytes;
                                pairedExt = "webm";
                                pairedCodec = "opus";
                                outExt = "mkv";
                            }
                        }

                        String fpsKey = fps >= 48 ? "60" : "30";
                        String key = h + "_" + fpsKey + "_" + codecFam + "_" + (isHdr ? "hdr" : "sdr") + "_" + outExt;
                        if (videoBuckets.containsKey(key)) continue;

                        long cl = parseContentLength(f, res.durationSeconds, estimateVideoBitrate(h, fps));
                        long combinedBytes = (cl > 0 && pairedBytes > 0) ? (cl + pairedBytes) : cl;

                        MediaFormatOption opt = new MediaFormatOption();
                        opt.id = "it_a_" + key + "_" + itag;
                        opt.kind = MediaFormatOption.MediaKind.VIDEO;
                        opt.heightPx = h;
                        opt.fps = fps;
                        opt.isHdr = isHdr;
                        opt.codecFamily = codecFam;
                        opt.extension = outExt;
                        opt.resolutionTag = h + (fps >= 48 ? "p60" : "p");
                        opt.formatLabel = formatVideoLabel(h, fps, isHdr, outExt, codecFam);
                        opt.codecSummary = codecFam.toUpperCase(Locale.US)
                                + (fps >= 48 ? " " + fps + "fps" : "")
                                + (isHdr ? " HDR" : "")
                                + " + " + pairedCodec.toUpperCase(Locale.US);
                        opt.fileSizeBytes = combinedBytes;
                        opt.directStreamUrl = f.get("url").getAsString();
                        opt.pairedAudioUrl = pairedUrl;
                        opt.pairedAudioExt = pairedExt;
                        opt.pairedAudioCodec = pairedCodec;
                        opt.httpUserAgent = userAgent;
                        opt.isFeaturePhone = h <= 240;
                        opt.ytDlpFormatExpr = itag > 0 ? (itag + "+bestaudio/best[height<=" + h + "]")
                                : ("bestvideo[height<=" + h + "]+bestaudio/best[height<=" + h + "]");
                        opt.engineSource = res.engineUsed;
                        videoBuckets.put(key, opt);
                    }
                }

                res.videoOptions.addAll(videoBuckets.values());
                Collections.sort(res.videoOptions, (a, b) -> {
                    if (a.heightPx != b.heightPx) return Integer.compare(a.heightPx, b.heightPx);
                    if (a.fps != b.fps) return Integer.compare(a.fps, b.fps);
                    return String.valueOf(a.formatLabel).compareTo(String.valueOf(b.formatLabel));
                });
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return res;
    }

    private static MediaInfoResult extractTikTokDual(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = "TikTok";
        res.engineUsed = "TikTokDirect";
        try {
            String apiUrl = "https://www.tikwm.com/api/?url=" + URLEncoder.encode(url, StandardCharsets.UTF_8.name());
            Request req = new Request.Builder()
                    .url(apiUrl)
                    .addHeader("User-Agent", OkHttpClientProvider.MOBILE_UA)
                    .get()
                    .build();
            try (Response response = OkHttpClientProvider.get().newCall(req).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonObject root = JsonParser.parseString(response.body().string()).getAsJsonObject();
                    if (root.has("data") && root.get("data").isJsonObject()) {
                        JsonObject data = root.getAsJsonObject("data");
                        res.title = data.has("title") && !data.get("title").getAsString().isEmpty()
                                ? data.get("title").getAsString() : "TikTok Video";
                        res.thumbnailUrl = data.has("cover") ? data.get("cover").getAsString() : null;
                        res.durationSeconds = data.has("duration") ? Math.max(0, data.get("duration").getAsInt()) : 0;
                        if (data.has("author") && data.get("author").isJsonObject()) {
                            JsonObject a = data.getAsJsonObject("author");
                            res.uploader = a.has("nickname") ? a.get("nickname").getAsString() : "";
                        }

                        String playUrl = data.has("play") ? data.get("play").getAsString() : null;
                        String hdUrl = data.has("hdplay") ? data.get("hdplay").getAsString() : null;
                        String musicUrl = data.has("music") ? data.get("music").getAsString() : null;

                        if (musicUrl != null && !musicUrl.isEmpty()) {
                            long musicLen = probeContentLength(musicUrl, url, OkHttpClientProvider.MOBILE_UA);
                            MediaFormatOption mp3Native = new MediaFormatOption();
                            mp3Native.id = "tt_mp3_orig";
                            mp3Native.kind = MediaFormatOption.MediaKind.AUDIO;
                            mp3Native.formatLabel = "MP3 128k";
                            mp3Native.extension = "mp3";
                            mp3Native.resolutionTag = "128k";
                            mp3Native.codecFamily = "mp3";
                            mp3Native.codecSummary = "TikTok Audio";
                            mp3Native.bitrateKbps = 128;
                            mp3Native.fileSizeBytes = musicLen > 0 ? musicLen : estimateIfDur(res.durationSeconds, 128);
                            mp3Native.directStreamUrl = musicUrl;
                            mp3Native.transcodeAudio = false;
                            mp3Native.httpReferer = url;
                            mp3Native.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                            mp3Native.ytDlpFormatExpr = "bestaudio/best";
                            mp3Native.engineSource = "TikTokDirect";
                            res.audioOptions.add(mp3Native);
                            populateAudioTranscodePresets(res, res.durationSeconds, musicUrl, musicUrl, 128, "TikTokDirect", OkHttpClientProvider.MOBILE_UA);
                        } else if (playUrl != null && !playUrl.isEmpty()) {
                            populateAudioTranscodePresets(res, res.durationSeconds, playUrl, playUrl, 128, "TikTokDirect", OkHttpClientProvider.MOBILE_UA);
                        }

                        if (playUrl != null && !playUrl.isEmpty()) {
                            long sz = data.has("size") && data.get("size").getAsLong() > 0
                                    ? data.get("size").getAsLong()
                                    : probeContentLength(playUrl, url, OkHttpClientProvider.MOBILE_UA);
                            MediaFormatOption sd = new MediaFormatOption();
                            sd.id = "tt_sd";
                            sd.kind = MediaFormatOption.MediaKind.VIDEO;
                            sd.heightPx = 540;
                            sd.fps = 30;
                            sd.codecFamily = "h264";
                            sd.extension = "mp4";
                            sd.resolutionTag = "540p";
                            sd.formatLabel = "540p No-Watermark MP4";
                            sd.codecSummary = "TikTok MP4";
                            sd.fileSizeBytes = sz > 0 ? sz : estimateIfDur(res.durationSeconds, 1100);
                            sd.directStreamUrl = playUrl;
                            sd.httpReferer = url;
                            sd.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                            sd.ytDlpFormatExpr = "best";
                            sd.engineSource = "TikTokDirect";
                            res.videoOptions.add(sd);
                        }
                        if (hdUrl != null && !hdUrl.isEmpty()) {
                            long hsz = data.has("hd_size") && data.get("hd_size").getAsLong() > 0
                                    ? data.get("hd_size").getAsLong()
                                    : probeContentLength(hdUrl, url, OkHttpClientProvider.MOBILE_UA);
                            MediaFormatOption hd = new MediaFormatOption();
                            hd.id = "tt_hd";
                            hd.kind = MediaFormatOption.MediaKind.VIDEO;
                            hd.heightPx = 1080;
                            hd.fps = 30;
                            hd.codecFamily = "h264";
                            hd.extension = "mp4";
                            hd.resolutionTag = "1080p";
                            hd.formatLabel = "1080p Full HD MP4";
                            hd.codecSummary = "TikTok HD MP4";
                            hd.fileSizeBytes = hsz > 0 ? hsz : estimateIfDur(res.durationSeconds, 2400);
                            hd.directStreamUrl = hdUrl;
                            hd.httpReferer = url;
                            hd.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                            hd.ytDlpFormatExpr = "best";
                            hd.engineSource = "TikTokDirect";
                            res.videoOptions.add(hd);
                        }
                        if (res.isSuccess()) return res;
                    }
                }
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return extractHtmlOpenGraph(url);
    }

    private static MediaInfoResult extractFacebookDirect(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = "Facebook";
        res.engineUsed = "FacebookDirect";
        try {
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", OkHttpClientProvider.DESKTOP_UA)
                    .addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .addHeader("Accept-Language", "en-US,en;q=0.9")
                    .addHeader("Sec-Fetch-Mode", "navigate")
                    .get()
                    .build();
            try (Response response = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    res.errorMessage = "HTTP " + response.code();
                    return res;
                }
                String html = response.body().string();
                Document doc = Jsoup.parse(html, response.request().url().toString());
                String title = metaContent(doc, "og:title");
                res.title = !title.isEmpty() ? title : (doc.title() != null && !doc.title().isEmpty() ? doc.title() : "Facebook Video");
                res.thumbnailUrl = metaContent(doc, "og:image");

                String hdUrl = extractEscapedMatch(FB_HD_PATTERN, html);
                String sdUrl = extractEscapedMatch(FB_SD_PATTERN, html);
                if (sdUrl.isEmpty()) sdUrl = metaContent(doc, "og:video:secure_url");
                if (sdUrl.isEmpty()) sdUrl = metaContent(doc, "og:video");

                if (!sdUrl.isEmpty()) {
                    long sdLen = probeContentLength(sdUrl, url, OkHttpClientProvider.DESKTOP_UA);
                    MediaFormatOption sd = new MediaFormatOption();
                    sd.id = "fb_sd";
                    sd.kind = MediaFormatOption.MediaKind.VIDEO;
                    sd.heightPx = 480;
                    sd.fps = 30;
                    sd.codecFamily = "h264";
                    sd.extension = "mp4";
                    sd.resolutionTag = "480p";
                    sd.formatLabel = "480p SD MP4";
                    sd.codecSummary = "Facebook Direct";
                    sd.fileSizeBytes = sdLen;
                    sd.directStreamUrl = sdUrl;
                    sd.httpReferer = url;
                    sd.httpUserAgent = OkHttpClientProvider.DESKTOP_UA;
                    sd.ytDlpFormatExpr = "best[height<=480]/best";
                    sd.engineSource = "FacebookDirect";
                    res.videoOptions.add(sd);
                }
                if (!hdUrl.isEmpty()) {
                    long hdLen = probeContentLength(hdUrl, url, OkHttpClientProvider.DESKTOP_UA);
                    MediaFormatOption hd = new MediaFormatOption();
                    hd.id = "fb_hd";
                    hd.kind = MediaFormatOption.MediaKind.VIDEO;
                    hd.heightPx = 720;
                    hd.fps = 30;
                    hd.codecFamily = "h264";
                    hd.extension = "mp4";
                    hd.resolutionTag = "720p";
                    hd.formatLabel = "720p HD MP4";
                    hd.codecSummary = "Facebook HD Direct";
                    hd.fileSizeBytes = hdLen;
                    hd.directStreamUrl = hdUrl;
                    hd.httpReferer = url;
                    hd.httpUserAgent = OkHttpClientProvider.DESKTOP_UA;
                    hd.ytDlpFormatExpr = "best";
                    hd.engineSource = "FacebookDirect";
                    res.videoOptions.add(hd);
                }
                String audioRef = !sdUrl.isEmpty() ? sdUrl : hdUrl;
                if (!audioRef.isEmpty()) {
                    populateAudioTranscodePresets(res, 0, audioRef, audioRef, 128, "FacebookDirect", OkHttpClientProvider.DESKTOP_UA);
                }
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return res;
    }

    private static MediaInfoResult extractSunoAi(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = "Suno AI";
        res.engineUsed = "SunoDirect";
        try {
            String low = url.toLowerCase(Locale.US);
            if (low.contains(".mp3") || low.contains(".mp4") || low.contains(".m4a")) {
                return extractHtmlOpenGraph(url);
            }
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", OkHttpClientProvider.DESKTOP_UA)
                    .addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build();
            try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    res.errorMessage = "HTTP " + resp.code();
                    return res;
                }
                String finalUrl = resp.request().url().toString();
                String html = resp.body().string();
                Document doc = Jsoup.parse(html, finalUrl);
                String ogTitle = metaContent(doc, "og:title");
                res.title = !ogTitle.isEmpty() ? ogTitle : (doc.title() != null ? doc.title() : "Suno AI Song");
                res.thumbnailUrl = metaContent(doc, "og:image");

                Matcher dm = SUNO_DURATION_PATTERN.matcher(html);
                if (dm.find()) {
                    try {
                        res.durationSeconds = (int) Math.round(Double.parseDouble(dm.group(1)));
                    } catch (NumberFormatException ignored) {}
                }

                String audioUrl = metaContent(doc, "og:audio:secure_url");
                if (audioUrl.isEmpty()) audioUrl = metaContent(doc, "og:audio");
                if (audioUrl.isEmpty()) {
                    Matcher am = SUNO_AUDIO_PATTERN.matcher(html);
                    if (am.find()) audioUrl = unescapeUrl(am.group(1));
                }

                String videoUrl = metaContent(doc, "og:video:secure_url");
                if (videoUrl.isEmpty()) videoUrl = metaContent(doc, "og:video");
                if (videoUrl.isEmpty()) {
                    Matcher vm = SUNO_VIDEO_PATTERN.matcher(html);
                    if (vm.find()) videoUrl = unescapeUrl(vm.group(1));
                }

                // Fallback regex scan for Suno CDN .mp3/.mp4 links
                if (audioUrl.isEmpty() || videoUrl.isEmpty()) {
                    Matcher mm = DIRECT_MEDIA_URL_PATTERN.matcher(html);
                    while (mm.find()) {
                        String u = unescapeUrl(mm.group(1));
                        String uLow = u.toLowerCase(Locale.US);
                        if (audioUrl.isEmpty() && (uLow.contains(".mp3") || uLow.contains(".m4a"))) {
                            audioUrl = u;
                        } else if (videoUrl.isEmpty() && uLow.contains(".mp4")) {
                            videoUrl = u;
                        }
                    }
                }

                if (!audioUrl.isEmpty()) {
                    long len = probeContentLength(audioUrl, finalUrl, OkHttpClientProvider.DESKTOP_UA);
                    MediaFormatOption mp3 = new MediaFormatOption();
                    mp3.id = "suno_mp3";
                    mp3.kind = MediaFormatOption.MediaKind.AUDIO;
                    mp3.formatLabel = "MP3 192k (Original)";
                    mp3.extension = "mp3";
                    mp3.resolutionTag = "192k";
                    mp3.codecFamily = "mp3";
                    mp3.codecSummary = "Suno AI Studio Audio";
                    mp3.bitrateKbps = 192;
                    mp3.fileSizeBytes = len > 0 ? len : estimateIfDur(res.durationSeconds, 192);
                    mp3.directStreamUrl = audioUrl;
                    mp3.transcodeAudio = false;
                    mp3.httpReferer = finalUrl;
                    mp3.httpUserAgent = OkHttpClientProvider.DESKTOP_UA;
                    mp3.ytDlpFormatExpr = "bestaudio/best";
                    mp3.engineSource = "SunoDirect";
                    res.audioOptions.add(mp3);
                    populateAudioTranscodePresets(res, res.durationSeconds, audioUrl, audioUrl, 192, "SunoDirect", OkHttpClientProvider.DESKTOP_UA);
                }

                if (!videoUrl.isEmpty()) {
                    long vlen = probeContentLength(videoUrl, finalUrl, OkHttpClientProvider.DESKTOP_UA);
                    MediaFormatOption vid = new MediaFormatOption();
                    vid.id = "suno_mp4";
                    vid.kind = MediaFormatOption.MediaKind.VIDEO;
                    vid.heightPx = 720;
                    vid.fps = 30;
                    vid.codecFamily = "h264";
                    vid.extension = "mp4";
                    vid.resolutionTag = "720p";
                    vid.formatLabel = "720p HD MP4";
                    vid.codecSummary = "Suno AI Music Video";
                    vid.fileSizeBytes = vlen > 0 ? vlen : estimateIfDur(res.durationSeconds, 1500);
                    vid.directStreamUrl = videoUrl;
                    vid.httpReferer = finalUrl;
                    vid.httpUserAgent = OkHttpClientProvider.DESKTOP_UA;
                    vid.ytDlpFormatExpr = "best";
                    vid.engineSource = "SunoDirect";
                    res.videoOptions.add(vid);
                    if (audioUrl.isEmpty()) {
                        populateAudioTranscodePresets(res, res.durationSeconds, videoUrl, videoUrl, 192, "SunoDirect", OkHttpClientProvider.DESKTOP_UA);
                    }
                }
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return res;
    }

    private static MediaInfoResult extractStarMaker(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = "StarMaker";
        res.engineUsed = "StarMakerDirect";
        try {
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", OkHttpClientProvider.MOBILE_UA)
                    .addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build();
            try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    res.errorMessage = "HTTP " + resp.code();
                    return res;
                }
                String finalUrl = resp.request().url().toString();
                String html = resp.body().string();
                Document doc = Jsoup.parse(html, finalUrl);
                String ogTitle = metaContent(doc, "og:title");
                res.title = !ogTitle.isEmpty() ? ogTitle : (doc.title() != null ? doc.title() : "StarMaker Recording");
                res.thumbnailUrl = metaContent(doc, "og:image");

                Set<String> audioCandidates = new LinkedHashSet<>();
                Set<String> videoCandidates = new LinkedHashSet<>();

                collectTagMedia(doc, audioCandidates, videoCandidates);

                Matcher sm = STARMAKER_MEDIA_PATTERN.matcher(html);
                while (sm.find()) {
                    String cand = unescapeUrl(sm.group(1));
                    classifyAndAddUrl(cand, audioCandidates, videoCandidates);
                }
                Matcher mm = DIRECT_MEDIA_URL_PATTERN.matcher(html);
                while (mm.find()) {
                    String cand = unescapeUrl(mm.group(1));
                    classifyAndAddUrl(cand, audioCandidates, videoCandidates);
                }

                String bestVideo = videoCandidates.isEmpty() ? null : videoCandidates.iterator().next();
                String bestAudio = audioCandidates.isEmpty() ? bestVideo : audioCandidates.iterator().next();

                if (bestAudio != null) {
                    String ext = guessExtension(bestAudio, "m4a");
                    boolean isHls = ext.equals("m3u8");
                    long len = isHls ? 0L : probeContentLength(bestAudio, finalUrl, OkHttpClientProvider.MOBILE_UA);
                    MediaFormatOption ao = new MediaFormatOption();
                    ao.id = "sm_audio_direct";
                    ao.kind = MediaFormatOption.MediaKind.AUDIO;
                    ao.extension = isHls ? "m4a" : ext;
                    ao.formatLabel = isHls ? "MP4 Audio (M4A)" : (ext.toUpperCase(Locale.US) + " (Original)");
                    ao.resolutionTag = "128k";
                    ao.codecFamily = "m4a".equals(ext) ? "aac" : ext;
                    ao.codecSummary = "StarMaker Audio";
                    ao.bitrateKbps = 128;
                    ao.fileSizeBytes = len;
                    ao.directStreamUrl = bestAudio;
                    ao.isHls = isHls;
                    ao.transcodeAudio = false;
                    ao.httpReferer = finalUrl;
                    ao.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                    ao.ytDlpFormatExpr = "bestaudio/best";
                    ao.engineSource = "StarMakerDirect";
                    res.audioOptions.add(ao);
                    if (!isHls) {
                        populateAudioTranscodePresets(res, res.durationSeconds, bestAudio, bestAudio, 128, "StarMakerDirect", OkHttpClientProvider.MOBILE_UA);
                    }
                }

                if (bestVideo != null) {
                    boolean isHls = bestVideo.toLowerCase(Locale.US).contains(".m3u8");
                    long vlen = isHls ? 0L : probeContentLength(bestVideo, finalUrl, OkHttpClientProvider.MOBILE_UA);
                    MediaFormatOption vid = new MediaFormatOption();
                    vid.id = "sm_video_direct";
                    vid.kind = MediaFormatOption.MediaKind.VIDEO;
                    vid.heightPx = 720;
                    vid.fps = 30;
                    vid.codecFamily = "h264";
                    vid.extension = "mp4";
                    vid.resolutionTag = "720p";
                    vid.formatLabel = "720p MP4";
                    vid.codecSummary = "StarMaker Video";
                    vid.fileSizeBytes = vlen;
                    vid.directStreamUrl = bestVideo;
                    vid.isHls = isHls;
                    vid.httpReferer = finalUrl;
                    vid.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                    vid.ytDlpFormatExpr = "best";
                    vid.engineSource = "StarMakerDirect";
                    res.videoOptions.add(vid);
                }
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return res;
    }

    private static MediaInfoResult extractHtmlOpenGraph(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = NewPipeExtractionEngine.detectPlatformName(url);
        res.engineUsed = "DirectWeb";
        try {
            OkHttpClient client = OkHttpClientProvider.get();
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", OkHttpClientProvider.MOBILE_UA)
                    .addHeader("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .get()
                    .build();

            try (Response response = client.newCall(req).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    res.errorMessage = "HTTP " + response.code();
                    return res;
                }
                String finalUrl = response.request().url().toString();
                String ctype = response.header("Content-Type", "");
                String lowCtype = ctype != null ? ctype.toLowerCase(Locale.US) : "";
                String lowUrl = finalUrl.toLowerCase(Locale.US);

                boolean directHls = lowCtype.contains("mpegurl") || lowUrl.contains(".m3u8");
                boolean directAudio = lowCtype.startsWith("audio/")
                        || lowUrl.matches(".*\\.(mp3|m4a|wav|ogg|aac)(?:\\?.*)?$");
                boolean directVideo = lowCtype.startsWith("video/")
                        || lowUrl.matches(".*\\.(mp4|webm|3gp|mkv)(?:\\?.*)?$");

                if (directHls || directAudio || directVideo) {
                    long cl = parseHeaderLen(response);
                    res.title = extractFilenameTitle(finalUrl);
                    String ext = guessExtension(finalUrl, directAudio ? "mp3" : "mp4");
                    if ("m3u8".equals(ext)) ext = "mp4";

                    MediaFormatOption opt = new MediaFormatOption();
                    opt.id = "direct_raw_" + ext;
                    opt.kind = directAudio ? MediaFormatOption.MediaKind.AUDIO : MediaFormatOption.MediaKind.VIDEO;
                    opt.formatLabel = directAudio ? (ext.toUpperCase(Locale.US) + " Direct Audio") : ("HD " + ext.toUpperCase(Locale.US));
                    opt.extension = ext;
                    opt.resolutionTag = directAudio ? "128k" : "HD";
                    opt.heightPx = 720;
                    opt.fps = 30;
                    opt.codecFamily = directAudio ? ext : "h264";
                    opt.codecSummary = directHls ? "HLS Stream" : "Direct Web Media";
                    opt.bitrateKbps = 128;
                    opt.fileSizeBytes = cl;
                    opt.directStreamUrl = finalUrl;
                    opt.isHls = directHls;
                    opt.httpReferer = finalUrl;
                    opt.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                    opt.engineSource = "DirectWeb";
                    if (directAudio) {
                        res.audioOptions.add(opt);
                    } else {
                        res.videoOptions.add(opt);
                        if (!directHls) {
                            populateAudioTranscodePresets(res, 0, finalUrl, finalUrl, 128, "DirectWeb", OkHttpClientProvider.MOBILE_UA);
                        }
                    }
                    return res;
                }

                String html = response.body().string();
                Document doc = Jsoup.parse(html, finalUrl);
                String ogTitle = metaContent(doc, "og:title");
                res.title = !ogTitle.isEmpty() ? ogTitle : doc.title();
                if (res.title == null || res.title.isEmpty()) res.title = "Shared Web Media";
                res.thumbnailUrl = metaContent(doc, "og:image");

                Set<String> audioCandidates = new LinkedHashSet<>();
                Set<String> videoCandidates = new LinkedHashSet<>();
                collectTagMedia(doc, audioCandidates, videoCandidates);

                Matcher mm = DIRECT_MEDIA_URL_PATTERN.matcher(html);
                while (mm.find()) {
                    String candidate = unescapeUrl(mm.group(1));
                    classifyAndAddUrl(candidate, audioCandidates, videoCandidates);
                }

                for (String aUrl : audioCandidates) {
                    String ext = guessExtension(aUrl, "mp3");
                    boolean isHls = "m3u8".equals(ext);
                    long cl = isHls ? 0L : probeContentLength(aUrl, finalUrl, OkHttpClientProvider.MOBILE_UA);
                    MediaFormatOption ao = new MediaFormatOption();
                    ao.id = "web_a_" + Math.abs(aUrl.hashCode());
                    ao.kind = MediaFormatOption.MediaKind.AUDIO;
                    ao.extension = isHls ? "m4a" : ext;
                    ao.resolutionTag = "128k";
                    ao.bitrateKbps = 128;
                    ao.codecFamily = "m4a".equals(ao.extension) ? "aac" : ao.extension;
                    ao.formatLabel = ao.extension.toUpperCase(Locale.US) + " Web Audio";
                    ao.codecSummary = isHls ? "HLS Audio" : "Direct Web Audio";
                    ao.fileSizeBytes = cl;
                    ao.directStreamUrl = aUrl;
                    ao.isHls = isHls;
                    ao.httpReferer = finalUrl;
                    ao.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                    ao.ytDlpFormatExpr = "bestaudio/best";
                    ao.engineSource = "DirectWeb";
                    res.audioOptions.add(ao);
                    if (!isHls && res.audioOptions.size() == 1) {
                        populateAudioTranscodePresets(res, 0, aUrl, aUrl, 128, "DirectWeb", OkHttpClientProvider.MOBILE_UA);
                    }
                    break;
                }

                String firstVid = videoCandidates.isEmpty() ? null : videoCandidates.iterator().next();
                if (firstVid != null) {
                    String ext = guessExtension(firstVid, "mp4");
                    boolean isHls = "m3u8".equals(ext);
                    long cl = isHls ? 0L : probeContentLength(firstVid, finalUrl, OkHttpClientProvider.MOBILE_UA);
                    MediaFormatOption opt = new MediaFormatOption();
                    opt.id = "web_v_" + Math.abs(firstVid.hashCode());
                    opt.kind = MediaFormatOption.MediaKind.VIDEO;
                    opt.heightPx = 720;
                    opt.fps = 30;
                    opt.extension = isHls ? "mp4" : ext;
                    opt.resolutionTag = "720p";
                    opt.codecFamily = "webm".equals(ext) ? "vp9" : "h264";
                    opt.formatLabel = isHls ? "720p Stream MP4" : ("720p " + opt.extension.toUpperCase(Locale.US));
                    opt.codecSummary = isHls ? "HLS Video" : "Direct Web Video";
                    opt.fileSizeBytes = cl;
                    opt.directStreamUrl = firstVid;
                    opt.isHls = isHls;
                    opt.httpReferer = finalUrl;
                    opt.httpUserAgent = OkHttpClientProvider.MOBILE_UA;
                    opt.ytDlpFormatExpr = "best";
                    opt.engineSource = "DirectWeb";
                    res.videoOptions.add(opt);

                    if (res.audioOptions.isEmpty() && !isHls) {
                        populateAudioTranscodePresets(res, 0, firstVid, firstVid, 128, "DirectWeb", OkHttpClientProvider.MOBILE_UA);
                    }
                }
            }
        } catch (Throwable t) {
            res.errorMessage = t.getMessage();
        }
        return res;
    }

    public static void populateAudioTranscodePresets(
            MediaInfoResult res,
            int durSec,
            String highSourceUrl,
            String compactSourceUrl,
            int compactBitrate,
            String engine,
            String userAgent
    ) {
        if (highSourceUrl == null || highSourceUrl.isEmpty()) return;

        int[] bitrates = {48, 64, 128, 192, 320};
        String[] labels = {"MP3 48k", "MP3 64k", "MP3 128k", "MP3 192k", "MP3 320k"};
        String[] codecs = {"MP3 • Feature Phone", "MP3 • Compact", "MP3 • Standard", "MP3 • High Quality", "MP3 • Ultra HD"};
        for (int i = 0; i < bitrates.length; i++) {
            String src = (bitrates[i] <= compactBitrate + 16 && compactSourceUrl != null)
                    ? compactSourceUrl : highSourceUrl;
            MediaFormatOption a = new MediaFormatOption();
            a.id = engine + "_mp3_" + bitrates[i];
            a.kind = MediaFormatOption.MediaKind.AUDIO;
            a.formatLabel = labels[i];
            a.extension = "mp3";
            a.resolutionTag = bitrates[i] + "k";
            a.codecFamily = "mp3";
            a.codecSummary = codecs[i];
            a.bitrateKbps = bitrates[i];
            a.fileSizeBytes = estimateIfDur(durSec, bitrates[i]);
            a.directStreamUrl = src;
            a.transcodeAudio = true;
            a.isFeaturePhone = bitrates[i] <= 64;
            a.httpUserAgent = userAgent;
            a.ytDlpFormatExpr = "bestaudio/best";
            a.engineSource = engine;
            res.audioOptions.add(a);
        }
    }

    private static void collectTagMedia(Document doc, Set<String> audioOut, Set<String> videoOut) {
        String[] ogAudios = {
                metaContent(doc, "og:audio:secure_url"),
                metaContent(doc, "og:audio:url"),
                metaContent(doc, "og:audio")
        };
        for (String a : ogAudios) {
            if (!a.isEmpty()) audioOut.add(a);
        }
        String[] ogVideos = {
                metaContent(doc, "og:video:secure_url"),
                metaContent(doc, "og:video:url"),
                metaContent(doc, "og:video"),
                metaContent(doc, "twitter:player:stream")
        };
        for (String v : ogVideos) {
            if (!v.isEmpty()) videoOut.add(v);
        }

        Elements mediaEls = doc.select("audio[src], audio source[src], video[src], video source[src], source[src]");
        for (Element el : mediaEls) {
            String src = el.absUrl("src");
            if (src.isEmpty()) src = el.attr("src");
            if (!src.startsWith("http")) continue;
            if (el.tagName().equalsIgnoreCase("audio")
                    || (el.parent() != null && el.parent().tagName().equalsIgnoreCase("audio"))) {
                audioOut.add(src);
            } else {
                classifyAndAddUrl(src, audioOut, videoOut);
            }
        }
    }

    private static void classifyAndAddUrl(String u, Set<String> audioOut, Set<String> videoOut) {
        if (u == null || !u.startsWith("http")) return;
        String low = u.toLowerCase(Locale.US);
        if (low.contains(".mp3") || low.contains(".m4a") || low.contains(".wav")
                || low.contains(".ogg") || low.contains(".aac")) {
            audioOut.add(u);
        } else if (low.contains(".mp4") || low.contains(".webm") || low.contains(".m3u8")) {
            videoOut.add(u);
        }
    }

    public static long probeContentLength(String url, String referer, String userAgent) {
        if (url == null || url.isEmpty() || url.toLowerCase(Locale.US).contains(".m3u8")) return 0L;
        try {
            Request.Builder rb = new Request.Builder()
                    .url(url)
                    .head()
                    .addHeader("User-Agent", userAgent != null ? userAgent : OkHttpClientProvider.MOBILE_UA);
            if (referer != null && !referer.isEmpty()) rb.addHeader("Referer", referer);
            try (Response r = OkHttpClientProvider.get().newCall(rb.build()).execute()) {
                long len = parseHeaderLen(r);
                if (len > 0) return len;
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    private static long parseHeaderLen(Response r) {
        String h = r.header("Content-Length");
        if (h != null) {
            try {
                long v = Long.parseLong(h.trim());
                if (v > 0) return v;
            } catch (NumberFormatException ignored) {}
        }
        return 0L;
    }

    private static long parseContentLength(JsonObject f, int durationSec, int kbps) {
        if (f.has("contentLength")) {
            try {
                long v = Long.parseLong(f.get("contentLength").getAsString());
                if (v > 0) return v;
            } catch (Throwable ignored) {}
        }
        return estimateIfDur(durationSec, kbps);
    }

    private static long estimateIfDur(int durSec, int kbps) {
        if (durSec <= 0 || kbps <= 0) return 0L;
        return NativeCoreBridge.estimateMediaBytes(durSec, kbps);
    }

    private static String extractCodecFamily(String mime, String ext) {
        if (mime.contains("av01") || mime.contains("av1")) return "av1";
        if (mime.contains("vp09") || mime.contains("vp9") || mime.contains("vp8")) return "vp9";
        if (mime.contains("avc") || mime.contains("h264")) return "h264";
        if ("3gp".equals(ext)) return "3gp";
        if ("webm".equals(ext)) return "vp9";
        return "h264";
    }

    private static boolean isInnertubeHdr(JsonObject f, String mime) {
        if (mime.contains("vp09.02") || mime.contains(".10.")) return true;
        if (f.has("colorInfo") && f.get("colorInfo").isJsonObject()) {
            String ci = f.get("colorInfo").toString().toUpperCase(Locale.US);
            return ci.contains("BT2020") || ci.contains("SMPTEST2084") || ci.contains("ARIB_STD_B67");
        }
        return false;
    }

    private static int estimateVideoBitrate(int h, int fps) {
        int base = h <= 144 ? 180 : (h <= 240 ? 350 : (h <= 360 ? 700 : (h <= 480 ? 1200 : (h <= 720 ? 2600 : (h <= 1080 ? 5200 : (h <= 1440 ? 10500 : 18000))))));
        return fps >= 48 ? (int) (base * 1.45) : base;
    }

    private static String formatVideoLabel(int height, int fps, boolean hdr, String ext, String codecFam) {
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

    private static String guessExtension(String url, String fallback) {
        if (url == null) return fallback;
        String clean = url.split("\\?")[0].toLowerCase(Locale.US);
        if (clean.endsWith(".m3u8")) return "m3u8";
        if (clean.endsWith(".mp3")) return "mp3";
        if (clean.endsWith(".m4a")) return "m4a";
        if (clean.endsWith(".wav")) return "wav";
        if (clean.endsWith(".webm")) return "webm";
        if (clean.endsWith(".ogg")) return "ogg";
        if (clean.endsWith(".aac")) return "aac";
        if (clean.endsWith(".3gp")) return "3gp";
        if (clean.endsWith(".mp4")) return "mp4";
        return fallback;
    }

    private static String extractFilenameTitle(String url) {
        try {
            String path = url.split("\\?")[0];
            int slash = path.lastIndexOf('/');
            if (slash >= 0 && slash + 1 < path.length()) {
                String seg = path.substring(slash + 1);
                int dot = seg.lastIndexOf('.');
                if (dot > 0) seg = seg.substring(0, dot);
                if (!seg.trim().isEmpty()) return seg;
            }
        } catch (Throwable ignored) {}
        return "Direct Media Stream";
    }

    private static String extractEscapedMatch(Pattern p, String text) {
        Matcher m = p.matcher(text);
        if (!m.find()) return "";
        return unescapeUrl(m.group(1));
    }

    private static String unescapeUrl(String s) {
        return s.replace("\\/", "/")
                .replace("\\u0026", "&")
                .replace("\\u0025", "%")
                .replace("&amp;", "&");
    }

    private static String metaContent(Document doc, String prop) {
        Element el = doc.selectFirst("meta[property='" + prop + "'], meta[name='" + prop + "']");
        return el != null ? el.attr("content") : "";
    }
}
