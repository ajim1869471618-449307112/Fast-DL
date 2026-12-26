package com.azim.fast.dl.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.engine.OkHttpClientProvider;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class SegmentedHttpDownloader {

    public interface ProgressCallback {
        void onProgress(long totalDone, long totalBytes, long speedBps, long etaSeconds);
    }

    public interface PolicyMessageResolver {
        String resolvePolicyMessage(int policyCode);
    }

    public static class ControlFlag {
        public final AtomicBoolean paused;
        public final AtomicBoolean deleted;
        public volatile String failureReason;

        public ControlFlag() {
            this(new AtomicBoolean(false), new AtomicBoolean(false));
        }

        public ControlFlag(AtomicBoolean sharedPaused, AtomicBoolean sharedDeleted) {
            this.paused = sharedPaused;
            this.deleted = sharedDeleted;
        }
    }

    public static class PausedOrCanceledException extends IOException {}

    public static class RangeUnsupportedException extends IOException {}

    public static class HttpStatusException extends IOException {
        public final int statusCode;

        public HttpStatusException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

    private static class SegmentState {
        long start;
        long end;
        long current;

        SegmentState() {}

        SegmentState(long start, long end, long current) {
            this.start = start;
            this.end = end;
            this.current = current;
        }
    }

    private static final long MIN_MULTIPART_BYTES = 2L * 1024L * 1024L;
    private static final int BUFFER_SIZE = 131072; // 128 KB per thread
    private static final long POLICY_CHECK_INTERVAL_MS = 1500L;
    private static final long SEG_DISK_FLUSH_INTERVAL_MS = 2500L;
    private static final Gson GSON = new Gson();

    private SegmentedHttpDownloader() {}

    public static void download(
            Context context,
            String url,
            File targetFile,
            long knownTotalBytes,
            String referer,
            String userAgent,
            ControlFlag ctrl,
            ProgressCallback callback,
            PolicyMessageResolver policyMsg
    ) throws IOException {
        OkHttpClient client = OkHttpClientProvider.get();
        File segFile = new File(targetFile.getAbsolutePath() + ".seg");
        String effectiveUa = (userAgent != null && !userAgent.isEmpty()) ? userAgent : OkHttpClientProvider.DESKTOP_UA;

        long totalLength = knownTotalBytes;
        boolean acceptRanges = knownTotalBytes >= MIN_MULTIPART_BYTES;

        // Skip extra Range: bytes=0-0 probe if extractor already supplied totalBytes > 0
        if (knownTotalBytes <= 0L) {
            Request.Builder probeBuilder = new Request.Builder()
                    .url(url)
                    .addHeader("User-Agent", effectiveUa)
                    .addHeader("Range", "bytes=0-0")
                    .get();
            if (referer != null && !referer.isEmpty()) {
                probeBuilder.addHeader("Referer", referer);
            }

            try (Response probeRes = client.newCall(probeBuilder.build()).execute()) {
                if (probeRes.code() == 403 || probeRes.code() == 410) {
                    throw new HttpStatusException(probeRes.code(), "HTTP " + probeRes.code());
                }
                if (probeRes.code() == 206) {
                    acceptRanges = true;
                    String cr = probeRes.header("Content-Range");
                    if (cr != null) {
                        int slash = cr.lastIndexOf('/');
                        if (slash >= 0 && slash + 1 < cr.length()) {
                            String totalStr = cr.substring(slash + 1).trim();
                            if (!"*".equals(totalStr)) {
                                try {
                                    totalLength = Long.parseLong(totalStr);
                                } catch (NumberFormatException ignored) {}
                            }
                        }
                    }
                } else if (probeRes.isSuccessful()) {
                    String ar = probeRes.header("Accept-Ranges");
                    acceptRanges = "bytes".equalsIgnoreCase(ar);
                    if (probeRes.body() != null && probeRes.body().contentLength() > 0) {
                        totalLength = probeRes.body().contentLength();
                    }
                }
            } catch (HttpStatusException hse) {
                throw hse;
            } catch (Throwable ignored) {}
        }

        if (acceptRanges && totalLength >= MIN_MULTIPART_BYTES) {
            try {
                downloadSegmented(context, client, url, targetFile, segFile, totalLength, referer, effectiveUa, ctrl, callback, policyMsg);
                if (segFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    segFile.delete();
                }
                return;
            } catch (RangeUnsupportedException rue) {
                // Server blocked/ignored HTTP Range; delete partial chunk table & fall seamlessly to single stream
                if (segFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    segFile.delete();
                }
                if (targetFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    targetFile.delete();
                }
                downloadSingleStream(context, client, url, targetFile, totalLength, false, referer, effectiveUa, ctrl, callback, policyMsg);
                return;
            }
        }

        downloadSingleStream(context, client, url, targetFile, totalLength, acceptRanges, referer, effectiveUa, ctrl, callback, policyMsg);
    }

    private static void downloadSegmented(
            Context context,
            OkHttpClient client,
            String url,
            File targetFile,
            File segFile,
            long totalLength,
            String referer,
            String userAgent,
            ControlFlag ctrl,
            ProgressCallback callback,
            PolicyMessageResolver policyMsg
    ) throws IOException {
        List<SegmentState> loaded = loadSegments(segFile, totalLength);
        final List<SegmentState> segments;
        if (loaded != null && !loaded.isEmpty()) {
            segments = loaded;
        } else {
            // Maximum speed: 8 threads on Wi-Fi, 6 threads on Mobile Data
            int threads = isWifiConnected(context) ? 8 : 6;
            long chunkSize = Math.max(512L * 1024L, totalLength / threads);
            segments = new ArrayList<>();
            long start = 0L;
            while (start < totalLength) {
                long end = Math.min(totalLength - 1L, start + chunkSize - 1L);
                if (segments.size() == threads - 1) {
                    end = totalLength - 1L;
                }
                segments.add(new SegmentState(start, end, start));
                start = end + 1L;
            }
            saveSegmentsAtomic(segFile, segments);
        }

        try (RandomAccessFile raf = new RandomAccessFile(targetFile, "rw")) {
            if (raf.length() != totalLength) {
                raf.setLength(totalLength);
            }
        }

        long initialDone = 0L;
        for (SegmentState s : segments) {
            initialDone += Math.max(0L, s.current - s.start);
        }

        final AtomicLong totalDone = new AtomicLong(initialDone);
        final AtomicLong lastTickTime = new AtomicLong(System.currentTimeMillis());
        final AtomicLong lastPolicyCheckMs = new AtomicLong(0L);
        final AtomicLong lastSegSaveMs = new AtomicLong(System.currentTimeMillis());
        final AtomicLong bytesSinceTick = new AtomicLong(0L);
        final AtomicLong emaBps = new AtomicLong(0L);
        final Object stateLock = new Object();

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, segments.size()));
        List<Future<Void>> futures = new ArrayList<>();

        for (final SegmentState seg : segments) {
            futures.add(pool.submit((Callable<Void>) () -> {
                if (seg.current > seg.end) return null;
                byte[] buf = new byte[BUFFER_SIZE];
                Request.Builder rb = new Request.Builder()
                        .url(url)
                        .addHeader("User-Agent", userAgent)
                        .addHeader("Range", "bytes=" + seg.current + "-" + seg.end)
                        .get();
                if (referer != null && !referer.isEmpty()) {
                    rb.addHeader("Referer", referer);
                }

                try (Response resp = client.newCall(rb.build()).execute()) {
                    int code = resp.code();
                    if (code == 403 || code == 410 || code == 401) {
                        throw new HttpStatusException(code, "HTTP " + code);
                    }
                    if (code == 416 || code == 405 || code == 501 || (code == 200 && seg.start > 0)) {
                        throw new RangeUnsupportedException();
                    }
                    if (code == 200 && seg.start == 0) {
                        // First chunk received HTTP 200 -> server ignored Range header
                        throw new RangeUnsupportedException();
                    }
                    if (code != 206) {
                        throw new HttpStatusException(code, "HTTP " + code);
                    }
                    ResponseBody body = resp.body();
                    if (body == null) throw new IOException("Empty stream body");

                    try (InputStream in = body.byteStream();
                         RandomAccessFile raf = new RandomAccessFile(targetFile, "rw")) {
                        raf.seek(seg.current);
                        long remaining = (seg.end - seg.current) + 1L;
                        while (remaining > 0) {
                            if (ctrl.deleted.get() || ctrl.paused.get()) {
                                saveSegmentsSync(segFile, segments, stateLock);
                                throw new PausedOrCanceledException();
                            }

                            long now = System.currentTimeMillis();
                            long prevPolicy = lastPolicyCheckMs.get();
                            if ((now - prevPolicy) >= POLICY_CHECK_INTERVAL_MS
                                    && lastPolicyCheckMs.compareAndSet(prevPolicy, now)) {
                                int policy = ShadowGatekeeper.checkNetworkPolicy(context);
                                if (policy != ShadowGatekeeper.NET_ALLOWED) {
                                    ctrl.failureReason = policyMsg.resolvePolicyMessage(policy);
                                    ctrl.paused.set(true);
                                    saveSegmentsSync(segFile, segments, stateLock);
                                    throw new PausedOrCanceledException();
                                }
                            }

                            int toRead = (int) Math.min(buf.length, remaining);
                            int n = in.read(buf, 0, toRead);
                            if (n == -1) break;

                            raf.write(buf, 0, n);
                            seg.current += n;
                            remaining -= n;

                            long doneNow = totalDone.addAndGet(n);
                            long deltaB = bytesSinceTick.addAndGet(n);
                            long tickNow = System.currentTimeMillis();
                            long prevT = lastTickTime.get();
                            long dt = tickNow - prevT;
                            if (dt >= 400L && lastTickTime.compareAndSet(prevT, tickNow)) {
                                long burst = bytesSinceTick.getAndSet(0L);
                                if (burst == 0L) burst = deltaB;
                                long[] metrics = NativeCoreBridge.computeTransferMetrics(
                                        doneNow, totalLength, burst, dt, emaBps.get()
                                );
                                emaBps.set(metrics[1]);
                                callback.onProgress(doneNow, totalLength, metrics[1], metrics[2]);
                            }

                            long prevSave = lastSegSaveMs.get();
                            if ((tickNow - prevSave) >= SEG_DISK_FLUSH_INTERVAL_MS
                                    && lastSegSaveMs.compareAndSet(prevSave, tickNow)) {
                                saveSegmentsSync(segFile, segments, stateLock);
                            }
                        }
                        saveSegmentsSync(segFile, segments, stateLock);
                    }
                }
                return null;
            }));
        }

        try {
            for (Future<Void> f : futures) {
                f.get();
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            saveSegmentsSync(segFile, segments, stateLock);
            throw new PausedOrCanceledException();
        } catch (ExecutionException ee) {
            saveSegmentsSync(segFile, segments, stateLock);
            Throwable cause = ee.getCause();
            if (cause instanceof PausedOrCanceledException) {
                throw (PausedOrCanceledException) cause;
            }
            if (cause instanceof RangeUnsupportedException) {
                throw (RangeUnsupportedException) cause;
            }
            if (cause instanceof HttpStatusException) {
                throw (HttpStatusException) cause;
            }
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException(cause != null ? cause.getMessage() : "Segmented transfer failed", cause);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void downloadSingleStream(
            Context context,
            OkHttpClient client,
            String url,
            File targetFile,
            long knownTotal,
            boolean acceptRanges,
            String referer,
            String userAgent,
            ControlFlag ctrl,
            ProgressCallback callback,
            PolicyMessageResolver policyMsg
    ) throws IOException {
        long existing = targetFile.exists() ? targetFile.length() : 0L;
        Request.Builder rb = new Request.Builder()
                .url(url)
                .addHeader("User-Agent", userAgent);
        if (referer != null && !referer.isEmpty()) {
            rb.addHeader("Referer", referer);
        }
        if (existing > 0 && acceptRanges) {
            rb.addHeader("Range", "bytes=" + existing + "-");
        }

        try (Response resp = client.newCall(rb.build()).execute()) {
            int code = resp.code();
            if (code == 416 && existing > 0) return;
            if (code == 403 || code == 410 || code == 401) {
                throw new HttpStatusException(code, "HTTP " + code);
            }
            if (!resp.isSuccessful()) throw new HttpStatusException(code, "HTTP " + code);
            boolean append = (code == 206 && existing > 0);
            if (!append) existing = 0L;

            ResponseBody body = resp.body();
            if (body == null) throw new IOException("Empty response body");
            long contentLen = body.contentLength();
            long total = contentLen > 0 ? (existing + contentLen) : knownTotal;

            long done = existing;
            long lastTick = System.currentTimeMillis();
            long lastPolicyCheck = 0L;
            long deltaB = 0L;
            long ema = 0L;

            byte[] buf = new byte[BUFFER_SIZE];
            try (InputStream in = body.byteStream();
                 FileOutputStream fos = new FileOutputStream(targetFile, append)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (ctrl.deleted.get() || ctrl.paused.get()) {
                        fos.flush();
                        throw new PausedOrCanceledException();
                    }
                    long now = System.currentTimeMillis();
                    if ((now - lastPolicyCheck) >= POLICY_CHECK_INTERVAL_MS) {
                        lastPolicyCheck = now;
                        int policy = ShadowGatekeeper.checkNetworkPolicy(context);
                        if (policy != ShadowGatekeeper.NET_ALLOWED) {
                            fos.flush();
                            ctrl.failureReason = policyMsg.resolvePolicyMessage(policy);
                            ctrl.paused.set(true);
                            throw new PausedOrCanceledException();
                        }
                    }

                    fos.write(buf, 0, n);
                    done += n;
                    deltaB += n;

                    long dt = now - lastTick;
                    if (dt >= 400L) {
                        long[] m = NativeCoreBridge.computeTransferMetrics(done, Math.max(total, done), deltaB, dt, ema);
                        ema = m[1];
                        callback.onProgress(done, total, ema, m[2]);
                        lastTick = now;
                        deltaB = 0L;
                    }
                }
                fos.flush();
            }
        }
    }

    private static List<SegmentState> loadSegments(File segFile, long expectedTotal) {
        if (!segFile.exists()) return null;
        try (FileReader fr = new FileReader(segFile)) {
            Type t = new TypeToken<ArrayList<SegmentState>>() {}.getType();
            List<SegmentState> list = GSON.fromJson(fr, t);
            if (list == null || list.isEmpty()) return null;
            long maxEnd = 0L;
            for (SegmentState s : list) {
                if (s.end > maxEnd) maxEnd = s.end;
            }
            if (maxEnd + 1L != expectedTotal) return null;
            return list;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void saveSegmentsSync(File segFile, List<SegmentState> segments, Object lock) {
        synchronized (lock) {
            saveSegmentsAtomic(segFile, segments);
        }
    }

    private static void saveSegmentsAtomic(File segFile, List<SegmentState> segments) {
        File tmp = new File(segFile.getAbsolutePath() + ".tmp");
        try (FileWriter fw = new FileWriter(tmp, false)) {
            GSON.toJson(segments, fw);
            fw.flush();
            if (!tmp.renameTo(segFile)) {
                try (FileWriter fw2 = new FileWriter(segFile, false)) {
                    GSON.toJson(segments, fw2);
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        } catch (Throwable ignored) {}
    }

    private static boolean isWifiConnected(Context context) {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }
}
