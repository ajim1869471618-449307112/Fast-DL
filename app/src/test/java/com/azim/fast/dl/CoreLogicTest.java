package com.azim.fast.dl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.engine.MediaExtractionCoordinator;
import com.azim.fast.dl.engine.NewPipeExtractionEngine;
import com.azim.fast.dl.engine.PlaylistExtractionEngine;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.azim.fast.dl.model.PlaylistInfoResult;
import com.azim.fast.dl.model.PlaylistTrackItem;
import com.azim.fast.dl.player.PlaybackEntry;
import com.azim.fast.dl.player.PlaybackQueueStore;
import org.junit.After;
import org.junit.Test;

public class CoreLogicTest {

    @After
    public void tearDown() {
        PlaybackQueueStore.clear();
    }

    @Test
    public void testPlatformDetection() {
        assertEquals("YouTube", NewPipeExtractionEngine.detectPlatformName("https://youtu.be/dQw4w9WgXcQ"));
        assertEquals("TikTok", NewPipeExtractionEngine.detectPlatformName("https://vm.tiktok.com/ZM12345/"));
        assertEquals("Facebook", NewPipeExtractionEngine.detectPlatformName("https://fb.watch/abc123/"));
        assertEquals("Instagram", NewPipeExtractionEngine.detectPlatformName("https://www.instagram.com/reel/xyz/"));
        assertEquals("X / Twitter", NewPipeExtractionEngine.detectPlatformName("https://x.com/user/status/123"));
        assertEquals("SoundCloud", NewPipeExtractionEngine.detectPlatformName("https://soundcloud.com/artist/track"));
    }

    @Test
    public void testExtendedAndNewPublicPlatforms() {
        assertEquals("YouTube", NewPipeExtractionEngine.detectPlatformName("https://music.youtube.com/watch?v=abc123"));
        assertEquals("Facebook", NewPipeExtractionEngine.detectPlatformName("https://m.facebook.com/reel/99999"));
        assertEquals("TikTok", NewPipeExtractionEngine.detectPlatformName("https://vt.tiktok.com/ZS999/"));
        assertEquals("Vimeo", NewPipeExtractionEngine.detectPlatformName("https://vimeo.com/123456"));
        assertEquals("Suno AI", NewPipeExtractionEngine.detectPlatformName("https://suno.com/song/1234-5678"));
        assertEquals("Suno AI", NewPipeExtractionEngine.detectPlatformName("https://app.suno.ai/song/abcd"));
        assertEquals("StarMaker", NewPipeExtractionEngine.detectPlatformName("https://m.starmakerstudios.com/d/playrecording?app=sm"));
        assertEquals("Reddit", NewPipeExtractionEngine.detectPlatformName("https://www.reddit.com/r/videos/comments/abc/"));
        assertEquals("Pinterest", NewPipeExtractionEngine.detectPlatformName("https://pin.it/3xyz123"));
        assertEquals("Web Media", NewPipeExtractionEngine.detectPlatformName("https://example.com/media/clip.mp4"));
    }

    @Test
    public void testFormattingHelpersAndUnknownDurationBehavior() {
        MediaFormatOption opt = new MediaFormatOption();
        opt.fileSizeBytes = 512 * 1024;
        assertEquals("512 KB", opt.getFormattedSize());
        opt.fileSizeBytes = 15 * 1024 * 1024;
        assertEquals("15.0 MB", opt.getFormattedSize());

        // Real unknown size must render "~", never a fake 180s estimate
        opt.fileSizeBytes = 0;
        assertEquals("~", opt.getFormattedSize());

        MediaFormatOption zeroDurPreset = PlaylistInfoResult.buildPresetOption(PlaylistInfoResult.PRESET_MP3_320, 0);
        assertEquals(0L, zeroDurPreset.fileSizeBytes);
        assertEquals("~", zeroDurPreset.getFormattedSize());

        DownloadTaskItem item = new DownloadTaskItem();
        item.downloadedBytes = 5 * 1024 * 1024;
        item.totalBytes = 20 * 1024 * 1024;
        item.speedBytesPerSec = 2 * 1024 * 1024;
        assertEquals("5.0 MB / 20.0 MB", item.getFormattedProgressMb());
        assertEquals("2.0 MB/s", item.getFormattedSpeed());
        assertTrue(item.getFormattedSpeed().endsWith("MB/s"));
    }

    @Test
    public void testLargeMultiHourMedia64BitSizes() {
        MediaFormatOption opt = new MediaFormatOption();
        opt.fileSizeBytes = 2L * 1024L * 1024L * 1024L + 512L * 1024L * 1024L;
        assertEquals("2.50 GB", opt.getFormattedSize());

        DownloadTaskItem multiHour = new DownloadTaskItem();
        multiHour.downloadedBytes = 1536L * 1024L * 1024L;
        multiHour.totalBytes = 4L * 1024L * 1024L * 1024L;
        assertEquals("1.50 GB / 4.00 GB", multiHour.getFormattedProgressMb());

        multiHour.speedBytesPerSec = 512L * 1024L;
        assertEquals("512 KB/s", multiHour.getFormattedSpeed());
    }

    @Test
    public void testAudioGroupOrderAndFormatLadder() {
        assertTrue(MediaExtractionCoordinator.audioGroupRank("m4a") < MediaExtractionCoordinator.audioGroupRank("mp3"));
        assertTrue(MediaExtractionCoordinator.audioGroupRank("mp3") < MediaExtractionCoordinator.audioGroupRank("webm"));
        assertEquals(MediaExtractionCoordinator.audioGroupRank("webm"), MediaExtractionCoordinator.audioGroupRank("opus"));
        assertTrue(MediaExtractionCoordinator.audioGroupRank("opus") < MediaExtractionCoordinator.audioGroupRank("wav"));

        MediaInfoResult res = new MediaInfoResult();
        res.sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        res.durationSeconds = 200;
        MediaFormatOption baseAudio = new MediaFormatOption();
        baseAudio.id = "raw_m4a";
        baseAudio.kind = MediaFormatOption.MediaKind.AUDIO;
        baseAudio.extension = "m4a";
        baseAudio.codecFamily = "aac";
        baseAudio.bitrateKbps = 128;
        baseAudio.fileSizeBytes = 3200_000L;
        baseAudio.directStreamUrl = "https://cdn.example.com/audio.m4a";
        baseAudio.formatLabel = "MP4 Audio (M4A 128k)";
        res.audioOptions.add(baseAudio);

        MediaExtractionCoordinator.ensureCompleteFormatLadder(res);
        assertTrue(res.audioOptions.size() >= 6);
        assertEquals("m4a", res.audioOptions.get(0).extension);
        boolean hasMp3320 = false;
        boolean hasWav = false;
        for (MediaFormatOption o : res.audioOptions) {
            if ("mp3".equals(o.extension) && o.bitrateKbps == 320) hasMp3320 = true;
            if ("wav".equals(o.extension)) hasWav = true;
        }
        assertTrue(hasMp3320);
        assertTrue(hasWav);
    }

    @Test
    public void testPlaylistUrlDetectionAndBatchCalculations() {
        assertTrue(PlaylistExtractionEngine.isPurePlaylistUrl(
                "https://www.youtube.com/playlist?list=PL1234567890ABCDEF"));
        assertFalse(PlaylistExtractionEngine.isPurePlaylistUrl(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890ABCDEF"));
        assertTrue(PlaylistExtractionEngine.hasEmbeddedPlaylist(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890ABCDEF"));
        assertEquals("PL1234567890ABCDEF", PlaylistExtractionEngine.extractPlaylistId(
                "https://youtube.com/watch?v=dQw4w9WgXcQ&list=PL1234567890ABCDEF"));

        PlaylistInfoResult pl = new PlaylistInfoResult();
        pl.playlistId = "PL1234567890ABCDEF";
        pl.sourceUrl = "https://www.youtube.com/playlist?list=PL1234567890ABCDEF";
        PlaylistTrackItem t1 = new PlaylistTrackItem();
        t1.videoId = "vid1";
        t1.url = "https://www.youtube.com/watch?v=vid1";
        t1.durationSeconds = 100;
        t1.selected = true;

        PlaylistTrackItem t2 = new PlaylistTrackItem();
        t2.videoId = "vid2";
        t2.url = "https://www.youtube.com/watch?v=vid2";
        t2.durationSeconds = 200;
        t2.selected = true;

        pl.tracks.add(t1);
        pl.tracks.add(t2);
        pl.applyPresetToAll(PlaylistInfoResult.PRESET_MP3_320, false);

        // 320 kbps = 40,000 bytes/sec => (100 + 200) * 40,000 = 12,000,000 bytes
        assertEquals(2, pl.countSelected());
        assertEquals(12_000_000L, pl.computeSelectedTotalBytes());

        // Per-item custom quality override + deselection updates live total MB cleanly
        t2.selected = false;
        assertEquals(1, pl.countSelected());
        assertEquals(4_000_000L, pl.computeSelectedTotalBytes());

        t1.chosenFormat = PlaylistInfoResult.buildPresetOption(PlaylistInfoResult.PRESET_M4A_AUDIO, 100);
        // 128 kbps = 16,000 bytes/sec => 100 * 16,000 = 1,600,000 bytes
        assertEquals(1_600_000L, pl.computeSelectedTotalBytes());
    }

    @Test
    public void testPlaybackQueueStoreAndPreviewSelection() {
        MediaInfoResult single = new MediaInfoResult();
        single.sourceUrl = "https://suno.com/song/xyz";
        single.title = "Suno Hit";
        MediaFormatOption audio = new MediaFormatOption();
        audio.kind = MediaFormatOption.MediaKind.AUDIO;
        audio.directStreamUrl = "https://cdn1.suno.ai/xyz.mp3";
        single.audioOptions.add(audio);

        assertNotNull(single.resolveBestPreviewOption());
        PlaybackQueueStore.setSingleTrack(single);
        assertEquals(1, PlaybackQueueStore.size());
        assertFalse(PlaybackQueueStore.isPlaylist());
        assertTrue(PlaybackQueueStore.matchesSessionKey("https://suno.com/song/xyz"));
        PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
        assertNotNull(entry);
        assertTrue(entry.isAudioOnly);

        PlaybackQueueStore.clear();
        assertNull(PlaybackQueueStore.getCurrentEntry());
    }

    @Test
    public void testChangelogBulletFormatter() {
        String formatted = GitHubUpdateChecker.formatChangelogBullets(
                "### Highlights\n- YouTube Playlist Batch Downloader\n* Media3 Background Mini-Player\n• Suno AI & StarMaker support"
        );
        assertTrue(formatted.contains("Highlights"));
        assertTrue(formatted.contains("• YouTube Playlist Batch Downloader"));
        assertTrue(formatted.contains("• Media3 Background Mini-Player"));
        assertTrue(formatted.contains("• Suno AI & StarMaker support"));
    }
}
