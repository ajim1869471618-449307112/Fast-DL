package com.azim.fast.dl.w5q.core;

import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Shared bounded thread pools preventing single-thread Executor leaks across Activities and helpers.
 */
public final class AppExecutors {

    private static final ExecutorService NETWORK_POOL = new ThreadPoolExecutor(
            2, 6, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(128)
    );

    private static final ExecutorService EXTRACTION_POOL = new ThreadPoolExecutor(
            2, 6, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(128)
    );

    private static final ExecutorService DISK_EXECUTOR = new ThreadPoolExecutor(
            1, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(256)
    );

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private AppExecutors() {}

    public static ExecutorService network() {
        return NETWORK_POOL;
    }

    public static ExecutorService extraction() {
        return EXTRACTION_POOL;
    }

    public static ExecutorService disk() {
        return DISK_EXECUTOR;
    }

    public static Handler main() {
        return MAIN_HANDLER;
    }

    public static void runOnUi(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run();
        } else {
            MAIN_HANDLER.post(action);
        }
    }
}
