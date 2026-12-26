package com.azim.fast.dl.n2j;

import android.Manifest;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionToken;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.azim.fast.dl.R;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.engine.MediaExtractionCoordinator;
import com.azim.fast.dl.engine.PlaylistExtractionEngine;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.model.MediaInfoResult;
import com.azim.fast.dl.model.PlaylistInfoResult;
import com.azim.fast.dl.model.PlaylistTrackItem;
import com.azim.fast.dl.model.UpdateDescriptor;
import com.azim.fast.dl.player.FastDlPlaybackService;
import com.azim.fast.dl.player.PlaybackEntry;
import com.azim.fast.dl.player.PlaybackQueueStore;
import com.azim.fast.dl.service.FastDlTransferService;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.AppExecutors;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.z8c.SixGateActivity;
import com.bumptech.glide.Glide;
import com.google.android.material.button.MaterialButton;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@OptIn(markerClass = UnstableApi.class)
public class FiveRelayActivity extends AppCompatActivity {

    public static final String EXTRA_DIRECT_URL = "extra_direct_url";
    public static final String EXTRA_OPENED_FROM_HOME = "extra_opened_from_home";
    public static final String EXTRA_OPEN_MINI_PLAYER = "extra_open_mini_player";

    private View layoutPickerState;
    private View layoutMiniPlayerState;

    // Picker / Playlist Views
    private ImageView ivThumb;
    private TextView tvTitle;
    private TextView tvPlatform;
    private View layoutPlaylistBanner;
    private MaterialButton btnUniversalPlay;
    private View layoutLoading;
    private TextView tvLoadingMsg;
    private View layoutError;
    private TextView tvErrorMsg;
    private View scrollFormats;
    private View layoutPlaylistState;
    private CheckBox cbSelectAll;
    private TextView tvPlaylistCount;
    private RecyclerView rvPlaylistTracks;
    private View layoutFooter;
    private TextView tvSelectedLabel;
    private TextView tvSelectedSize;
    private MaterialButton btnStartDownload;

    private MaterialButton btnPresetM4a;
    private MaterialButton btnPresetMp3128;
    private MaterialButton btnPresetMp3320;
    private MaterialButton btnPreset360p;
    private MaterialButton btnPreset720p;
    private MaterialButton btnPreset1080p;

    // Mini-Player Popup Views
    private ImageView ivPlayerThumb;
    private TextView tvPlayerTitle;
    private TextView tvPlayerStatus;
    private View layoutPlayerStage;
    private SurfaceView svPlayerVideo;
    private View layoutPlayerAudioCover;
    private ImageView ivPlayerArtwork;
    private View pbPlayerBuffering;
    private TextView tvPlayerPos;
    private TextView tvPlayerDur;
    private SeekBar sbPlayerProgress;
    private MaterialButton btnPlayerPrev;
    private MaterialButton btnPlayerRew10;
    private MaterialButton btnPlayerPlayPause;
    private MaterialButton btnPlayerFwd10;
    private MaterialButton btnPlayerNext;

    private FormatOptionAdapter audioAdapter;
    private FormatOptionAdapter videoAdapter;
    private PlaylistTrackAdapter playlistAdapter;

    private String targetUrl = "";
    private MediaInfoResult extractedInfo;
    private MediaFormatOption selectedFormat;
    private PlaylistInfoResult playlistInfo;
    private boolean isPlaylistMode = false;
    private String activePresetKey = PlaylistInfoResult.PRESET_M4A_AUDIO;
    private boolean pendingDownloadAfterPerm = false;
    private final AtomicInteger extractionGeneration = new AtomicInteger(0);

    // Media3 Controller State
    private ListenableFuture<MediaController> controllerFuture;
    private MediaController mediaController;
    private boolean userSeeking = false;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            updatePlayerProgressUi();
            if (layoutMiniPlayerState != null && layoutMiniPlayerState.getVisibility() == View.VISIBLE) {
                uiHandler.postDelayed(this, 500L);
            }
        }
    };

    private final PlaybackQueueStore.QueueListener queueListener = () -> uiHandler.post(() -> {
        if (!isFinishing() && !isDestroyed() && layoutMiniPlayerState.getVisibility() == View.VISIBLE) {
            bindNowPlayingMetadata();
        }
    });

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onIsPlayingChanged(boolean isPlaying) {
            updatePlayPauseButton(isPlaying);
            updateStatusBadge();
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (pbPlayerBuffering != null) {
                pbPlayerBuffering.setVisibility(playbackState == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
            }
            updateStatusBadge();
            updatePlayerProgressUi();
        }

        @Override
        public void onVideoSizeChanged(@NonNull VideoSize videoSize) {
            applyVideoAspectRatio(videoSize);
        }

        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            if (tvPlayerStatus != null) {
                tvPlayerStatus.setText(R.string.mini_player_stream_error);
            }
            if (pbPlayerBuffering != null) {
                pbPlayerBuffering.setVisibility(View.GONE);
            }
        }
    };

    private final ActivityResultLauncher<String[]> storagePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (pendingDownloadAfterPerm) {
                    pendingDownloadAfterPerm = false;
                    if (isPlaylistMode) {
                        enqueuePlaylistBatch();
                    } else {
                        enqueueSelectedDownload();
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, true));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_five_relay);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.relay_sheet_card));

        if (ShadowGatekeeper.isUpdateLocked(this)) {
            redirectToMandatoryUpdateGate();
            return;
        }

        bindAllViews();
        setupAdaptersAndPresets();
        setupMiniPlayerControls();

        findViewById(R.id.relay_backdrop).setOnClickListener(v -> finishCleanly());
        findViewById(R.id.btn_open_playlist).setOnClickListener(v -> {
            layoutPlaylistBanner.setVisibility(View.GONE);
            startPlaylistExtraction(PlaylistExtractionEngine.buildCanonicalPlaylistUrl(targetUrl));
        });
        findViewById(R.id.btn_sheet_retry).setOnClickListener(v -> {
            if (isPlaylistMode) {
                startPlaylistExtraction(targetUrl);
            } else {
                startExtraction();
            }
        });
        btnUniversalPlay.setOnClickListener(v -> onUniversalPlayClicked());
        btnStartDownload.setOnClickListener(v -> startSelectedDownload());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                finishCleanly();
            }
        });

        PlaybackQueueStore.addListener(queueListener);

        // Respect 6-hour cooldown cache via shared AppExecutors
        AppExecutors.network().execute(() -> {
            UpdateDescriptor d = GitHubUpdateChecker.checkForUpdates(getApplicationContext());
            if ((d != null && d.updateAvailable) || ShadowGatekeeper.isUpdateLocked(getApplicationContext())) {
                runOnUiThread(this::redirectToMandatoryUpdateGate);
            }
        });

        handleIncomingIntent(getIntent(), true);
    }

    private void bindAllViews() {
        layoutPickerState = findViewById(R.id.layout_picker_state);
        layoutMiniPlayerState = findViewById(R.id.layout_mini_player_state);

        ivThumb = findViewById(R.id.iv_sheet_thumb);
        tvTitle = findViewById(R.id.tv_sheet_title);
        tvPlatform = findViewById(R.id.tv_sheet_platform);
        layoutPlaylistBanner = findViewById(R.id.layout_playlist_banner);
        btnUniversalPlay = findViewById(R.id.btn_universal_play);
        layoutLoading = findViewById(R.id.layout_sheet_loading);
        tvLoadingMsg = findViewById(R.id.tv_sheet_loading_msg);
        layoutError = findViewById(R.id.layout_sheet_error);
        tvErrorMsg = findViewById(R.id.tv_sheet_error_msg);
        scrollFormats = findViewById(R.id.scroll_sheet_formats);
        layoutPlaylistState = findViewById(R.id.layout_playlist_state);
        cbSelectAll = findViewById(R.id.cb_select_all);
        tvPlaylistCount = findViewById(R.id.tv_playlist_count);
        rvPlaylistTracks = findViewById(R.id.rv_playlist_tracks);
        layoutFooter = findViewById(R.id.layout_sheet_footer);
        tvSelectedLabel = findViewById(R.id.tv_selected_format_label);
        tvSelectedSize = findViewById(R.id.tv_selected_format_size);
        btnStartDownload = findViewById(R.id.btn_start_download);

        btnPresetM4a = findViewById(R.id.btn_preset_m4a);
        btnPresetMp3128 = findViewById(R.id.btn_preset_mp3_128);
        btnPresetMp3320 = findViewById(R.id.btn_preset_mp3_320);
        btnPreset360p = findViewById(R.id.btn_preset_360p);
        btnPreset720p = findViewById(R.id.btn_preset_720p);
        btnPreset1080p = findViewById(R.id.btn_preset_1080p);

        ivPlayerThumb = findViewById(R.id.iv_player_thumb);
        tvPlayerTitle = findViewById(R.id.tv_player_title);
        tvPlayerStatus = findViewById(R.id.tv_player_status);
        layoutPlayerStage = findViewById(R.id.layout_player_stage);
        svPlayerVideo = findViewById(R.id.sv_player_video);
        layoutPlayerAudioCover = findViewById(R.id.layout_player_audio_cover);
        ivPlayerArtwork = findViewById(R.id.iv_player_artwork);
        pbPlayerBuffering = findViewById(R.id.pb_player_buffering);
        tvPlayerPos = findViewById(R.id.tv_player_pos);
        tvPlayerDur = findViewById(R.id.tv_player_dur);
        sbPlayerProgress = findViewById(R.id.sb_player_progress);
        btnPlayerPrev = findViewById(R.id.btn_player_prev);
        btnPlayerRew10 = findViewById(R.id.btn_player_rew10);
        btnPlayerPlayPause = findViewById(R.id.btn_player_play_pause);
        btnPlayerFwd10 = findViewById(R.id.btn_player_fwd10);
        btnPlayerNext = findViewById(R.id.btn_player_next);
    }

    private void setupAdaptersAndPresets() {
        RecyclerView rvAudio = findViewById(R.id.rv_audio_formats);
        RecyclerView rvVideo = findViewById(R.id.rv_video_formats);
        rvAudio.setLayoutManager(new GridLayoutManager(this, 2));
        rvVideo.setLayoutManager(new GridLayoutManager(this, 2));

        audioAdapter = new FormatOptionAdapter(opt -> onFormatPicked(opt, true));
        videoAdapter = new FormatOptionAdapter(opt -> onFormatPicked(opt, false));
        rvAudio.setAdapter(audioAdapter);
        rvVideo.setAdapter(videoAdapter);

        rvPlaylistTracks.setLayoutManager(new LinearLayoutManager(this));
        rvPlaylistTracks.setItemAnimator(null);
        adjustPlaylistHeight();
        playlistAdapter = new PlaylistTrackAdapter(this, new PlaylistTrackAdapter.TrackListener() {
            @Override
            public void onTrackSelectionChanged(PlaylistTrackItem item) {
                updatePlaylistSummaryUi();
            }

            @Override
            public void onTrackFormatClicked(PlaylistTrackItem item, int position) {
                showTrackFormatPicker(item, position);
            }
        });
        rvPlaylistTracks.setAdapter(playlistAdapter);

        btnPresetM4a.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_M4A_AUDIO));
        btnPresetMp3128.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_MP3_128));
        btnPresetMp3320.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_MP3_320));
        btnPreset360p.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_VIDEO_360));
        btnPreset720p.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_VIDEO_720));
        btnPreset1080p.setOnClickListener(v -> applyGlobalPreset(PlaylistInfoResult.PRESET_VIDEO_1080));
    }

    private void setupMiniPlayerControls() {
        btnPlayerPrev.setOnClickListener(v -> {
            if (mediaController != null) mediaController.seekToPrevious();
        });
        btnPlayerRew10.setOnClickListener(v -> {
            if (mediaController != null) mediaController.seekBack();
        });
        btnPlayerPlayPause.setOnClickListener(v -> {
            if (mediaController == null) {
                FastDlPlaybackService.startAndPlayQueue(this);
                connectMediaController();
                return;
            }
            if (mediaController.isPlaying()) {
                mediaController.pause();
            } else {
                mediaController.play();
            }
        });
        btnPlayerFwd10.setOnClickListener(v -> {
            if (mediaController != null) mediaController.seekForward();
        });
        btnPlayerNext.setOnClickListener(v -> {
            if (mediaController != null) mediaController.seekToNext();
        });

        sbPlayerProgress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && tvPlayerPos != null) {
                    tvPlayerPos.setText(formatDuration((int) (progress / 1000L)));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                userSeeking = false;
                if (mediaController != null) {
                    mediaController.seekTo(seekBar.getProgress());
                }
            }
        });

        findViewById(R.id.btn_player_download).setOnClickListener(v -> returnToDownloadPickerFromPlayer());
        findViewById(R.id.btn_player_close).setOnClickListener(v -> closePlayerCompletely());
    }

    private void handleIncomingIntent(Intent intent, boolean finishIfEmpty) {
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_MINI_PLAYER, false)) {
            if (PlaybackQueueStore.getCurrentEntry() != null) {
                if (targetUrl.isEmpty()) {
                    String sk = PlaybackQueueStore.getActiveSessionKey();
                    targetUrl = (sk != null && !sk.isEmpty()) ? sk : PlaybackQueueStore.getCurrentEntry().sourceUrl;
                }
                showMiniPlayerState();
                return;
            }
        }

        String resolved = resolveIncomingUrl(intent);
        if (resolved.isEmpty()) {
            if (finishIfEmpty && PlaybackQueueStore.getCurrentEntry() == null) {
                Toast.makeText(this, R.string.invalid_url_msg, Toast.LENGTH_SHORT).show();
                finishCleanly();
            }
            return;
        }

        targetUrl = resolved;
        layoutMiniPlayerState.setVisibility(View.GONE);
        layoutPickerState.setVisibility(View.VISIBLE);
        if (PlaylistExtractionEngine.isPurePlaylistUrl(targetUrl)) {
            startPlaylistExtraction(targetUrl);
        } else {
            startExtraction();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent, false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (layoutMiniPlayerState.getVisibility() == View.VISIBLE) {
            connectMediaController();
            uiHandler.removeCallbacks(progressTicker);
            uiHandler.post(progressTicker);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        uiHandler.removeCallbacks(progressTicker);
        detachControllerSurface();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        PlaybackQueueStore.removeListener(queueListener);
        detachControllerAndRelease();
        super.onDestroy();
    }

    private void onUniversalPlayClicked() {
        int policy = ShadowGatekeeper.checkNetworkPolicy(this);
        if (policy != ShadowGatekeeper.NET_ALLOWED) {
            int msgRes = (policy == ShadowGatekeeper.NET_WIFI_REQUIRED)
                    ? R.string.err_wifi_only
                    : (policy == ShadowGatekeeper.NET_CELLULAR_REQUIRED ? R.string.err_mobile_only : R.string.err_no_internet);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.settings_network_title)
                    .setMessage(msgRes)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }

        // Reuse active queue session if returning from Download -> Play on the same link/playlist
        if (!PlaybackQueueStore.matchesSessionKey(targetUrl)) {
            if (isPlaylistMode && playlistInfo != null && playlistInfo.isSuccess()) {
                PlaybackQueueStore.setPlaylist(playlistInfo, 0);
            } else if (extractedInfo != null && extractedInfo.isSuccess()) {
                PlaybackQueueStore.setSingleTrack(extractedInfo);
            } else {
                return;
            }
        }

        FastDlPlaybackService.startAndPlayQueue(this);
        showMiniPlayerState();
    }

    private void showMiniPlayerState() {
        layoutPickerState.setVisibility(View.GONE);
        layoutMiniPlayerState.setVisibility(View.VISIBLE);
        bindNowPlayingMetadata();
        connectMediaController();
        uiHandler.removeCallbacks(progressTicker);
        uiHandler.post(progressTicker);
    }

    private void returnToDownloadPickerFromPlayer() {
        uiHandler.removeCallbacks(progressTicker);
        detachControllerSurface();
        layoutMiniPlayerState.setVisibility(View.GONE);
        layoutPickerState.setVisibility(View.VISIBLE);

        // If reopened directly via notification when picker data wasn't loaded yet, extract from active entry
        if (extractedInfo == null && playlistInfo == null) {
            PlaybackEntry current = PlaybackQueueStore.getCurrentEntry();
            String urlToLoad = PlaybackQueueStore.getActiveSessionKey();
            if ((urlToLoad == null || urlToLoad.isEmpty()) && current != null) {
                urlToLoad = current.sourceUrl;
            }
            if (urlToLoad != null && !urlToLoad.isEmpty()) {
                targetUrl = urlToLoad;
                if (PlaylistExtractionEngine.isPurePlaylistUrl(targetUrl)) {
                    startPlaylistExtraction(targetUrl);
                } else {
                    startExtraction();
                }
            }
        }
    }

    private void closePlayerCompletely() {
        uiHandler.removeCallbacks(progressTicker);
        if (mediaController != null) {
            try {
                mediaController.sendCustomCommand(
                        new SessionCommand(FastDlPlaybackService.ACTION_CLOSE_PLAYER, Bundle.EMPTY),
                        Bundle.EMPTY
                );
            } catch (Throwable ignored) {}
        }
        detachControllerAndRelease();
        FastDlPlaybackService.stopAndClose(this);
        finishCleanly();
    }

    private void connectMediaController() {
        if (mediaController != null) {
            try {
                PlaybackEntry cur = PlaybackQueueStore.getCurrentEntry();
                if (cur == null || !cur.isAudioOnly) {
                    mediaController.setVideoSurfaceView(svPlayerVideo);
                }
                updatePlayPauseButton(mediaController.isPlaying());
                updateStatusBadge();
                updatePlayerProgressUi();
            } catch (Throwable ignored) {}
            return;
        }
        if (controllerFuture != null) return;

        SessionToken token = new SessionToken(this, new ComponentName(this, FastDlPlaybackService.class));
        controllerFuture = new MediaController.Builder(this, token).buildAsync();
        controllerFuture.addListener(() -> {
            try {
                if (isFinishing() || isDestroyed()) {
                    MediaController.releaseFuture(controllerFuture);
                    return;
                }
                mediaController = controllerFuture.get();
                mediaController.addListener(playerListener);
                PlaybackEntry cur = PlaybackQueueStore.getCurrentEntry();
                if (cur == null || !cur.isAudioOnly) {
                    mediaController.setVideoSurfaceView(svPlayerVideo);
                }
                applyVideoAspectRatio(mediaController.getVideoSize());
                updatePlayPauseButton(mediaController.isPlaying());
                updateStatusBadge();
                updatePlayerProgressUi();
            } catch (Throwable ignored) {}
        }, ContextCompat.getMainExecutor(this));
    }

    private void detachControllerSurface() {
        if (mediaController != null && svPlayerVideo != null) {
            try {
                mediaController.clearVideoSurfaceView(svPlayerVideo);
            } catch (Throwable ignored) {}
        }
    }

    private void detachControllerAndRelease() {
        detachControllerSurface();
        if (mediaController != null) {
            try {
                mediaController.removeListener(playerListener);
            } catch (Throwable ignored) {}
            mediaController = null;
        }
        if (controllerFuture != null) {
            try {
                MediaController.releaseFuture(controllerFuture);
            } catch (Throwable ignored) {}
            controllerFuture = null;
        }
    }

    private void bindNowPlayingMetadata() {
        PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
        if (entry == null) return;

        tvPlayerTitle.setText(entry.title != null ? entry.title : getString(R.string.app_name));
        updateStatusBadge();

        if (entry.thumbnailUrl != null && !entry.thumbnailUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
            Glide.with(this)
                    .load(entry.thumbnailUrl)
                    .placeholder(R.drawable.ic_music)
                    .into(ivPlayerThumb);
            Glide.with(this)
                    .load(entry.thumbnailUrl)
                    .placeholder(R.drawable.ic_music)
                    .into(ivPlayerArtwork);
        } else {
            ivPlayerThumb.setImageResource(R.drawable.ic_music);
            ivPlayerArtwork.setImageResource(R.drawable.ic_music);
        }

        if (entry.isAudioOnly) {
            layoutPlayerAudioCover.setVisibility(View.VISIBLE);
            svPlayerVideo.setVisibility(View.GONE);
            detachControllerSurface();
        } else {
            svPlayerVideo.setVisibility(View.VISIBLE);
            if (mediaController != null) {
                VideoSize vs = mediaController.getVideoSize();
                applyVideoAspectRatio(vs);
                mediaController.setVideoSurfaceView(svPlayerVideo);
            }
        }

        boolean isPl = PlaybackQueueStore.isPlaylist();
        btnPlayerNext.setAlpha(isPl && PlaybackQueueStore.hasNext() ? 1.0f : 0.65f);
        btnPlayerPrev.setAlpha(1.0f);
    }

    private void applyVideoAspectRatio(VideoSize videoSize) {
        PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
        if (entry != null && entry.isAudioOnly) {
            layoutPlayerAudioCover.setVisibility(View.VISIBLE);
            return;
        }
        if (videoSize == null || videoSize.width <= 0 || videoSize.height <= 0) {
            layoutPlayerAudioCover.setVisibility(View.VISIBLE);
            return;
        }
        layoutPlayerAudioCover.setVisibility(View.GONE);
        svPlayerVideo.setVisibility(View.VISIBLE);

        layoutPlayerStage.post(() -> {
            int stageW = layoutPlayerStage.getWidth();
            int stageH = layoutPlayerStage.getHeight();
            if (stageW <= 0 || stageH <= 0) return;
            float ratio = (float) videoSize.width / (float) videoSize.height;
            int w = stageW;
            int h = Math.round(w / ratio);
            if (h > stageH) {
                h = stageH;
                w = Math.round(h * ratio);
            }
            ViewGroup.LayoutParams lp = svPlayerVideo.getLayoutParams();
            if (lp != null && (lp.width != w || lp.height != h)) {
                lp.width = w;
                lp.height = h;
                svPlayerVideo.setLayoutParams(lp);
            }
        });
    }

    private void updatePlayPauseButton(boolean isPlaying) {
        if (btnPlayerPlayPause == null) return;
        btnPlayerPlayPause.setIconResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private void updateStatusBadge() {
        if (tvPlayerStatus == null) return;
        PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
        String prefix = "";
        if (PlaybackQueueStore.isPlaylist()) {
            prefix = (PlaybackQueueStore.getCurrentIndex() + 1) + "/" + PlaybackQueueStore.size() + " • ";
        } else if (entry != null && entry.platformName != null) {
            prefix = entry.platformName + " • ";
        }

        if (mediaController == null) {
            tvPlayerStatus.setText(prefix + getString(R.string.mini_player_buffering));
            return;
        }
        int st = mediaController.getPlaybackState();
        if (st == Player.STATE_BUFFERING) {
            tvPlayerStatus.setText(prefix + getString(R.string.mini_player_buffering));
        } else if (mediaController.isPlaying()) {
            tvPlayerStatus.setText(prefix + getString(R.string.mini_player_playing));
        } else {
            tvPlayerStatus.setText(prefix + getString(R.string.mini_player_paused));
        }
    }

    private void updatePlayerProgressUi() {
        if (mediaController == null || userSeeking) return;
        long pos = Math.max(0L, mediaController.getCurrentPosition());
        long dur = mediaController.getDuration();
        if (dur == C.TIME_UNSET || dur <= 0L) {
            PlaybackEntry entry = PlaybackQueueStore.getCurrentEntry();
            dur = entry != null && entry.durationSeconds > 0 ? entry.durationSeconds * 1000L : 0L;
        }
        if (dur > 0L) {
            sbPlayerProgress.setMax((int) Math.min(Integer.MAX_VALUE, dur));
            sbPlayerProgress.setProgress((int) Math.min(dur, pos));
            tvPlayerDur.setText(formatDuration((int) (dur / 1000L)));
        } else {
            sbPlayerProgress.setMax(100);
            sbPlayerProgress.setProgress(0);
            tvPlayerDur.setText("--:--");
        }
        tvPlayerPos.setText(formatDuration((int) (pos / 1000L)));
    }

    private void adjustPlaylistHeight() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int desired = Math.round(dm.heightPixels * 0.36f);
        int minPx = Math.round(190f * dm.density);
        int maxPx = Math.round(360f * dm.density);
        int finalPx = Math.max(minPx, Math.min(maxPx, desired));
        ViewGroup.LayoutParams lp = rvPlaylistTracks.getLayoutParams();
        if (lp != null) {
            lp.height = finalPx;
            rvPlaylistTracks.setLayoutParams(lp);
        }
    }

    private void applyGlobalPreset(String presetKey) {
        activePresetKey = presetKey;
        highlightPresetChip(presetKey);
        if (playlistInfo == null) return;
        playlistInfo.applyPresetToAll(presetKey, false);
        CorePreferences.saveLastUsedFormat(this, PlaylistInfoResult.buildPresetOption(presetKey, 0));
        playlistAdapter.notifyDataSetChanged();
        updatePlaylistSummaryUi();
    }

    private void highlightPresetChip(String key) {
        stylePresetButton(btnPresetM4a, PlaylistInfoResult.PRESET_M4A_AUDIO.equals(key));
        stylePresetButton(btnPresetMp3128, PlaylistInfoResult.PRESET_MP3_128.equals(key));
        stylePresetButton(btnPresetMp3320, PlaylistInfoResult.PRESET_MP3_320.equals(key));
        stylePresetButton(btnPreset360p, PlaylistInfoResult.PRESET_VIDEO_360.equals(key));
        stylePresetButton(btnPreset720p, PlaylistInfoResult.PRESET_VIDEO_720.equals(key));
        stylePresetButton(btnPreset1080p, PlaylistInfoResult.PRESET_VIDEO_1080.equals(key));
    }

    private void stylePresetButton(MaterialButton btn, boolean selected) {
        if (btn == null) return;
        btn.setStrokeWidth(selected ? 4 : 2);
        btn.setAlpha(selected ? 1.0f : 0.72f);
    }

    private String resolveIncomingUrl(Intent intent) {
        if (intent == null) return "";
        String direct = intent.getStringExtra(EXTRA_DIRECT_URL);
        if (direct != null && !direct.trim().isEmpty()) {
            String u = NativeCoreBridge.extractFirstUrl(direct);
            if (!u.isEmpty()) return u;
        }
        String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (shared != null) {
            String u = NativeCoreBridge.extractFirstUrl(shared);
            if (!u.isEmpty()) return u;
        }
        String subject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        if (subject != null) {
            String u = NativeCoreBridge.extractFirstUrl(subject);
            if (!u.isEmpty()) return u;
        }
        ClipData clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                ClipData.Item item = clip.getItemAt(i);
                if (item == null) continue;
                CharSequence cs = item.getText();
                if (cs != null) {
                    String u = NativeCoreBridge.extractFirstUrl(cs.toString());
                    if (!u.isEmpty()) return u;
                }
                if (item.getUri() != null) {
                    String u = NativeCoreBridge.extractFirstUrl(item.getUri().toString());
                    if (!u.isEmpty()) return u;
                }
                CharSequence coerced = item.coerceToText(this);
                if (coerced != null) {
                    String u = NativeCoreBridge.extractFirstUrl(coerced.toString());
                    if (!u.isEmpty()) return u;
                }
            }
        }
        if (intent.getDataString() != null) {
            String u = NativeCoreBridge.extractFirstUrl(intent.getDataString());
            if (!u.isEmpty()) return u;
        }
        return "";
    }

    private void startExtraction() {
        final int gen = extractionGeneration.incrementAndGet();
        isPlaylistMode = false;
        extractedInfo = null;
        playlistInfo = null;
        selectedFormat = null;

        btnUniversalPlay.setVisibility(View.GONE);
        layoutPlaylistBanner.setVisibility(
                PlaylistExtractionEngine.hasEmbeddedPlaylist(targetUrl) ? View.VISIBLE : View.GONE);
        layoutLoading.setVisibility(View.VISIBLE);
        tvLoadingMsg.setText(R.string.fetching_formats);
        layoutError.setVisibility(View.GONE);
        scrollFormats.setVisibility(View.GONE);
        layoutPlaylistState.setVisibility(View.GONE);
        layoutFooter.setVisibility(View.GONE);
        btnStartDownload.setEnabled(true);
        btnStartDownload.setText(R.string.start_download);
        tvTitle.setText(R.string.analyzing_link);
        tvPlatform.setText(targetUrl);

        AppExecutors.extraction().execute(() -> {
            MediaInfoResult res = MediaExtractionCoordinator.extractWithFallback(getApplicationContext(), targetUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || gen != extractionGeneration.get()) return;
                layoutLoading.setVisibility(View.GONE);
                if (res != null && res.isSuccess()) {
                    extractedInfo = res;
                    bindExtractedInfo(res);
                } else {
                    layoutError.setVisibility(View.VISIBLE);
                    String err = (res != null && res.errorMessage != null)
                            ? res.errorMessage : getString(R.string.update_check_failed);
                    tvErrorMsg.setText(err);
                }
            });
        });
    }

    private void startPlaylistExtraction(String playlistUrl) {
        final int gen = extractionGeneration.incrementAndGet();
        isPlaylistMode = true;
        targetUrl = playlistUrl;
        extractedInfo = null;
        playlistInfo = null;
        selectedFormat = null;

        btnUniversalPlay.setVisibility(View.GONE);
        layoutPlaylistBanner.setVisibility(View.GONE);
        layoutLoading.setVisibility(View.VISIBLE);
        tvLoadingMsg.setText(R.string.playlist_fetching);
        layoutError.setVisibility(View.GONE);
        scrollFormats.setVisibility(View.GONE);
        layoutPlaylistState.setVisibility(View.GONE);
        layoutFooter.setVisibility(View.GONE);
        tvTitle.setText(R.string.analyzing_link);
        tvPlatform.setText(playlistUrl);

        AppExecutors.extraction().execute(() -> {
            PlaylistInfoResult res = PlaylistExtractionEngine.extractPlaylist(playlistUrl);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || gen != extractionGeneration.get()) return;
                layoutLoading.setVisibility(View.GONE);
                if (res != null && res.isSuccess()) {
                    playlistInfo = res;
                    bindPlaylistInfo(res);
                } else {
                    layoutError.setVisibility(View.VISIBLE);
                    String err = (res != null && res.errorMessage != null && !res.errorMessage.isEmpty())
                            ? res.errorMessage : getString(R.string.playlist_empty);
                    tvErrorMsg.setText(err);
                }
            });
        });
    }

    private void bindPlaylistInfo(PlaylistInfoResult info) {
        tvTitle.setText(info.title != null ? info.title : "YouTube Playlist");
        String plat = "YouTube Playlist  •  " + info.tracks.size();
        tvPlatform.setText(plat);

        if (info.thumbnailUrl != null && !info.thumbnailUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
            Glide.with(this)
                    .load(info.thumbnailUrl)
                    .placeholder(R.drawable.ic_playlist)
                    .into(ivThumb);
        } else {
            ivThumb.setImageResource(R.drawable.ic_playlist);
        }

        String rememberedPreset = inferInitialPresetFromPreferences();
        activePresetKey = rememberedPreset;
        info.applyPresetToAll(rememberedPreset, false);
        highlightPresetChip(rememberedPreset);

        playlistAdapter.setTracks(info.tracks);
        btnUniversalPlay.setVisibility(View.VISIBLE);
        layoutPlaylistState.setVisibility(View.VISIBLE);
        layoutFooter.setVisibility(View.VISIBLE);

        cbSelectAll.setOnCheckedChangeListener(null);
        cbSelectAll.setChecked(true);
        cbSelectAll.setText(R.string.deselect_all);
        cbSelectAll.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (playlistInfo == null) return;
            for (PlaylistTrackItem t : playlistInfo.tracks) {
                t.selected = isChecked;
            }
            playlistAdapter.notifyDataSetChanged();
            updatePlaylistSummaryUi();
        });

        updatePlaylistSummaryUi();
    }

    private String inferInitialPresetFromPreferences() {
        List<MediaFormatOption> audioPresets = new ArrayList<>();
        List<MediaFormatOption> videoPresets = new ArrayList<>();
        for (MediaFormatOption opt : PlaylistInfoResult.buildAllPresetOptions(0)) {
            if (opt.kind == MediaFormatOption.MediaKind.AUDIO) {
                audioPresets.add(opt);
            } else {
                videoPresets.add(opt);
            }
        }
        MediaFormatOption best = CorePreferences.pickBestRememberedFormat(this, audioPresets, videoPresets);
        return (best != null && best.id != null) ? best.id : PlaylistInfoResult.PRESET_M4A_AUDIO;
    }

    private void updatePlaylistSummaryUi() {
        if (playlistInfo == null) return;
        int selected = playlistInfo.countSelected();
        int total = playlistInfo.tracks.size();
        long totalBytes = playlistInfo.computeSelectedTotalBytes();
        String mbStr = totalBytes > 0 ? DownloadTaskItem.formatMb(totalBytes) : "~";

        String countLabel = getString(R.string.playlist_tracks_count, selected, total);
        tvPlaylistCount.setText(countLabel);
        tvSelectedLabel.setText(countLabel);
        tvSelectedSize.setText(getString(R.string.total_mb_fmt, mbStr));

        boolean allSelected = total > 0 && selected == total;
        cbSelectAll.setOnCheckedChangeListener(null);
        cbSelectAll.setChecked(allSelected);
        cbSelectAll.setText(allSelected ? R.string.deselect_all : R.string.select_all);
        cbSelectAll.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (playlistInfo == null) return;
            for (PlaylistTrackItem t : playlistInfo.tracks) {
                t.selected = isChecked;
            }
            playlistAdapter.notifyDataSetChanged();
            updatePlaylistSummaryUi();
        });

        btnStartDownload.setEnabled(selected > 0);
        btnStartDownload.setText(selected > 0
                ? getString(R.string.playlist_download_total, mbStr)
                : getString(R.string.start_download));
    }

    private void showTrackFormatPicker(PlaylistTrackItem track, int position) {
        if (track == null || isFinishing() || isDestroyed()) return;

        final List<MediaFormatOption> currentOptions = new ArrayList<>();
        if (track.cachedFullInfo != null && track.cachedFullInfo.isSuccess()) {
            currentOptions.addAll(track.cachedFullInfo.audioOptions);
            currentOptions.addAll(track.cachedFullInfo.videoOptions);
        } else {
            currentOptions.addAll(PlaylistInfoResult.buildAllPresetOptions(track.durationSeconds));
        }

        final List<String> rows = new ArrayList<>();
        for (MediaFormatOption o : currentOptions) {
            String sz = o.fileSizeBytes > 0 ? o.getFormattedSize() : "~";
            rows.add(o.formatLabel + "  •  " + sz);
        }
        final boolean needsLiveLoad = track.cachedFullInfo == null;
        if (needsLiveLoad) {
            rows.add(getString(R.string.playlist_loading_track_formats));
        }

        ArrayAdapter<String> listAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, rows);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(track.title != null ? track.title : getString(R.string.playlist_pick_track_format))
                .setAdapter(listAdapter, (d, which) -> {
                    if (which >= 0 && which < currentOptions.size()) {
                        track.chosenFormat = currentOptions.get(which);
                        track.customFormatOverridden = true;
                        playlistAdapter.notifyItemChanged(position);
                        updatePlaylistSummaryUi();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.show();

        if (needsLiveLoad && track.url != null && !track.url.isEmpty()) {
            AppExecutors.extraction().execute(() -> {
                MediaInfoResult exact = MediaExtractionCoordinator.extractWithFallback(getApplicationContext(), track.url);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                    if (exact != null && exact.isSuccess()) {
                        track.cachedFullInfo = exact;
                        currentOptions.clear();
                        currentOptions.addAll(exact.audioOptions);
                        currentOptions.addAll(exact.videoOptions);
                        rows.clear();
                        for (MediaFormatOption o : currentOptions) {
                            String kindPrefix = o.kind == MediaFormatOption.MediaKind.AUDIO ? "Audio: " : "Video: ";
                            String sz = o.fileSizeBytes > 0 ? o.getFormattedSize() : "~";
                            rows.add(kindPrefix + o.formatLabel + "  •  " + sz);
                        }
                    } else if (!rows.isEmpty() && rows.size() > currentOptions.size()) {
                        rows.remove(rows.size() - 1);
                    }
                    listAdapter.notifyDataSetChanged();
                });
            });
        }
    }

    private void bindExtractedInfo(MediaInfoResult info) {
        tvTitle.setText(info.title != null ? info.title : "Media");
        String plat = info.platformName != null ? info.platformName : "Media";
        String badge = info.durationSeconds > 0 ? (plat + "  •  " + formatDuration(info.durationSeconds)) : plat;
        tvPlatform.setText(badge);

        if (info.thumbnailUrl != null && !info.thumbnailUrl.isEmpty() && !isFinishing() && !isDestroyed()) {
            Glide.with(this)
                    .load(info.thumbnailUrl)
                    .placeholder(R.drawable.ic_video)
                    .into(ivThumb);
        }

        audioAdapter.setOptions(info.audioOptions);
        videoAdapter.setOptions(info.videoOptions);
        btnUniversalPlay.setVisibility(info.resolveBestPreviewOption() != null ? View.VISIBLE : View.GONE);
        scrollFormats.setVisibility(View.VISIBLE);
        layoutFooter.setVisibility(View.VISIBLE);
        btnStartDownload.setEnabled(true);
        btnStartDownload.setText(R.string.start_download);

        MediaFormatOption preselected = CorePreferences.pickBestRememberedFormat(
                this, info.audioOptions, info.videoOptions);
        if (preselected != null) {
            onFormatPicked(preselected, preselected.kind == MediaFormatOption.MediaKind.AUDIO);
        }
    }

    private static String formatDuration(int totalSeconds) {
        int hrs = totalSeconds / 3600;
        int mins = (totalSeconds % 3600) / 60;
        int secs = totalSeconds % 60;
        if (hrs > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    private void onFormatPicked(MediaFormatOption opt, boolean isAudio) {
        selectedFormat = opt;
        if (isAudio) {
            audioAdapter.setSelectedId(opt.id);
            videoAdapter.setSelectedId(null);
        } else {
            videoAdapter.setSelectedId(opt.id);
            audioAdapter.setSelectedId(null);
        }
        tvSelectedLabel.setText(opt.formatLabel);
        tvSelectedSize.setText(opt.getFormattedSize());
    }

    private void startSelectedDownload() {
        if (ShadowGatekeeper.isUpdateLocked(this)) {
            redirectToMandatoryUpdateGate();
            return;
        }
        if (isPlaylistMode) {
            if (playlistInfo == null || playlistInfo.countSelected() <= 0) return;
        } else {
            if (extractedInfo == null || selectedFormat == null) return;
        }

        int policy = ShadowGatekeeper.checkNetworkPolicy(this);
        if (policy != ShadowGatekeeper.NET_ALLOWED) {
            int msgRes = (policy == ShadowGatekeeper.NET_WIFI_REQUIRED)
                    ? R.string.err_wifi_only
                    : (policy == ShadowGatekeeper.NET_CELLULAR_REQUIRED ? R.string.err_mobile_only : R.string.err_no_internet);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.settings_network_title)
                    .setMessage(msgRes)
                    .setPositiveButton(R.string.ok, null)
                    .show();
            return;
        }

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadAfterPerm = true;
            storagePermissionLauncher.launch(new String[]{
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    Manifest.permission.READ_EXTERNAL_STORAGE
            });
            return;
        }

        if (isPlaylistMode) {
            enqueuePlaylistBatch();
        } else {
            enqueueSelectedDownload();
        }
    }

    private void enqueueSelectedDownload() {
        if (extractedInfo == null || selectedFormat == null) return;

        CorePreferences.saveLastUsedFormat(this, selectedFormat);

        DownloadTaskItem task = buildTaskItemFromFormat(
                extractedInfo.sourceUrl,
                extractedInfo.title,
                extractedInfo.thumbnailUrl,
                extractedInfo.platformName,
                selectedFormat,
                false,
                null
        );

        FastDlTransferService.startDownload(this, task);

        Toast.makeText(this, getString(R.string.download_started_title) + ": " + selectedFormat.formatLabel, Toast.LENGTH_SHORT).show();
        finishCleanly();
    }

    private void enqueuePlaylistBatch() {
        if (playlistInfo == null) return;
        List<DownloadTaskItem> batch = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (PlaylistTrackItem track : playlistInfo.tracks) {
            if (track == null || !track.selected || track.url == null || track.url.isEmpty()) continue;
            MediaFormatOption fmt = track.chosenFormat != null
                    ? track.chosenFormat
                    : PlaylistInfoResult.buildPresetOption(activePresetKey, track.durationSeconds);

            boolean needsLazyResolve = fmt.directStreamUrl == null || fmt.directStreamUrl.isEmpty()
                    || "PLAYLIST_PRESET".equals(fmt.engineSource);

            DownloadTaskItem task = buildTaskItemFromFormat(
                    track.url,
                    track.title,
                    track.thumbnailUrl,
                    "YouTube",
                    fmt,
                    needsLazyResolve,
                    playlistInfo.playlistId
            );
            task.createdAtMs = now + batch.size();
            task.updatedAtMs = task.createdAtMs;
            batch.add(task);
        }

        if (batch.isEmpty()) return;

        CorePreferences.saveLastUsedFormat(this, PlaylistInfoResult.buildPresetOption(activePresetKey, 0));
        FastDlTransferService.enqueueBatch(this, batch);

        String mbStr = DownloadTaskItem.formatMb(playlistInfo.computeSelectedTotalBytes());
        Toast.makeText(this, getString(R.string.download_started_title) + ": " + batch.size() + " (" + mbStr + ")", Toast.LENGTH_SHORT).show();
        finishCleanly();
    }

    private DownloadTaskItem buildTaskItemFromFormat(
            String url,
            String title,
            String thumbUrl,
            String platform,
            MediaFormatOption fmt,
            boolean lazyResolve,
            String batchGroupId
    ) {
        DownloadTaskItem task = new DownloadTaskItem();
        task.taskId = UUID.randomUUID().toString();
        task.sourceUrl = url;
        task.title = (title != null && !title.isEmpty()) ? title : "FastDL_Media";
        task.thumbnailUrl = thumbUrl;
        task.platformName = platform != null ? platform : "Media";
        task.mediaKind = fmt.kind;
        task.formatLabel = fmt.formatLabel;
        task.extension = fmt.extension;
        task.heightPx = fmt.heightPx;
        task.fps = fmt.fps;
        task.codecFamily = fmt.codecFamily;
        task.resolutionTag = fmt.resolutionTag;
        task.audioLanguage = fmt.audioLanguage;
        task.pairedAudioExt = fmt.pairedAudioExt;
        task.pairedAudioCodec = fmt.pairedAudioCodec;
        task.directStreamUrl = fmt.directStreamUrl;
        task.pairedAudioUrl = fmt.pairedAudioUrl;
        task.ytDlpFormatExpr = fmt.ytDlpFormatExpr;
        task.transcodeAudio = fmt.transcodeAudio;
        task.isHls = fmt.isHls;
        task.lazyResolve = lazyResolve;
        task.batchGroupId = batchGroupId;
        task.httpReferer = fmt.httpReferer;
        task.httpUserAgent = fmt.httpUserAgent;
        task.bitrateKbps = fmt.bitrateKbps;
        task.engineSource = fmt.engineSource;
        task.totalBytes = fmt.fileSizeBytes;
        task.status = DownloadTaskItem.Status.RUNNING;
        task.queuedWaiting = true;
        task.createdAtMs = System.currentTimeMillis();
        task.updatedAtMs = task.createdAtMs;
        return task;
    }

    private void redirectToMandatoryUpdateGate() {
        Intent gate = new Intent(this, SixGateActivity.class);
        gate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(gate);
        finish();
    }

    private void finishCleanly() {
        finish();
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, android.R.anim.fade_out);
        } else {
            @SuppressWarnings("deprecation")
            Runnable r = () -> overridePendingTransition(0, android.R.anim.fade_out);
            r.run();
        }
    }
}
