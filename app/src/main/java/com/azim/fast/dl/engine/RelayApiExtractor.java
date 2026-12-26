package com.azim.fast.dl.engine;

import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class RelayApiExtractor {

    private static final Pattern YT_ID = Pattern.compile("(?:v=|youtu\\.be/|shorts/)([A-Za-z0-9_-]{11})");

    private RelayApiExtractor() {}

    public static MediaInfoResult extract(String url) {
        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = url;
        res.platformName = NewPipeExtractionEngine.detectPlatformName(url);
        res.engineUsed = "RelayFallback";

        // Try Piped JSON API for YouTube links first
        Matcher m = YT_ID.matcher(url);
        if (m.find()) {
            String pipedBase = NativeCoreBridge.getBackupRelayUrl();
            if (!pipedBase.isEmpty()) {
                try {
                    Request req = new Request.Builder()
                            .url(pipedBase + "/streams/" + m.group(1))
                            .addHeader("User-Agent", OkHttpClientProvider.MOBILE_UA)
                            .get()
                            .build();
                    try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                        if (resp.isSuccessful() && resp.body() != null) {
                            JsonObject obj = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                            res.title = obj.has("title") ? obj.get("title").getAsString() : "YouTube Media";
                            res.uploader = obj.has("uploader") ? obj.get("uploader").getAsString() : "";
                            res.thumbnailUrl = obj.has("thumbnailUrl") ? obj.get("thumbnailUrl").getAsString() : null;
                            res.durationSeconds = obj.has("duration") ? Math.max(0, obj.get("duration").getAsInt()) : 0;

                            String bestAudio = null;
                            long bestAudioBytes = 0L;
                            if (obj.has("audioStreams")) {
                                JsonArray arr = obj.getAsJsonArray("audioStreams");
                                for (int i = 0; i < arr.size(); i++) {
                                    JsonObject a = arr.get(i).getAsJsonObject();
                                    String aUrl = a.has("url") ? a.get("url").getAsString() : "";
                                    if (aUrl.isEmpty()) continue;
                                    String mime = a.has("mimeType") ? a.get("mimeType").getAsString().toLowerCase(Locale.US) : "";
                                    String ext = mime.contains("webm") || mime.contains("opus") ? "webm" : "m4a";
                                    int br = a.has("bitrate") ? Math.max(32, a.get("bitrate").getAsInt() / 1000) : 128;
                                    long cl = a.has("contentLength") && a.get("contentLength").getAsLong() > 0
                                            ? a.get("contentLength").getAsLong()
                                            : (res.durationSeconds > 0 ? NativeCoreBridge.estimateMediaBytes(res.durationSeconds, br) : 0L);

                                    if (bestAudio == null || "m4a".equals(ext)) {
                                        bestAudio = aUrl;
                                        bestAudioBytes = cl;
                                    }

                                    MediaFormatOption ao = new MediaFormatOption();
                                    ao.id = "relay_a_" + i;
                                    ao.kind = MediaFormatOption.MediaKind.AUDIO;
                                    ao.extension = ext;
                                    ao.bitrateKbps = br;
                                    ao.resolutionTag = br + "k";
                                    ao.codecFamily = "m4a".equals(ext) ? "aac" : "opus";
                                    ao.formatLabel = "m4a".equals(ext) ? ("MP4 Audio (M4A " + br + "k)") : ("WEBM / OPUS " + br + "k");
                                    ao.codecSummary = "m4a".equals(ext) ? "MP4 AAC" : "WEBM OPUS";
                                    ao.fileSizeBytes = cl;
                                    ao.directStreamUrl = aUrl;
                                    ao.transcodeAudio = false;
                                    ao.engineSource = "RelayFallback";
                                    res.audioOptions.add(ao);
                                }
                            }
                            DirectPlatformExtractor.populateAudioTranscodePresets(
                                    res, res.durationSeconds, bestAudio, bestAudio, 128, "RelayFallback", OkHttpClientProvider.MOBILE_UA);

                            if (obj.has("videoStreams")) {
                                JsonArray vArr = obj.getAsJsonArray("videoStreams");
                                for (int i = 0; i < vArr.size(); i++) {
                                    JsonObject v = vArr.get(i).getAsJsonObject();
                                    boolean videoOnly = v.has("videoOnly") && v.get("videoOnly").getAsBoolean();
                                    String vUrl = v.has("url") ? v.get("url").getAsString() : "";
                                    String quality = v.has("quality") ? v.get("quality").getAsString() : "360p";
                                    if (vUrl.isEmpty()) continue;
                                    int h = 360;
                                    try { h = Integer.parseInt(quality.replaceAll("[^0-9]", "")); } catch (Exception ignored) {}
                                    int fps = v.has("fps") ? v.get("fps").getAsInt() : 30;
                                    String mime = v.has("mimeType") ? v.get("mimeType").getAsString().toLowerCase(Locale.US) : "";
                                    String ext = mime.contains("webm") ? "webm" : "mp4";
                                    long sz = res.durationSeconds > 0
                                            ? NativeCoreBridge.estimateMediaBytes(res.durationSeconds, h >= 720 ? 2500 : 800) + (videoOnly ? bestAudioBytes : 0L)
                                            : 0L;

                                    MediaFormatOption opt = new MediaFormatOption();
                                    opt.id = "relay_v_" + i;
                                    opt.kind = MediaFormatOption.MediaKind.VIDEO;
                                    opt.heightPx = h;
                                    opt.fps = fps;
                                    opt.extension = videoOnly && "webm".equals(ext) ? "mkv" : ext;
                                    opt.codecFamily = "webm".equals(ext) ? "vp9" : "h264";
                                    opt.resolutionTag = h + (fps >= 48 ? "p60" : "p");
                                    opt.formatLabel = h + (fps >= 48 ? "p60 " : "p ") + opt.extension.toUpperCase(Locale.US);
                                    opt.codecSummary = opt.codecFamily.toUpperCase(Locale.US) + (videoOnly ? " + Audio" : " Direct");
                                    opt.fileSizeBytes = sz;
                                    opt.directStreamUrl = vUrl;
                                    opt.pairedAudioUrl = videoOnly ? bestAudio : null;
                                    opt.ytDlpFormatExpr = "best[height<=" + h + "]/best";
                                    opt.engineSource = "RelayFallback";
                                    res.videoOptions.add(opt);
                                }
                            }
                            if (res.isSuccess()) return res;
                        }
                    }
                } catch (Throwable ignored) {}
            }
        }

        // Try Cobalt relay endpoint for general URLs
        String cobaltUrl = NativeCoreBridge.getFallbackRelayUrl();
        if (!cobaltUrl.isEmpty()) {
            try {
                JsonObject body = new JsonObject();
                body.addProperty("url", url);
                Request req = new Request.Builder()
                        .url(cobaltUrl)
                        .addHeader("Accept", "application/json")
                        .addHeader("User-Agent", OkHttpClientProvider.MOBILE_UA)
                        .post(RequestBody.create(body.toString(), MediaType.parse("application/json")))
                        .build();
                try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                    if (resp.isSuccessful() && resp.body() != null) {
                        JsonObject obj = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                        String dlUrl = obj.has("url") ? obj.get("url").getAsString() : "";
                        if (!dlUrl.isEmpty()) {
                            res.title = obj.has("filename") ? obj.get("filename").getAsString() : "Downloaded Media";
                            long cl = DirectPlatformExtractor.probeContentLength(dlUrl, url, OkHttpClientProvider.MOBILE_UA);
                            MediaFormatOption opt = new MediaFormatOption();
                            opt.id = "cobalt_mp4";
                            opt.kind = MediaFormatOption.MediaKind.VIDEO;
                            opt.heightPx = 720;
                            opt.fps = 30;
                            opt.codecFamily = "h264";
                            opt.extension = "mp4";
                            opt.resolutionTag = "720p";
                            opt.formatLabel = "720p HD MP4";
                            opt.codecSummary = "Direct Video";
                            opt.fileSizeBytes = cl;
                            opt.directStreamUrl = dlUrl;
                            opt.engineSource = "RelayFallback";
                            res.videoOptions.add(opt);
                            DirectPlatformExtractor.populateAudioTranscodePresets(res, 0, dlUrl, dlUrl, 128, "RelayFallback", OkHttpClientProvider.MOBILE_UA);
                            return res;
                        }
                    }
                }
            } catch (Throwable t) {
                res.errorMessage = t.getMessage();
            }
        }
        return res;
    }
}
