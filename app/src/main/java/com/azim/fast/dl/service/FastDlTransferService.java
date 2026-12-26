package com.azim.fast.dl.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import com.azim.fast.dl.R;
import com.azim.fast.dl.engine.MediaExtractionCoordinator;
import com.azim.fast.dl.engine.YoutubeDlEngine;
import com.azim.fast.dl.k4w.ThreeDeltaActivity;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import kotlin.Unit;

public class FastDlTransferService extends Service {

    public static final String CHANNEL_TRANSFERS = "fastdl_transfers";
    private static final int NOTIF_ID_FG = 4041;
    private static final String NETWORK_WAIT_PREFIX = "Waiting network:";

    public static final String ACTION_START_TASK = "com.azim.fast.dl.START_TASK";
    public static final String ACTION_START_BATCH = "com.azim.fast.dl.START_BATCH";
    public static final String ACTION_PAUSE_TASK = "com.azim.fast.dl.PAUSE_TASK";
    public static final String ACTION_DELETE_TASK = "com.azim.fast.dl.DELETE_TASK";
    public static final String ACTION_RESUME_TASK = "com.azim.fast.dl.RESUME_TASK";
    public static final String EXTRA_TASK_ID = "extra_task_id";
    public static final String EXTRA_TASK_IDS = "extra_task_ids";

    private final ExecutorService transferPool = Executors.newFixedThreadPool(3);
    private final ExecutorService adaptiveChildPool = Executors.newFixedThreadPool(6);
    private final ConcurrentLinkedQueue<String> pendingQueue = new ConcurrentLinkedQueue<>();
    private final Map<String, TransferControl> activeControls = new ConcurrentHashMap<>();

    private DownloadRepository repo;
    private NotificationManager notifManager;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private ConnectivityManager.NetworkCallback networkRecoveryCallback;
    private volatile long lastFgNotifMs = 0L;

    private static class TransferControl {
        final AtomicBoolean paused = new AtomicBoolean(false);
        final AtomicBoolean deleted = new AtomicBoolean(false);
    }

    public static void startDownload(Context context, DownloadTaskItem item) {
        item.status = DownloadTaskItem.Status.RUNNING;
        item.queuedWaiting = true;
        DownloadRepository.get(context).upsertTask(item, true);
        Intent intent = new Intent(context, FastDlTransferService.class);
        intent.setAction(ACTION_START_TASK);
        intent.putExtra(EXTRA_TASK_ID, item.taskId);
        startCompat(context, intent);
    }

    public static void enqueueBatch(Context context, List<DownloadTaskItem> items) {
        if (items == null || items.isEmpty()) return;
        ArrayList<String> ids = new ArrayList<>(items.size());
        for (DownloadTaskItem item : items) {
            item.status = DownloadTaskItem.Status.RUNNING;
            item.queuedWaiting = true;
            ids.add(item.taskId);
        }
        DownloadRepository.get(context).upsertBatch(items, true);
        Intent intent = new Intent(context, FastDlTransferService.class);
        intent.setAction(ACTION_START_BATCH);
        intent.putStringArrayListExtra(EXTRA_TASK_IDS, ids);
        startCompat(context, intent);
    }

    public static void pauseDownload(Context context, String taskId) {
        Intent intent = new Intent(context, FastDlTransferService.class);
        intent.setAction(ACTION_PAUSE_TASK);
        intent.putExtra(EXTRA_TASK_ID, taskId);
        try {
            context.startService(intent);
        } catch (IllegalStateException bgRestricted) {
            // Safe fallback when service is not active in background
            DownloadRepository repo = DownloadRepository.get(context);
            DownloadTaskItem item = repo.findById(taskId);
            if (item != null && item.status == DownloadTaskItem.Status.RUNNING) {
                item.status = DownloadTaskItem.Status.INTERRUPTED;
                item.queuedWaiting = false;
                item.speedBytesPerSec = 0;
                item.failureReason = context.getString(R.string.status_paused);
                repo.upsertTask(item, true);
            }
        }
    }

    public static void deleteDownload(Context context, String taskId) {
        Intent intent = new Intent(context, FastDlTransferService.class);
        intent.setAction(ACTION_DELETE_TASK);
        intent.putExtra(EXTRA_TASK_ID, taskId);
        try {
            context.startService(intent);
        } catch (IllegalStateException bgRestricted) {
            DownloadRepository.get(context).deleteTask(taskId, true);
        }
    }

    public static void resumeDownload(Context context, String taskId) {
        Intent intent = new Intent(context, FastDlTransferService.class);
        intent.setAction(ACTION_RESUME_TASK);
        intent.putExtra(EXTRA_TASK_ID, taskId);
        startCompat(context, intent);
    }

    private static void startCompat(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        repo = DownloadRepository.get(this);
        notifManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        ensureNotificationChannel();
        registerNetworkRecoveryCallback();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        updateAggregateNotification(true);
        if (intent == null || intent.getAction() == null) {
            stopIfIdle();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();

        if (ACTION_START_BATCH.equals(action)) {
            ArrayList<String> ids = intent.getStringArrayListExtra(EXTRA_TASK_IDS);
            if (ids != null) {
                for (String id : ids) {
                    enqueueIfNeeded(id);
                }
            }
            scheduleNextFromQueue();
            return START_NOT_STICKY;
        }

        String taskId = intent.getStringExtra(EXTRA_TASK_ID);
        if (taskId == null) {
            stopIfIdle();
            return START_NOT_STICKY;
        }

        if (ACTION_PAUSE_TASK.equals(action)) {
            pendingQueue.remove(taskId);
            TransferControl ctrl = activeControls.get(taskId);
            if (ctrl != null) {
                ctrl.paused.set(true);
                if (YoutubeDlEngine.isInitialized()) {
                    YoutubeDL.getInstance().destroyProcessById(taskId);
                }
            } else {
                DownloadTaskItem item = repo.findById(taskId);
                if (item != null && item.status == DownloadTaskItem.Status.RUNNING) {
                    item.status = DownloadTaskItem.Status.INTERRUPTED;
                    item.queuedWaiting = false;
                    item.speedBytesPerSec = 0;
                    item.failureReason = getString(R.string.status_paused);
                    repo.upsertTask(item, true);
                }
                scheduleNextFromQueue();
                stopIfIdle();
            }
        } else if (ACTION_DELETE_TASK.equals(action)) {
            pendingQueue.remove(taskId);
            TransferControl ctrl = activeControls.get(taskId);
            if (ctrl != null) {
                ctrl.deleted.set(true);
                if (YoutubeDlEngine.isInitialized()) {
                    YoutubeDL.getInstance().destroyProcessById(taskId);
                }
            }
            repo.deleteTask(taskId, true);
            scheduleNextFromQueue();
            stopIfIdle();
        } else if (ACTION_START_TASK.equals(action) || ACTION_RESUME_TASK.equals(action)) {
            enqueueIfNeeded(taskId);
            scheduleNextFromQueue();
        }
        return START_NOT_STICKY;
    }

    private void enqueueIfNeeded(String taskId) {
        DownloadTaskItem item = repo.findById(taskId);
        if (item == null || activeControls.containsKey(taskId) || pendingQueue.contains(taskId)) return;
        item.status = DownloadTaskItem.Status.RUNNING;
        item.queuedWaiting = true;
        item.failureReason = null;
        repo.upsertTask(item, true);
        pendingQueue.offer(taskId);
    }

    private synchronized void scheduleNextFromQueue() {
        int limit = CorePreferences.resolveEffectiveConcurrency(this, isWifiActive());
        while (activeControls.size() < limit) {
            String nextId = pendingQueue.poll();
            if (nextId == null) break;
            DownloadTaskItem item = repo.findById(nextId);
            if (item == null || item.status != DownloadTaskItem.Status.RUNNING) continue;
            if (activeControls.containsKey(nextId)) continue;

            item.queuedWaiting = false;
            repo.upsertTask(item, true);

            TransferControl ctrl = new TransferControl();
            activeControls.put(nextId, ctrl);
            acquireLocks();
            transferPool.submit(() -> runTask(item, ctrl));
        }
        updateAggregateNotification(true);
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        pendingQueue.clear();
        for (Map.Entry<String, TransferControl> entry : activeControls.entrySet()) {
            entry.getValue().paused.set(true);
            if (YoutubeDlEngine.isInitialized()) {
                YoutubeDL.getInstance().destroyProcessById(entry.getKey());
            }
        }
        releaseLocks();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void runTask(DownloadTaskItem task, TransferControl ctrl) {
        try {
            int netPolicy = ShadowGatekeeper.checkNetworkPolicy(this);
            if (netPolicy != ShadowGatekeeper.NET_ALLOWED) {
                task.status = DownloadTaskItem.Status.INTERRUPTED;
                task.queuedWaiting = false;
                task.speedBytesPerSec = 0;
                task.failureReason = NETWORK_WAIT_PREFIX + " " + resolvePolicyMessage(netPolicy);
                repo.upsertTask(task, true);
                return;
            }

            // Lazily resolve playlist or URL-less queued tasks right when their queue slot becomes active
            if (task.lazyResolve || ((task.directStreamUrl == null || task.directStreamUrl.isEmpty())
                    && (task.ytDlpFormatExpr == null || task.ytDlpFormatExpr.isEmpty()))) {
                boolean resolved = MediaExtractionCoordinator.refreshStreamUrlsForTask(this, task);
                if (resolved) {
                    task.lazyResolve = false;
                    repo.upsertTask(task, true);
                }
            }

            File stagingDir = StorageOrganizer.getStagingDir(this, task.taskId);
            File cleanOutputFile = executeWithZeroFailRecovery(task, ctrl, stagingDir);

            if (ctrl.deleted.get()) {
                repo.deleteTask(task.taskId, true);
                return;
            }
            if (ctrl.paused.get()) {
                task.status = DownloadTaskItem.Status.INTERRUPTED;
                task.queuedWaiting = false;
                task.speedBytesPerSec = 0;
                if (task.failureReason == null || task.failureReason.isEmpty()) {
                    task.failureReason = getString(R.string.status_paused);
                }
                repo.upsertTask(task, true);
                return;
            }

            if (cleanOutputFile == null || !cleanOutputFile.exists() || cleanOutputFile.length() <= 0) {
                throw new IOException("No valid media file generated");
            }

            StorageOrganizer.SavedDestination saved = StorageOrganizer.publishCleanMediaFile(
                    this,
                    cleanOutputFile,
                    task.title,
                    task.extension,
                    task.mediaKind
            );
            StorageOrganizer.cleanupStagingDir(this, task.taskId);

            task.status = DownloadTaskItem.Status.COMPLETED;
            task.queuedWaiting = false;
            task.progressPercent = 100;
            task.downloadedBytes = cleanOutputFile.length();
            task.totalBytes = cleanOutputFile.length();
            task.speedBytesPerSec = 0;
            task.etaSeconds = 0;
            task.finalFilePath = saved.filePath;
            task.finalContentUri = saved.contentUri;
            task.failureReason = null;
            repo.upsertTask(task, true);
            showCompletionNotification(task);
        } catch (PausedOrDeletedException pde) {
            if (ctrl.deleted.get()) {
                repo.deleteTask(task.taskId, true);
            } else {
                task.status = DownloadTaskItem.Status.INTERRUPTED;
                task.queuedWaiting = false;
                task.speedBytesPerSec = 0;
                if (task.failureReason == null || task.failureReason.isEmpty()) {
                    task.failureReason = getString(R.string.status_paused);
                }
                repo.upsertTask(task, true);
            }
        } catch (Throwable err) {
            if (ctrl.deleted.get()) {
                repo.deleteTask(task.taskId, true);
            } else {
                task.status = DownloadTaskItem.Status.INTERRUPTED;
                task.queuedWaiting = false;
                task.speedBytesPerSec = 0;
                if (ctrl.paused.get()) {
                    if (task.failureReason == null || task.failureReason.isEmpty()) {
                        task.failureReason = getString(R.string.status_paused);
                    }
                } else {
                    String msg = err.getMessage() != null ? err.getMessage() : "Transfer failed";
                    if (ShadowGatekeeper.checkNetworkPolicy(this) != ShadowGatekeeper.NET_ALLOWED) {
                        task.failureReason = NETWORK_WAIT_PREFIX + " " + msg;
                    } else {
                        task.failureReason = msg;
                    }
                }
                repo.upsertTask(task, true);
            }
        } finally {
            activeControls.remove(task.taskId);
            scheduleNextFromQueue();
            stopIfIdle();
        }
    }

    private File executeWithZeroFailRecovery(DownloadTaskItem task, TransferControl ctrl, File stagingDir)
            throws Exception {
        if (task.isHls && task.directStreamUrl != null && !task.directStreamUrl.isEmpty()) {
            File hlsOut = new File(stagingDir, "hls_out." + (task.extension != null ? task.extension : "mp4"));
            if (YoutubeDlEngine.downloadHlsStream(this, task.directStreamUrl, hlsOut, task.httpReferer, task.httpUserAgent)) {
                return hlsOut;
            }
            return runYtDlpPath(task, ctrl, stagingDir);
        }

        if (task.directStreamUrl == null || task.directStreamUrl.isEmpty()) {
            return runYtDlpPath(task, ctrl, stagingDir);
        }

        int urlRefreshes = 0;
        int ioRetries = 0;

        while (true) {
            if (ctrl.paused.get() || ctrl.deleted.get()) {
                throw new PausedOrDeletedException();
            }
            try {
                return runFastSegmentedHttpPath(task, ctrl, stagingDir);
            } catch (PausedOrDeletedException pde) {
                throw pde;
            } catch (LocalProcessingException localErr) {
                // NEVER silently re-download via yt-dlp from 0% when local FFmpeg/muxing failed!
                throw localErr;
            } catch (SegmentedHttpDownloader.HttpStatusException hse) {
                // URL expired (HTTP 403/410/401) -> refresh fresh CDN stream URL & continue from exact .seg/byte offset!
                if ((hse.statusCode == 403 || hse.statusCode == 410 || hse.statusCode == 401) && urlRefreshes < 3) {
                    urlRefreshes++;
                    if (MediaExtractionCoordinator.refreshStreamUrlsForTask(this, task)) {
                        repo.upsertTask(task, false);
                        continue;
                    }
                }
                if (canFallbackToYtDlpWithoutWastingMb(task)) {
                    return runYtDlpPath(task, ctrl, stagingDir);
                }
                throw hse;
            } catch (Throwable netOrStreamErr) {
                int policy = ShadowGatekeeper.checkNetworkPolicy(this);
                if (policy != ShadowGatekeeper.NET_ALLOWED) {
                    task.failureReason = NETWORK_WAIT_PREFIX + " " + resolvePolicyMessage(policy);
                    throw netOrStreamErr instanceof Exception ? (Exception) netOrStreamErr : new IOException(netOrStreamErr);
                }
                if (ioRetries < 2) {
                    ioRetries++;
                    try {
                        Thread.sleep(ioRetries * 2000L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new PausedOrDeletedException();
                    }
                    continue;
                }
                // Stop silent 0% yt-dlp restarts when >=20% has already been downloaded!
                if (canFallbackToYtDlpWithoutWastingMb(task)) {
                    return runYtDlpPath(task, ctrl, stagingDir);
                }
                throw netOrStreamErr instanceof Exception ? (Exception) netOrStreamErr : new IOException(netOrStreamErr);
            }
        }
    }

    private boolean canFallbackToYtDlpWithoutWastingMb(DownloadTaskItem task) {
        if (task.totalBytes > 0 && task.downloadedBytes > 0) {
            long pct = (task.downloadedBytes * 100L) / task.totalBytes;
            if (pct >= 20L) {
                return false;
            }
        }
        return task.progressPercent < 20;
    }

    private File runFastSegmentedHttpPath(DownloadTaskItem task, TransferControl ctrl, File stagingDir)
            throws IOException, PausedOrDeletedException {
        if (task.transcodeAudio && task.mediaKind == MediaFormatOption.MediaKind.AUDIO) {
            File rawPart = new File(stagingDir, "raw_audio.part");
            task.tempFilePath = rawPart.getAbsolutePath();
            executeSegmentedSingle(task, ctrl, task.directStreamUrl, task.totalBytes, rawPart, 0, 88);
            File outFile = new File(stagingDir, "converted." + task.extension);
            boolean ok = YoutubeDlEngine.transcodeAudioLocally(
                    this, rawPart, outFile, task.extension, task.bitrateKbps
            );
            if (!ok) {
                throw new LocalProcessingException("Local audio conversion failed");
            }
            return outFile;
        }

        boolean hasPairedAudio = task.pairedAudioUrl != null && !task.pairedAudioUrl.isEmpty();
        if (!hasPairedAudio) {
            File partFile = new File(stagingDir, "stream." + task.extension + ".part");
            task.tempFilePath = partFile.getAbsolutePath();
            executeSegmentedSingle(task, ctrl, task.directStreamUrl, task.totalBytes, partFile, 0, 100);
            File finalTmp = new File(stagingDir, "ready." + task.extension);
            if (finalTmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                finalTmp.delete();
            }
            return partFile.renameTo(finalTmp) ? finalTmp : partFile;
        } else {
            // Adaptive Video + Audio downloaded IN PARALLEL with combined monotonic byte progress
            String vExt = ("webm".equalsIgnoreCase(task.extension) || "vp9".equalsIgnoreCase(task.codecFamily)) ? "webm" : "mp4";
            String aExt = (task.pairedAudioExt != null && !task.pairedAudioExt.isEmpty()) ? task.pairedAudioExt : "m4a";
            File videoPart = new File(stagingDir, "video_track." + vExt + ".part");
            File audioPart = new File(stagingDir, "audio_track." + aExt + ".part");
            task.tempFilePath = videoPart.getAbsolutePath();

            final AtomicLong vDone = new AtomicLong(0L);
            final AtomicLong vTotal = new AtomicLong(Math.max(0L, task.totalBytes));
            final AtomicLong aDone = new AtomicLong(0L);
            final AtomicLong aTotal = new AtomicLong(0L);
            final AtomicLong vSpeed = new AtomicLong(0L);
            final AtomicLong aSpeed = new AtomicLong(0L);

            SegmentedHttpDownloader.ControlFlag sharedCtrl = new SegmentedHttpDownloader.ControlFlag(ctrl.paused, ctrl.deleted);
            Runnable syncProgress = () -> {
                if (ctrl.deleted.get() || ctrl.paused.get()) return;
                long done = vDone.get() + aDone.get();
                long sumTotal = vTotal.get() + aTotal.get();
                long effTotal = sumTotal > 0 ? Math.max(task.totalBytes, sumTotal) : Math.max(task.totalBytes, done);
                int pct = effTotal > 0 ? (int) Math.min(95L, (done * 95L) / effTotal) : 0;
                long speed = vSpeed.get() + aSpeed.get();
                long eta = speed > 0 && effTotal > done ? (effTotal - done) / speed : -1L;

                repo.updateProgress(task.taskId, done, effTotal, pct, speed, eta);
                updateAggregateNotification(false);
            };

            Future<Void> vf = adaptiveChildPool.submit(() -> {
                SegmentedHttpDownloader.download(
                        this, task.directStreamUrl, videoPart, -1L, task.httpReferer, task.httpUserAgent,
                        sharedCtrl,
                        (done, total, speed, eta) -> {
                            vDone.set(done);
                            if (total > 0) vTotal.set(total);
                            vSpeed.set(speed);
                            syncProgress.run();
                        },
                        this::resolvePolicyMessage
                );
                return null;
            });

            Future<Void> af = adaptiveChildPool.submit(() -> {
                SegmentedHttpDownloader.download(
                        this, task.pairedAudioUrl, audioPart, -1L, task.httpReferer, task.httpUserAgent,
                        sharedCtrl,
                        (done, total, speed, eta) -> {
                            aDone.set(done);
                            if (total > 0) aTotal.set(total);
                            aSpeed.set(speed);
                            syncProgress.run();
                        },
                        this::resolvePolicyMessage
                );
                return null;
            });

            try {
                vf.get();
                af.get();
            } catch (InterruptedException ie) {
                vf.cancel(true);
                af.cancel(true);
                Thread.currentThread().interrupt();
                throw new PausedOrDeletedException();
            } catch (java.util.concurrent.ExecutionException ee) {
                vf.cancel(true);
                af.cancel(true);
                Throwable cause = ee.getCause();
                if (sharedCtrl.failureReason != null) task.failureReason = sharedCtrl.failureReason;
                if (cause instanceof SegmentedHttpDownloader.PausedOrCanceledException) throw new PausedOrDeletedException();
                if (cause instanceof IOException) throw (IOException) cause;
                throw new IOException(cause != null ? cause.getMessage() : "Parallel track download failed", cause);
            }

            // Clean H.264/MP4 + AAC/M4A mux via fast MediaMuxerHelper first; VP9/AV1/WebM/Opus goes straight to FFmpeg
            boolean mp4NativeEligible = "mp4".equals(vExt) && "m4a".equals(aExt)
                    && !"av1".equalsIgnoreCase(task.codecFamily) && !"vp9".equalsIgnoreCase(task.codecFamily);

            if (mp4NativeEligible) {
                File muxedMp4 = new File(stagingDir, "muxed.mp4");
                try {
                    MediaMuxerHelper.muxVideoAndAudio(videoPart, audioPart, muxedMp4);
                    if (muxedMp4.exists() && muxedMp4.length() > 0) {
                        task.extension = "mp4";
                        return muxedMp4;
                    }
                } catch (IOException ignored) {
                    // Fall through to local FFmpeg copy mux without re-downloading
                }
            }

            File smartMuxed = YoutubeDlEngine.muxVideoAndAudioSmart(
                    this, videoPart, audioPart, vExt, task.codecFamily, aExt, task.pairedAudioCodec, stagingDir
            );
            if (smartMuxed == null || !smartMuxed.exists() || smartMuxed.length() <= 0) {
                throw new LocalProcessingException("Local container muxing failed");
            }
            String outName = smartMuxed.getName().toLowerCase(Locale.US);
            if (outName.endsWith(".webm")) task.extension = "webm";
            else if (outName.endsWith(".mkv")) task.extension = "mkv";
            else task.extension = "mp4";
            return smartMuxed;
        }
    }

    private void executeSegmentedSingle(
            DownloadTaskItem task,
            TransferControl ctrl,
            String url,
            long knownTotalBytes,
            File targetFile,
            int pctStart,
            int pctEnd
    ) throws IOException, PausedOrDeletedException {
        SegmentedHttpDownloader.ControlFlag segCtrl = new SegmentedHttpDownloader.ControlFlag(ctrl.paused, ctrl.deleted);
        long probeKnown = (!task.transcodeAudio && pctEnd == 100) ? knownTotalBytes : -1L;

        try {
            SegmentedHttpDownloader.download(
                    this,
                    url,
                    targetFile,
                    probeKnown,
                    task.httpReferer,
                    task.httpUserAgent,
                    segCtrl,
                    (done, total, speedBps, etaSec) -> {
                        if (ctrl.deleted.get() || ctrl.paused.get()) return;
                        long effectiveTotal = total > 0 ? total : Math.max(task.totalBytes, done);
                        int rawPct = effectiveTotal > 0 ? (int) Math.min(100L, (done * 100L) / effectiveTotal) : 0;
                        int scaledPct = pctStart + ((rawPct * (pctEnd - pctStart)) / 100);

                        repo.updateProgress(task.taskId, done, (total > 0 && pctEnd == 100) ? total : task.totalBytes,
                                Math.min(99, scaledPct), speedBps, etaSec);
                        updateAggregateNotification(false);
                    },
                    this::resolvePolicyMessage
            );
        } catch (SegmentedHttpDownloader.PausedOrCanceledException pce) {
            if (segCtrl.failureReason != null) task.failureReason = segCtrl.failureReason;
            throw new PausedOrDeletedException();
        }
    }

    private File runYtDlpPath(DownloadTaskItem task, TransferControl ctrl, File stagingDir)
            throws Exception {
        YoutubeDlEngine.ensureInitialized(this);

        String ext = task.extension != null ? task.extension.toLowerCase(Locale.US) : "mp4";
        YoutubeDLRequest req = new YoutubeDLRequest(task.sourceUrl);
        req.addOption("--no-playlist");
        req.addOption("--no-warnings");
        req.addOption("--continue");
        req.addOption("--force-ipv4");
        req.addOption("--concurrent-fragments", "8");
        req.addOption("--http-chunk-size", "10M");
        req.addOption("--buffer-size", "64K");
        req.addOption("--retries", "15");
        req.addOption("--fragment-retries", "15");
        req.addOption("--socket-timeout", "30");
        req.addOption("-o", new File(stagingDir, "out.%(ext)s").getAbsolutePath());

        if (task.mediaKind == MediaFormatOption.MediaKind.AUDIO) {
            if ("mp3".equals(ext) || "wav".equals(ext) || "m4a".equals(ext)) {
                req.addOption("-x");
                req.addOption("--audio-format", ext);
                if ("mp3".equals(ext) && task.bitrateKbps > 0) {
                    req.addOption("--audio-quality", task.bitrateKbps + "K");
                }
            } else {
                req.addOption("-f", task.ytDlpFormatExpr != null ? task.ytDlpFormatExpr : "bestaudio/best");
            }
        } else {
            String expr = (task.ytDlpFormatExpr != null && !task.ytDlpFormatExpr.isEmpty())
                    ? task.ytDlpFormatExpr
                    : ("3gp".equals(ext)
                        ? "worst[ext=3gp]/bestvideo[height<=240]+bestaudio/best[height<=240]/worst"
                        : "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best");
            req.addOption("-f", expr);
            if ("mp4".equals(ext)) {
                req.addOption("--merge-output-format", "mp4");
            }
        }

        final long[] lastUpdateMs = {0L};
        YoutubeDL.getInstance().execute(req, task.taskId, (progress, etaInSeconds, line) -> {
            if (ctrl.deleted.get() || ctrl.paused.get()) {
                YoutubeDL.getInstance().destroyProcessById(task.taskId);
                return Unit.INSTANCE;
            }
            long now = System.currentTimeMillis();
            if (now - lastUpdateMs[0] >= 500L) {
                lastUpdateMs[0] = now;
                int netCheck = ShadowGatekeeper.checkNetworkPolicy(this);
                if (netCheck != ShadowGatekeeper.NET_ALLOWED) {
                    task.failureReason = NETWORK_WAIT_PREFIX + " " + resolvePolicyMessage(netCheck);
                    ctrl.paused.set(true);
                    YoutubeDL.getInstance().destroyProcessById(task.taskId);
                    return Unit.INSTANCE;
                }
                int pct = Math.max(0, Math.min(99, Math.round(progress)));
                long done = task.totalBytes > 0 ? (task.totalBytes * pct) / 100L : task.downloadedBytes;
                repo.updateProgress(task.taskId, done, task.totalBytes, pct, task.speedBytesPerSec, etaInSeconds);
                updateAggregateNotification(false);
            }
            return Unit.INSTANCE;
        });

        if (ctrl.deleted.get() || ctrl.paused.get()) {
            throw new PausedOrDeletedException();
        }

        File[] files = stagingDir.listFiles();
        File bestFile = null;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && !f.getName().endsWith(".part")
                        && !f.getName().endsWith(".ytdl")
                        && !f.getName().endsWith(".seg")
                        && !f.getName().endsWith(".tmp")) {
                    if (bestFile == null || f.length() > bestFile.length()) {
                        bestFile = f;
                    }
                }
            }
        }
        return bestFile;
    }

    private void registerNetworkRecoveryCallback() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            networkRecoveryCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    recoverNetworkInterruptedTasks();
                }

                @Override
                public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities caps) {
                    recoverNetworkInterruptedTasks();
                }
            };
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(), networkRecoveryCallback);
        } catch (Throwable ignored) {}
    }

    private void recoverNetworkInterruptedTasks() {
        if (ShadowGatekeeper.checkNetworkPolicy(this) != ShadowGatekeeper.NET_ALLOWED) return;
        List<DownloadTaskItem> waiting = repo.getInterruptedByReasonPrefix(NETWORK_WAIT_PREFIX);
        if (waiting.isEmpty()) return;
        for (DownloadTaskItem t : waiting) {
            enqueueIfNeeded(t.taskId);
        }
        scheduleNextFromQueue();
    }

    private String resolvePolicyMessage(int policyResult) {
        if (policyResult == ShadowGatekeeper.NET_WIFI_REQUIRED) {
            return getString(R.string.err_wifi_only);
        } else if (policyResult == ShadowGatekeeper.NET_CELLULAR_REQUIRED) {
            return getString(R.string.err_mobile_only);
        }
        return getString(R.string.err_no_internet);
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notifManager != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_TRANSFERS,
                    getString(R.string.notif_channel_downloads),
                    NotificationManager.IMPORTANCE_LOW
            );
            notifManager.createNotificationChannel(ch);
        }
    }

    private void updateAggregateNotification(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && (now - lastFgNotifMs) < 700L) return;
        lastFgNotifMs = now;

        int activeCount = activeControls.size();
        int queuedCount = pendingQueue.size();
        int avgPct = 0;
        String firstTitle = getString(R.string.app_name);
        if (activeCount > 0) {
            int sum = 0;
            int seen = 0;
            for (String id : activeControls.keySet()) {
                DownloadTaskItem t = repo.findById(id);
                if (t != null) {
                    if (seen == 0 && t.title != null) firstTitle = t.title;
                    sum += Math.max(0, t.progressPercent);
                    seen++;
                }
            }
            if (seen > 0) avgPct = sum / seen;
        }

        String title = activeCount <= 1 ? firstTitle : getString(R.string.app_name);
        String subtitle = activeCount > 0
                ? (avgPct + "% • " + activeCount + " active" + (queuedCount > 0 ? (" • " + queuedCount + " queued") : ""))
                : getString(R.string.download_in_progress);
        promoteToForeground(title, subtitle, avgPct, activeCount == 0);
    }

    private void promoteToForeground(String title, String subtitle, int progress, boolean indeterminate) {
        Intent openIntent = new Intent(this, ThreeDeltaActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 10, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification notif = new NotificationCompat.Builder(this, CHANNEL_TRANSFERS)
                .setSmallIcon(R.drawable.ic_fastdl_notif)
                .setContentTitle(title != null ? title : getString(R.string.app_name))
                .setContentText(subtitle)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress, indeterminate)
                .build();

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID_FG, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID_FG, notif);
            }
        } catch (Throwable ignored) {}
    }

    private void showCompletionNotification(DownloadTaskItem task) {
        if (notifManager == null) return;
        Intent openIntent = new Intent(this, ThreeDeltaActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 11, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification doneNotif = new NotificationCompat.Builder(this, CHANNEL_TRANSFERS)
                .setSmallIcon(R.drawable.ic_fastdl_notif)
                .setContentTitle(getString(R.string.download_complete))
                .setContentText(task.title + " (" + task.formatLabel + ")")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try {
            notifManager.notify((task.taskId.hashCode() & 0x7FFF) + 5000, doneNotif);
        } catch (Throwable ignored) {}
    }

    private boolean isWifiActive() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    private synchronized void acquireLocks() {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FastDL::TransferWake");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire(6 * 60 * 60 * 1000L);
            }
        } catch (Throwable ignored) {}
        try {
            if (wifiLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                if (wm != null) {
                    int mode = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                            ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                            : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                    wifiLock = wm.createWifiLock(mode, "FastDL::WifiTransfer");
                    wifiLock.setReferenceCounted(false);
                }
            }
            if (wifiLock != null && !wifiLock.isHeld()) {
                wifiLock.acquire();
            }
        } catch (Throwable ignored) {}
    }

    private synchronized void releaseLocks() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Throwable ignored) {}
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        } catch (Throwable ignored) {}
    }

    private void stopIfIdle() {
        if (activeControls.isEmpty() && pendingQueue.isEmpty()) {
            releaseLocks();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        try {
            if (networkRecoveryCallback != null) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(networkRecoveryCallback);
            }
        } catch (Throwable ignored) {}
        releaseLocks();
        super.onDestroy();
        transferPool.shutdownNow();
        adaptiveChildPool.shutdownNow();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static class PausedOrDeletedException extends Exception {}

    private static class LocalProcessingException extends IOException {
        LocalProcessingException(String msg) {
            super(msg);
        }
    }
}
