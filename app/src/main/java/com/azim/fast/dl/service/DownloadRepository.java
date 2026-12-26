package com.azim.fast.dl.service;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.w5q.core.AppExecutors;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DownloadRepository {

    public static final String ACTION_TRANSFERS_UPDATED = "com.azim.fast.dl.ACTION_TRANSFERS_UPDATED";
    private static final String STORE_FILE = "fastdl_transfers.json";
    private static final long BROADCAST_THROTTLE_MS = 500L;
    private static final long DISK_FLUSH_THROTTLE_MS = 3000L;

    private static volatile DownloadRepository sInstance;
    private final Context appContext;
    private final Gson gson = new Gson();
    private final Object lock = new Object();
    private final Object diskWriteLock = new Object();
    private final List<DownloadTaskItem> tasks = new ArrayList<>();
    private final Map<String, DownloadTaskItem> taskIndex = new HashMap<>();

    private volatile long lastBroadcastMs = 0L;
    private volatile long lastDiskFlushMs = 0L;
    private volatile boolean diskFlushPending = false;

    private DownloadRepository(Context context) {
        this.appContext = context.getApplicationContext();
        loadFromDisk();
    }

    public static DownloadRepository get(Context context) {
        if (sInstance == null) {
            synchronized (DownloadRepository.class) {
                if (sInstance == null) {
                    sInstance = new DownloadRepository(context);
                }
            }
        }
        return sInstance;
    }

    private void loadFromDisk() {
        synchronized (lock) {
            File f = new File(appContext.getFilesDir(), STORE_FILE);
            if (!f.exists()) return;
            try (FileReader reader = new FileReader(f)) {
                Type type = new TypeToken<ArrayList<DownloadTaskItem>>() {}.getType();
                List<DownloadTaskItem> loaded = gson.fromJson(reader, type);
                tasks.clear();
                taskIndex.clear();
                if (loaded != null) {
                    for (DownloadTaskItem item : loaded) {
                        if (item == null || item.taskId == null) continue;
                        if (item.status == DownloadTaskItem.Status.RUNNING) {
                            item.status = DownloadTaskItem.Status.INTERRUPTED;
                            item.queuedWaiting = false;
                            item.speedBytesPerSec = 0;
                            if (item.failureReason == null || item.failureReason.isEmpty()) {
                                item.failureReason = "Paused";
                            }
                        }
                        tasks.add(item);
                        taskIndex.put(item.taskId, item);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private void writeAtomicSnapshot(List<DownloadTaskItem> snapshot) {
        synchronized (diskWriteLock) {
            File dir = appContext.getFilesDir();
            File tmp = new File(dir, STORE_FILE + ".tmp");
            File dst = new File(dir, STORE_FILE);
            try (FileWriter writer = new FileWriter(tmp, false)) {
                gson.toJson(snapshot, writer);
                writer.flush();
                if (!tmp.renameTo(dst)) {
                    // Fallback direct overwrite if rename rejected on exotic FS
                    try (FileWriter direct = new FileWriter(dst, false)) {
                        gson.toJson(snapshot, direct);
                        direct.flush();
                    }
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
            } catch (Throwable ignored) {}
        }
    }

    private List<DownloadTaskItem> buildDiskSnapshotLocked() {
        List<DownloadTaskItem> snap = new ArrayList<>(tasks.size());
        for (DownloadTaskItem t : tasks) {
            snap.add(copyItem(t));
        }
        return snap;
    }

    private void scheduleThrottledDiskFlush() {
        long now = System.currentTimeMillis();
        if (diskFlushPending || (now - lastDiskFlushMs) < DISK_FLUSH_THROTTLE_MS) {
            return;
        }
        diskFlushPending = true;
        AppExecutors.disk().execute(() -> {
            List<DownloadTaskItem> snap;
            synchronized (lock) {
                diskFlushPending = false;
                lastDiskFlushMs = System.currentTimeMillis();
                snap = buildDiskSnapshotLocked();
            }
            writeAtomicSnapshot(snap);
        });
    }

    private void flushDiskNowAsync() {
        List<DownloadTaskItem> snap;
        synchronized (lock) {
            lastDiskFlushMs = System.currentTimeMillis();
            diskFlushPending = false;
            snap = buildDiskSnapshotLocked();
        }
        AppExecutors.disk().execute(() -> writeAtomicSnapshot(snap));
    }

    public void notifyListeners() {
        lastBroadcastMs = System.currentTimeMillis();
        Intent i = new Intent(ACTION_TRANSFERS_UPDATED);
        i.setPackage(appContext.getPackageName());
        appContext.sendBroadcast(i);
    }

    private void notifyListenersThrottled() {
        long now = System.currentTimeMillis();
        if ((now - lastBroadcastMs) >= BROADCAST_THROTTLE_MS) {
            notifyListeners();
        }
    }

    /**
     * High-frequency in-memory progress update: NO immediate disk write.
     * UI broadcasts throttled to 500ms; disk snapshots throttled to 3000ms off-thread.
     */
    public void updateProgress(
            String taskId,
            long doneBytes,
            long totalBytes,
            int pct,
            long speedBps,
            long etaSeconds
    ) {
        if (taskId == null) return;
        synchronized (lock) {
            DownloadTaskItem item = taskIndex.get(taskId);
            if (item == null || item.status != DownloadTaskItem.Status.RUNNING) return;
            item.downloadedBytes = doneBytes;
            if (totalBytes > 0) item.totalBytes = totalBytes;
            item.progressPercent = pct;
            item.speedBytesPerSec = speedBps;
            item.etaSeconds = etaSeconds;
            item.updatedAtMs = System.currentTimeMillis();
        }
        notifyListenersThrottled();
        scheduleThrottledDiskFlush();
    }

    /**
     * State transition upsert (START/PAUSE/COMPLETE/FAIL): writes atomic disk snapshot and broadcasts immediately.
     */
    public void upsertTask(DownloadTaskItem item, boolean broadcast) {
        if (item == null || item.taskId == null) return;
        synchronized (lock) {
            item.updatedAtMs = System.currentTimeMillis();
            DownloadTaskItem existing = taskIndex.get(item.taskId);
            if (existing != null && existing != item) {
                int idx = tasks.indexOf(existing);
                if (idx >= 0) tasks.set(idx, item);
                else tasks.add(0, item);
            } else if (existing == null) {
                tasks.add(0, item);
            }
            taskIndex.put(item.taskId, item);
        }
        flushDiskNowAsync();
        if (broadcast) notifyListeners();
    }

    /**
     * Single-lock O(1)-flush batch insert for queuing hundreds/thousands of playlist items without UI hang.
     */
    public void upsertBatch(List<DownloadTaskItem> batchItems, boolean broadcast) {
        if (batchItems == null || batchItems.isEmpty()) return;
        long now = System.currentTimeMillis();
        synchronized (lock) {
            for (int i = batchItems.size() - 1; i >= 0; i--) {
                DownloadTaskItem item = batchItems.get(i);
                if (item == null || item.taskId == null) continue;
                item.updatedAtMs = now;
                DownloadTaskItem existing = taskIndex.get(item.taskId);
                if (existing != null) {
                    int idx = tasks.indexOf(existing);
                    if (idx >= 0) tasks.set(idx, item);
                } else {
                    tasks.add(0, item);
                }
                taskIndex.put(item.taskId, item);
            }
        }
        flushDiskNowAsync();
        if (broadcast) notifyListeners();
    }

    public DownloadTaskItem findById(String taskId) {
        if (taskId == null) return null;
        synchronized (lock) {
            return taskIndex.get(taskId);
        }
    }

    public List<DownloadTaskItem> getByStatus(DownloadTaskItem.Status status) {
        synchronized (lock) {
            List<DownloadTaskItem> out = new ArrayList<>();
            for (DownloadTaskItem t : tasks) {
                if (t.status == status) {
                    out.add(copyItem(t));
                }
            }
            Collections.sort(out, (a, b) -> Long.compare(b.createdAtMs, a.createdAtMs));
            return out;
        }
    }

    public int countByStatus(DownloadTaskItem.Status status) {
        synchronized (lock) {
            int c = 0;
            for (DownloadTaskItem t : tasks) {
                if (t.status == status) c++;
            }
            return c;
        }
    }

    public List<DownloadTaskItem> getInterruptedByReasonPrefix(String prefix) {
        synchronized (lock) {
            List<DownloadTaskItem> out = new ArrayList<>();
            for (DownloadTaskItem t : tasks) {
                if (t.status == DownloadTaskItem.Status.INTERRUPTED
                        && t.failureReason != null
                        && t.failureReason.startsWith(prefix)) {
                    out.add(t);
                }
            }
            return out;
        }
    }

    public void deleteTask(String taskId, boolean deleteSavedFile) {
        DownloadTaskItem removed;
        synchronized (lock) {
            removed = taskIndex.remove(taskId);
            if (removed != null) {
                tasks.remove(removed);
            }
        }
        flushDiskNowAsync();
        StorageOrganizer.cleanupStagingDir(appContext, taskId);
        if (deleteSavedFile && removed != null) {
            deleteBackedFiles(removed);
        }
        notifyListeners();
    }

    public int clearCompletedHistory(boolean deleteSavedFiles) {
        List<DownloadTaskItem> removedList = new ArrayList<>();
        synchronized (lock) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                if (tasks.get(i).status == DownloadTaskItem.Status.COMPLETED) {
                    DownloadTaskItem r = tasks.remove(i);
                    taskIndex.remove(r.taskId);
                    removedList.add(r);
                }
            }
        }
        flushDiskNowAsync();
        if (deleteSavedFiles) {
            for (DownloadTaskItem r : removedList) {
                deleteBackedFiles(r);
            }
        }
        notifyListeners();
        return removedList.size();
    }

    private void deleteBackedFiles(DownloadTaskItem item) {
        if (item.finalFilePath != null) {
            File f = new File(item.finalFilePath);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        if (item.finalContentUri != null) {
            try {
                appContext.getContentResolver().delete(Uri.parse(item.finalContentUri), null, null);
            } catch (Throwable ignored) {}
        }
    }

    private static DownloadTaskItem copyItem(DownloadTaskItem src) {
        DownloadTaskItem c = new DownloadTaskItem();
        c.taskId = src.taskId;
        c.sourceUrl = src.sourceUrl;
        c.title = src.title;
        c.thumbnailUrl = src.thumbnailUrl;
        c.platformName = src.platformName;
        c.mediaKind = src.mediaKind;
        c.formatLabel = src.formatLabel;
        c.extension = src.extension;
        c.heightPx = src.heightPx;
        c.fps = src.fps;
        c.codecFamily = src.codecFamily;
        c.resolutionTag = src.resolutionTag;
        c.audioLanguage = src.audioLanguage;
        c.pairedAudioExt = src.pairedAudioExt;
        c.pairedAudioCodec = src.pairedAudioCodec;
        c.directStreamUrl = src.directStreamUrl;
        c.pairedAudioUrl = src.pairedAudioUrl;
        c.ytDlpFormatExpr = src.ytDlpFormatExpr;
        c.transcodeAudio = src.transcodeAudio;
        c.isHls = src.isHls;
        c.lazyResolve = src.lazyResolve;
        c.httpReferer = src.httpReferer;
        c.httpUserAgent = src.httpUserAgent;
        c.bitrateKbps = src.bitrateKbps;
        c.engineSource = src.engineSource;
        c.batchGroupId = src.batchGroupId;
        c.status = src.status;
        c.queuedWaiting = src.queuedWaiting;
        c.progressPercent = src.progressPercent;
        c.downloadedBytes = src.downloadedBytes;
        c.totalBytes = src.totalBytes;
        c.speedBytesPerSec = src.speedBytesPerSec;
        c.etaSeconds = src.etaSeconds;
        c.tempFilePath = src.tempFilePath;
        c.finalFilePath = src.finalFilePath;
        c.finalContentUri = src.finalContentUri;
        c.failureReason = src.failureReason;
        c.createdAtMs = src.createdAtMs;
        c.updatedAtMs = src.updatedAtMs;
        return c;
    }
}
