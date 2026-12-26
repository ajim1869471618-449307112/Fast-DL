package com.azim.fast.dl.engine;

import android.net.Uri;
import com.azim.fast.dl.model.PlaylistInfoResult;
import com.azim.fast.dl.model.PlaylistTrackItem;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.ListExtractor;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.playlist.PlaylistInfo;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

public final class PlaylistExtractionEngine {

    private static final int MAX_PLAYLIST_TRACKS = 1000;
    private static final Pattern LIST_PARAM_PATTERN =
            Pattern.compile("[?&]list=([A-Za-z0-9_-]{8,})");
    private static final Pattern VIDEO_ID_PATTERN =
            Pattern.compile("(?:[?&]v=|youtu\\.be/|shorts/|embed/)([A-Za-z0-9_-]{11})");

    private PlaylistExtractionEngine() {}

    public static boolean isYouTubeUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("youtube.com") || lower.contains("youtu.be");
    }

    public static String extractPlaylistId(String url) {
        if (url == null || url.trim().isEmpty()) return "";
        try {
            Uri uri = Uri.parse(url);
            String list = uri.getQueryParameter("list");
            if (list != null && list.length() >= 8) {
                return list.trim();
            }
        } catch (Throwable ignored) {}
        Matcher m = LIST_PARAM_PATTERN.matcher(url);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    public static boolean isPurePlaylistUrl(String url) {
        if (!isYouTubeUrl(url)) return false;
        String listId = extractPlaylistId(url);
        if (listId.isEmpty()) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("/playlist?") || lower.contains("/playlist/")
                || !VIDEO_ID_PATTERN.matcher(url).find();
    }

    public static boolean hasEmbeddedPlaylist(String url) {
        if (!isYouTubeUrl(url)) return false;
        String listId = extractPlaylistId(url);
        return !listId.isEmpty() && !isPurePlaylistUrl(url);
    }

    public static String buildCanonicalPlaylistUrl(String urlOrListId) {
        String id = extractPlaylistId(urlOrListId);
        if (id.isEmpty() && urlOrListId != null && urlOrListId.matches("[A-Za-z0-9_-]{8,}")) {
            id = urlOrListId;
        }
        if (!id.isEmpty()) {
            return "https://www.youtube.com/playlist?list=" + id;
        }
        return urlOrListId;
    }

    public static String extractVideoId(String url) {
        if (url == null) return "";
        Matcher m = VIDEO_ID_PATTERN.matcher(url);
        return m.find() ? m.group(1) : "";
    }

    public static PlaylistInfoResult extractPlaylist(String rawUrl) {
        PlaylistInfoResult result = new PlaylistInfoResult();
        String listId = extractPlaylistId(rawUrl);
        String canonicalUrl = buildCanonicalPlaylistUrl(rawUrl);
        result.sourceUrl = canonicalUrl;
        result.playlistId = listId;

        if (!isYouTubeUrl(rawUrl) || listId.isEmpty()) {
            result.errorMessage = "Invalid YouTube playlist URL";
            return result;
        }

        try {
            NewPipeExtractionEngine.ensureInit();
            PlaylistInfo info = PlaylistInfo.getInfo(canonicalUrl);
            result.title = info.getName() != null && !info.getName().isEmpty()
                    ? info.getName()
                    : "YouTube Playlist";
            result.uploader = info.getUploaderName();
            result.thumbnailUrl = pickBestThumb(info.getThumbnails());
            result.totalCount = info.getStreamCount();

            Set<String> seenIds = new HashSet<>();
            appendItems(result.tracks, seenIds, info.getRelatedItems());

            Page nextPage = info.getNextPage();
            String pageUrl = info.getUrl() != null ? info.getUrl() : canonicalUrl;
            int guardPages = 0;
            while (Page.isValid(nextPage) && result.tracks.size() < MAX_PLAYLIST_TRACKS && guardPages < 25) {
                guardPages++;
                ListExtractor.InfoItemsPage<StreamInfoItem> more =
                        PlaylistInfo.getMoreItems(ServiceList.YouTube, pageUrl, nextPage);
                if (more == null || more.getItems() == null || more.getItems().isEmpty()) {
                    break;
                }
                appendItems(result.tracks, seenIds, more.getItems());
                nextPage = more.hasNextPage() ? more.getNextPage() : null;
            }

            if (result.thumbnailUrl == null || result.thumbnailUrl.isEmpty()) {
                for (PlaylistTrackItem t : result.tracks) {
                    if (t.thumbnailUrl != null && !t.thumbnailUrl.isEmpty()) {
                        result.thumbnailUrl = t.thumbnailUrl;
                        break;
                    }
                }
            }
            if (result.totalCount <= 0) {
                result.totalCount = result.tracks.size();
            }
            result.applyPresetToAll(PlaylistInfoResult.PRESET_M4A_AUDIO, false);
            if (!result.tracks.isEmpty()) {
                return result;
            }
        } catch (Throwable ignored) {}

        // Fallback extraction via yt-dlp flat-playlist when NewPipe hits Mix/regional quirk
        try {
            if (YoutubeDlEngine.isInitialized()) {
                PlaylistInfoResult fallback = extractViaYtDlp(canonicalUrl, listId);
                if (fallback != null && fallback.isSuccess()) {
                    return fallback;
                }
            }
        } catch (Throwable ignored) {}

        result.errorMessage = "Could not load playlist items";
        return result;
    }

    private static void appendItems(
            List<PlaylistTrackItem> out,
            Set<String> seenIds,
            List<StreamInfoItem> items
    ) {
        if (items == null) return;
        for (StreamInfoItem s : items) {
            if (s == null || s.getUrl() == null || s.getUrl().isEmpty()) continue;
            if (out.size() >= MAX_PLAYLIST_TRACKS) break;
            String vid = extractVideoId(s.getUrl());
            String dedupKey = vid.isEmpty() ? s.getUrl() : vid;
            if (!seenIds.add(dedupKey)) continue;

            PlaylistTrackItem track = new PlaylistTrackItem();
            track.index = out.size() + 1;
            track.videoId = vid;
            track.url = s.getUrl();
            track.title = s.getName() != null && !s.getName().isEmpty()
                    ? s.getName()
                    : "Track " + track.index;
            track.uploader = s.getUploaderName();
            track.thumbnailUrl = pickBestThumb(s.getThumbnails());
            if ((track.thumbnailUrl == null || track.thumbnailUrl.isEmpty()) && !vid.isEmpty()) {
                track.thumbnailUrl = "https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg";
            }
            track.durationSeconds = (int) Math.max(0L, s.getDuration());
            track.selected = true;
            out.add(track);
        }
    }

    private static PlaylistInfoResult extractViaYtDlp(String canonicalUrl, String listId) throws Exception {
        YoutubeDLRequest req = new YoutubeDLRequest(canonicalUrl);
        req.addOption("--flat-playlist");
        req.addOption("--dump-single-json");
        req.addOption("--no-warnings");
        YoutubeDLResponse resp = YoutubeDL.getInstance().execute(req, null, null);
        String out = resp != null ? resp.getOut() : null;
        if (out == null || out.trim().isEmpty()) return null;

        JSONObject root = new JSONObject(out);
        PlaylistInfoResult res = new PlaylistInfoResult();
        res.sourceUrl = canonicalUrl;
        res.playlistId = listId;
        res.title = root.optString("title", "YouTube Playlist");
        res.uploader = root.optString("uploader", "");

        JSONArray entries = root.optJSONArray("entries");
        if (entries == null) return res;

        Set<String> seen = new HashSet<>();
        for (int i = 0; i < entries.length() && res.tracks.size() < MAX_PLAYLIST_TRACKS; i++) {
            JSONObject e = entries.optJSONObject(i);
            if (e == null) continue;
            String id = e.optString("id", "");
            String url = e.optString("url", e.optString("webpage_url", ""));
            if (url.isEmpty() && !id.isEmpty()) {
                url = "https://www.youtube.com/watch?v=" + id;
            } else if (!url.startsWith("http") && !id.isEmpty()) {
                url = "https://www.youtube.com/watch?v=" + id;
            }
            if (url.isEmpty()) continue;
            String dedup = id.isEmpty() ? url : id;
            if (!seen.add(dedup)) continue;

            PlaylistTrackItem item = new PlaylistTrackItem();
            item.index = res.tracks.size() + 1;
            item.videoId = id;
            item.url = url;
            item.title = e.optString("title", "Track " + item.index);
            if ("[Deleted video]".equalsIgnoreCase(item.title) || "[Private video]".equalsIgnoreCase(item.title)) {
                continue;
            }
            item.uploader = e.optString("uploader", res.uploader);
            item.durationSeconds = (int) Math.max(0, Math.round(e.optDouble("duration", 0)));
            item.thumbnailUrl = !id.isEmpty() ? ("https://i.ytimg.com/vi/" + id + "/hqdefault.jpg") : "";
            item.selected = true;
            res.tracks.add(item);
        }
        res.totalCount = res.tracks.size();
        if (!res.tracks.isEmpty()) {
            res.thumbnailUrl = res.tracks.get(0).thumbnailUrl;
            res.applyPresetToAll(PlaylistInfoResult.PRESET_M4A_AUDIO, false);
        }
        return res;
    }

    private static String pickBestThumb(List<Image> thumbs) {
        if (thumbs == null || thumbs.isEmpty()) return "";
        String best = "";
        int bestHeight = -1;
        for (Image img : thumbs) {
            if (img == null || img.getUrl() == null) continue;
            if (img.getHeight() >= bestHeight) {
                bestHeight = img.getHeight();
                best = img.getUrl();
            }
        }
        return best;
    }
}
