package com.azim.fast.dl.q0x;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.animation.LinearInterpolator;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.MainActivity;
import com.azim.fast.dl.R;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.AppExecutors;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.z8c.SixGateActivity;

public class ZeroAlphaActivity extends AppCompatActivity {

    private static final long SPLASH_DURATION_MS = 1200L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ValueAnimator progressAnim;
    private boolean navigated = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_zero_alpha);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.splash_root));

        TextView tvVersion = findViewById(R.id.tv_splash_version);
        TextView tvDev = findViewById(R.id.tv_splash_developer);
        TextView tvPowered = findViewById(R.id.tv_splash_powered);
        ProgressBar pb = findViewById(R.id.splash_progress);

        tvVersion.setText(BuildConfig.VERSION_NAME);
        tvDev.setText(NativeCoreBridge.getDeveloperCredit());
        tvPowered.setText(NativeCoreBridge.getPoweredByCredit());

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                // Ignore back press during brief 1.2s splash
            }
        });

        // Pre-check GitHub update quietly (respecting 6h cooldown cache)
        AppExecutors.network().execute(() -> {
            try {
                GitHubUpdateChecker.checkForUpdates(getApplicationContext());
            } catch (Throwable ignored) {}
        });

        progressAnim = ValueAnimator.ofInt(0, 100);
        progressAnim.setDuration(SPLASH_DURATION_MS);
        progressAnim.setInterpolator(new LinearInterpolator());
        progressAnim.addUpdateListener(anim -> pb.setProgress((Integer) anim.getAnimatedValue()));
        progressAnim.start();

        handler.postDelayed(this::proceedNext, SPLASH_DURATION_MS);
    }

    private void proceedNext() {
        if (navigated || isFinishing() || isDestroyed()) return;
        navigated = true;

        Intent next;
        if (ShadowGatekeeper.isUpdateLocked(this)) {
            next = new Intent(this, SixGateActivity.class);
        } else {
            next = new Intent(this, MainActivity.class);
        }
        startActivity(next);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (progressAnim != null) progressAnim.cancel();
        super.onDestroy();
    }
}
