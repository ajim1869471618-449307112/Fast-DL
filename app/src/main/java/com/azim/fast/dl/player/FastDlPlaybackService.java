package com.azim.fast.dl.player;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.session.CommandButton;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;
import com.azim.fast.dl.R;
import com.azim.fast.dl.engine.MediaExtractionCoordinator;
import com.azim.fast.dl.model.MediaInfoResult;
import com.azim.fast.dl.n2j.FiveRelayActivity;
import com.azim.fast.dl.w5q.core.AppExecutors;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.OkHttpClient;

@OptIn(markerClass = UnstableApi.class)
public class FastDlPlaybackService extends MediaSessionService {

    public static final String CHANNEL_PLAYBACK = "fastdl_playback";
    public static final String ACTION_PREPARE_AND_PLAY = "com.azim.fast.dl.player.PREPARE_AND_PLAY";
    public static final String ACTION_CLOSE_PLAYER = "com.azim.fast.dl.player.CLOSE_PLAYER";
    public static final String EXTRA_SEEK_POSITION_MS = "extra_seek_ms";

    private static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";

    private ExoPlayer exoPlayer;
    private ForwardingPlayer sessionPlayer;
    private MediaSession mediaSession;
    private OkHttpClient httpClient;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger loadGeneration = new AtomicInteger(0);
    private boolean retriedAfterError = false;
    private String lastPreparedId = "";

    public static void startAndPlayQueue(Context context) {
        if (context == null) return;
        Intent i = new Intent(context.getApplicationContext(), FastDlPlaybackService.class);
        i.setAction(ACTION_PREPARE_AND_PLAY);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.getApplicationContext().startForegroundService(i);
            } else {
                context.getApplicationContext().startService(i);
            }
        } catch (Throwable ignored) {
            try {
                context.getApplicationContext().startService(i);
            } catch (Throwable ignored2) {}
        }
    }

    public static void stopAndClose(Context context) {
        PlaybackQueueStore.clear();
        if (context == null) return;
        Intent i = new Intent(context.getApplicationContext(), FastDlPlaybackService.class);
        i.setAction(ACTION_CLOSE_PLAYER);
        try {
            context.getApplicationContext().startService(i);
        } catch (Throwable ignored) {
            context.getApplicationContext().stopService(new Intent(context.getApplicationContext(), FastDlPlaybackService.class));
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();

        httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build();

        DefaultMediaNotificationProvider notificationProvider =
                new DefaultMediaNotificationProvider.Builder(this)
                        .setChannelId(CHANNEL_PLAYBACK)
                        .setChannelName(R.string.notif_channel_playback)
                        .setNotificationId(8810)
                        .build();
        notificationProvider.setSmallIcon(R.drawable.ic_fastdl_notif);
        setMediaNotificationProvider(notificationProvider);

        // handleAudioFocus = false: never let an active voice/screen recorder silently suppress manual play or headphone clicks
        AudioAttributes audioAttrs = new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build();

        exoPlayer = new ExoPlayer.Builder(this)
                .setSeekBackIncrementMs(10_000L)
                .setSeekForwardIncrementMs(10_000L)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .setHandleAudioBecomingNoisy(true)
                .setAudioAttributes(audioAttrs, false)
                .build();

        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_READY) {
                    retriedAfterError = false;
                } else if (playbackState == Player.STATE_ENDED) {
                    if (PlaybackQueueStore.hasNext()) {
                        PlaybackQueueStore.moveNext();
                        loadAndPlayCurrentEntry(0L);
                    }
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                // Auto-refresh expired CDN URL on HTTP 403/410 seamlessly once per track
                PlaybackEntry current = PlaybackQueueStore.getCurrentEntry();
                if (!retriedAfterError && current != null && current.sourceUrl != null && !current.sourceUrl.isEmpty()) {
                    retriedAfterError = true;
                    long resumePos = Math.max(0L, exoPlayer.getCurrentPosition());
                    current.directVideoUrl = null;
                    current.directAudioUrl = null;
                    loadAndPlayCurrentEntry(resumePos);
                }
            }
        });

        sessionPlayer = new FastDlForwardingPlayer(exoPlayer);

        ImmutableList<CommandButton> buttonPrefs = buildSessionButtons();
        PendingIntent sessionIntent = buildOpenPopupPendingIntent();

        mediaSession = new MediaSession.Builder(this, sessionPlayer)
                .setId("fastdl_bg_player")
                .setSessionActivity(sessionIntent)
                .setMediaButtonPreferences(buttonPrefs)
                .setCallback(new FastDlSessionCallback(buttonPrefs))
                .build();
        addSession(mediaSession);
    }

    private PendingIntent buildOpenPopupPendingIntent() {
        Intent i = new Intent(this, FiveRelayActivity.class);
        i.putExtra(FiveRelayActivity.EXTRA_OPEN_MINI_PLAYER, true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                this,
                8811,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    private ImmutableList<CommandButton> buildSessionButtons() {
        CommandButton prevBtn = new CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_PREVIOUS)
                .setDisplayName(getString(R.string.mini_player_prev))
                .setSlots(CommandButton.SLOT_BACK)
                .build();

        CommandButton back10Btn = new CommandButton.Builder(CommandButton.ICON_SKIP_BACK_10)
                .setPlayerCommand(Player.COMMAND_SEEK_BACK)
                .setCustomIconResId(R.drawable.ic_replay_10)
                .setDisplayName(getString(R.string.mini_player_rewind_10))
                .setSlots(CommandButton.SLOT_BACK_SECONDARY)
                .build();

        CommandButton fwd10Btn = new CommandButton.Builder(CommandButton.ICON_SKIP_FORWARD_10)
                .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                .setCustomIconResId(R.drawable.ic_forward_10)
                .setDisplayName(getString(R.string.mini_player_forward_10))
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY)
                .build();

        CommandButton nextBtn = new CommandButton.Builder(CommandButton.ICON_NEXT)
                .setPlayerCommand(Player.COMMAND_SEEK_TO_NEXT)
                .setDisplayName(getString(R.string.mini_player_next))
                .setSlots(CommandButton.SLOT_FORWARD)
                .build();

        CommandButton closeBtn = new CommandButton.Builder(CommandButton.ICON_STOP)
                .setSessionCommand(new SessionCommand(ACTION_CLOSE_PLAYER, Bundle.EMPTY))
                .setCustomIconResId(R.drawable.ic_close)
                .setDisplayName(getString(R.string.mini_player_close))
                .setSlots(CommandButton.SLOT_OVERFLOW)
                .build();

        return ImmutableList.of(prevBtn, back10Btn, fwd10Btn, nextBtn, closeBtn);
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_CLOSE_PLAYER.equals(action)) {
                stopPlaybackAndShutdown();
                return START_NOT_STICKY;
            } else if (ACTION_PREPARE_AND_PLAY.equals(action)) {
                PlaybackEntry current = PlaybackQueueStore.getCurrentEntry();
                if (current != null) {
                    String key = current.id != null ? current.id : current.sourceUrl;
                    boolean sameTrackLoaded = key != null && key.equals(lastPreparedId)
                            && current.hasPlayableStream()
                            && exoPlayer != null && exoPlayer.getMediaItemCount() > 0
                            && exoPlayer.getPlaybackState() != Player.STATE_IDLE;
                    if (sameTrackLoaded) {
                        if (!exoPlayer.isPlaying()) {
                            exoPlayer.play();
                        }
                    } else {
                        long pos = intent.getLongExtra(EXTRA_SEEK_POSITION_MS, 0L);
                        loadAndPlayCurrentEntry(pos);
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId);
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        // App swiped away from Recents/Overview -> unconditionally stop background player & service
        stopPlaybackAndShutdown();
    }

    private void stopPlaybackAndShutdown() {
        loadGeneration.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        try {
            PlaybackQueueStore.clear();
            if (exoPlayer != null) {
                exoPlayer.stop();
                exoPlayer.clearMediaItems();
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                @SuppressWarnings("deprecation")
                boolean ignored = true;
                stopForeground(true);
            }
        } catch (Throwable ignored) {}
        stopSelf();
    }

    @Override
    public void onDestroy() {
        loadGeneration.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        try {
            if (mediaSession != null) {
                removeSession(mediaSession);
                mediaSession.release();
                mediaSession = null;
            }
        } catch (Throwable ignored) {}
        try {
            if (exoPlayer != null) {
                exoPlayer.release();
                exoPlayer = null;
            }
        } catch (Throwable ignored) {}
        super.onDestroy();
    }

    private void loadAndPlayCurrentEntry(long startPosMs) {
        final PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
        if (entry == null || exoPlayer == null) return;
        final int gen = loadGeneration.incrementAndGet();
        lastPreparedId = entry.id != null ? entry.id : entry.sourceUrl;

        // Immediately advertise track title & artwork to notification/lock screen while resolving
        MediaMetadata placeholderMeta = buildMetadata(entry);
        if (entry.hasPlayableStream()) {
            applyMediaSourceAndPlay(entry, placeholderMeta, startPosMs);
            preResolveNextTrack();
            return;
        }

        // Lazily resolve playlist item streams
        exoPlayer.stop();
        exoPlayer.clearMediaItems();
        MediaItem metaOnly = new MediaItem.Builder()
                .setMediaId(lastPreparedId != null ? lastPreparedId : "track")
                .setMediaMetadata(placeholderMeta)
                .build();
        exoPlayer.setMediaItem(metaOnly);

        if (entry.sourceUrl == null || entry.sourceUrl.isEmpty()) return;
        AppExecutors.extraction().execute(() -> {
            MediaInfoResult info = MediaExtractionCoordinator.extractWithFallback(getApplicationContext(), entry.sourceUrl);
            if (info != null && info.isSuccess()) {
                PlaybackQueueStore.populateStreamFromInfo(entry, info);
            }
            mainHandler.post(() -> {
                if (gen != loadGeneration.get() || exoPlayer == null) return;
                if (entry.hasPlayableStream()) {
                    applyMediaSourceAndPlay(entry, buildMetadata(entry), startPosMs);
                    preResolveNextTrack();
                }
            });
        });
    }

    private void preResolveNextTrack() {
        int nextIdx = PlaybackQueueStore.getCurrentIndex() + 1;
        PlaybackEntry next = PlaybackQueueStore.getEntryAt(nextIdx);
        if (next == null || next.hasPlayableStream() || next.sourceUrl == null || next.sourceUrl.isEmpty()) {
            return;
        }
        AppExecutors.extraction().execute(() -> {
            MediaInfoResult info = MediaExtractionCoordinator.extractWithFallback(getApplicationContext(), next.sourceUrl);
            if (info != null && info.isSuccess()) {
                PlaybackQueueStore.populateStreamFromInfo(next, info);
            }
        });
    }

    private void applyMediaSourceAndPlay(PlaybackEntry entry, MediaMetadata meta, long startPosMs) {
        if (exoPlayer == null) return;
        Map<String, String> headers = new HashMap<>();
        if (entry.httpReferer != null && !entry.httpReferer.isEmpty()) {
            headers.put("Referer", entry.httpReferer);
        }
        String ua = (entry.httpUserAgent != null && !entry.httpUserAgent.isEmpty())
                ? entry.httpUserAgent : DEFAULT_UA;

        OkHttpDataSource.Factory dsFactory = new OkHttpDataSource.Factory(httpClient)
                .setUserAgent(ua)
                .setDefaultRequestProperties(headers);

        MediaSource source;
        if (entry.directVideoUrl != null && !entry.directVideoUrl.isEmpty()
                && entry.directAudioUrl != null && !entry.directAudioUrl.isEmpty()) {
            MediaSource videoSrc = createSingleSource(dsFactory, entry.directVideoUrl, meta, entry.isHls);
            MediaSource audioSrc = createSingleSource(dsFactory, entry.directAudioUrl, meta, entry.isHls);
            source = new MergingMediaSource(true, true, videoSrc, audioSrc);
        } else {
            String primaryUrl = (entry.directVideoUrl != null && !entry.directVideoUrl.isEmpty())
                    ? entry.directVideoUrl : entry.directAudioUrl;
            source = createSingleSource(dsFactory, primaryUrl, meta, entry.isHls);
        }

        exoPlayer.setMediaSource(source);
        if (startPosMs > 0L) {
            exoPlayer.seekTo(startPosMs);
        }
        exoPlayer.prepare();
        exoPlayer.setPlayWhenReady(true);
        exoPlayer.play();
    }

    private MediaSource createSingleSource(
            OkHttpDataSource.Factory dsFactory,
            String url,
            MediaMetadata meta,
            boolean isHls
    ) {
        MediaItem item = new MediaItem.Builder()
                .setUri(Uri.parse(url))
                .setMediaId(lastPreparedId != null ? lastPreparedId : url)
                .setMediaMetadata(meta)
                .build();
        boolean hls = isHls || (url != null && url.toLowerCase().contains(".m3u8"));
        if (hls) {
            return new HlsMediaSource.Factory(dsFactory).createMediaSource(item);
        }
        return new DefaultMediaSourceFactory(dsFactory).createMediaSource(item);
    }

    private MediaMetadata buildMetadata(PlaybackEntry entry) {
        MediaMetadata.Builder mb = new MediaMetadata.Builder()
                .setTitle(entry.title != null && !entry.title.isEmpty() ? entry.title : getString(R.string.app_name))
                .setArtist(entry.uploader != null && !entry.uploader.isEmpty()
                        ? entry.uploader
                        : (entry.platformName != null ? entry.platformName : getString(R.string.app_name)));
        if (entry.thumbnailUrl != null && !entry.thumbnailUrl.isEmpty()) {
            try {
                mb.setArtworkUri(Uri.parse(entry.thumbnailUrl));
            } catch (Throwable ignored) {}
        }
        return mb.build();
    }

    private class FastDlForwardingPlayer extends ForwardingPlayer {
        FastDlForwardingPlayer(Player player) {
            super(player);
        }

        @Override
        public boolean isCommandAvailable(int command) {
            if (command == COMMAND_SEEK_TO_PREVIOUS
                    || command == COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
                    || command == COMMAND_SEEK_TO_NEXT
                    || command == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
                    || command == COMMAND_SEEK_BACK
                    || command == COMMAND_SEEK_FORWARD
                    || command == COMMAND_PLAY_PAUSE
                    || command == COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) {
                return true;
            }
            return super.isCommandAvailable(command);
        }

        @NonNull
        @Override
        public Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(COMMAND_SEEK_TO_NEXT)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(COMMAND_SEEK_BACK)
                    .add(COMMAND_SEEK_FORWARD)
                    .add(COMMAND_PLAY_PAUSE)
                    .add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    .build();
        }

        @Override
        public boolean hasPreviousMediaItem() {
            return PlaybackQueueStore.size() > 0;
        }

        @Override
        public boolean hasNextMediaItem() {
            return PlaybackQueueStore.size() > 0;
        }

        @Override
        public void seekBack() {
            long target = Math.max(0L, getCurrentPosition() - 10_000L);
            seekTo(target);
        }

        @Override
        public void seekForward() {
            long dur = getDuration();
            long target = getCurrentPosition() + 10_000L;
            if (dur != C.TIME_UNSET && dur > 0L) {
                target = Math.min(dur, target);
            }
            seekTo(target);
        }

        @Override
        public void seekToPrevious() {
            handlePreviousAction();
        }

        @Override
        public void seekToPreviousMediaItem() {
            handlePreviousAction();
        }

        @Override
        public void seekToNext() {
            handleNextAction();
        }

        @Override
        public void seekToNextMediaItem() {
            handleNextAction();
        }

        private void handlePreviousAction() {
            if (PlaybackQueueStore.size() <= 1) {
                seekTo(0L);
                play();
                return;
            }
            if (PlaybackQueueStore.hasPrevious()) {
                PlaybackQueueStore.movePrevious();
                loadAndPlayCurrentEntry(0L);
            } else {
                seekTo(0L);
                play();
            }
        }

        private void handleNextAction() {
            if (PlaybackQueueStore.hasNext()) {
                PlaybackQueueStore.moveNext();
                loadAndPlayCurrentEntry(0L);
            } else if (PlaybackQueueStore.size() <= 1) {
                seekTo(0L);
                play();
            }
        }
    }

    private class FastDlSessionCallback implements MediaSession.Callback {
        private final ImmutableList<CommandButton> buttonPrefs;

        FastDlSessionCallback(ImmutableList<CommandButton> buttonPrefs) {
            this.buttonPrefs = buttonPrefs;
        }

        @NonNull
        @Override
        public MediaSession.ConnectionResult onConnect(
                @NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controller
        ) {
            SessionCommands sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(new SessionCommand(ACTION_CLOSE_PLAYER, Bundle.EMPTY))
                    .build();

            Player.Commands playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_TO_NEXT)
                    .add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .add(Player.COMMAND_SEEK_BACK)
                    .add(Player.COMMAND_SEEK_FORWARD)
                    .build();

            return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .setAvailablePlayerCommands(playerCommands)
                    .setMediaButtonPreferences(buttonPrefs)
                    .build();
        }

        @NonNull
        @Override
        public ListenableFuture<SessionResult> onCustomCommand(
                @NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controller,
                @NonNull SessionCommand customCommand,
                @NonNull Bundle args
        ) {
            if (ACTION_CLOSE_PLAYER.equals(customCommand.customAction)) {
                stopPlaybackAndShutdown();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return Futures.immediateFuture(new SessionResult(SessionError.ERROR_NOT_SUPPORTED));
        }

        @Override
        public boolean onMediaButtonEvent(
                @NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controllerInfo,
                @NonNull Intent intent
        ) {
            KeyEvent event;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class);
            } else {
                @SuppressWarnings("deprecation")
                KeyEvent legacy = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                event = legacy;
            }
            if (event == null || event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) {
                return false;
            }
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK) {
                if (sessionPlayer.isPlaying()) {
                    sessionPlayer.pause();
                } else {
                    sessionPlayer.play();
                }
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PLAY) {
                sessionPlayer.play();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
                sessionPlayer.pause();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_NEXT) {
                sessionPlayer.seekToNext();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                sessionPlayer.seekToPrevious();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                sessionPlayer.seekForward();
                return true;
            } else if (code == KeyEvent.KEYCODE_MEDIA_REWIND) {
                sessionPlayer.seekBack();
                return true;
            }
            return false;
        }
    }
}
