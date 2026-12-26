package com.azim.fast.dl;

import android.app.Application;
import com.azim.fast.dl.b6h.mirror.MirrorShield;
import com.azim.fast.dl.engine.NewPipeExtractionEngine;
import com.azim.fast.dl.w5q.core.AppExecutors;
import com.azim.fast.dl.w5q.core.CorePreferences;

public class FastDlApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CorePreferences.applySavedLocale(this);
        CorePreferences.clearStaleUpdateLockIfCurrent(this);
        MirrorShield.evaluateRuntimeState(this);

        // Only lightweight NewPipe initialization runs eagerly; heavy YoutubeDL + FFmpeg are strictly Lazy Init
        AppExecutors.network().execute(() -> {
            try {
                NewPipeExtractionEngine.ensureInit();
            } catch (Throwable ignored) {}
        });
    }
}
