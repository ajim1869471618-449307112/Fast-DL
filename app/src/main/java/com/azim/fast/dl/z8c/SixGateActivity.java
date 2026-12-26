package com.azim.fast.dl.z8c;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.R;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.engine.OkHttpClientProvider;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.UpdateDescriptor;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.google.android.material.button.MaterialButton;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.Executors;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class SixGateActivity extends AppCompatActivity {

    private ProgressBar pbDownload;
    private TextView tvProgress;
    private View layoutProgress;
    private MaterialButton btnDownload;
    private MaterialButton btnInstall;
    private File downloadedApkFile;
    private volatile boolean isDownloading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_six_gate);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.update_gate_root));

        TextView tvVerPair = findViewById(R.id.tv_gate_version_pair);
        TextView tvChangelog = findViewById(R.id.tv_gate_changelog);
        layoutProgress = findViewById(R.id.layout_gate_progress);
        pbDownload = findViewById(R.id.pb_gate_download);
        tvProgress = findViewById(R.id.tv_gate_progress_text);
        btnDownload = findViewById(R.id.btn_gate_download);
        btnInstall = findViewById(R.id.btn_gate_install);

        String remoteVer = CorePreferences.getPendingVersionName(this);
        if (remoteVer.isEmpty()) remoteVer = "Latest";
        long sz = CorePreferences.getPendingSizeBytes(this);
        String sizeLabel = sz > 0 ? (" • " + DownloadTaskItem.formatMb(sz)) : "";
        tvVerPair.setText(BuildConfig.VERSION_NAME + "  →  " + remoteVer + sizeLabel);

        String log = GitHubUpdateChecker.formatChangelogBullets(CorePreferences.getPendingChangelog(this));
        tvChangelog.setText(log.isEmpty() ? getString(R.string.mandatory_update_desc) : log);

        btnDownload.setOnClickListener(v -> startUpdateDownload());
        btnInstall.setOnClickListener(v -> launchPackageInstaller());
        findViewById(R.id.btn_gate_not_now).setOnClickListener(v -> enforceMandatoryLoop());

        // Block Back button completely when update is mandatory
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                enforceMandatoryLoop();
            }
        });
    }

    private void enforceMandatoryLoop() {
        new AlertDialog.Builder(this)
                .setCancelable(false)
                .setTitle(R.string.new_version_available)
                .setMessage(R.string.mandatory_update_blocked)
                .setPositiveButton(R.string.download_update, (d, w) -> {
                    d.dismiss();
                    if (downloadedApkFile != null && downloadedApkFile.exists()) {
                        launchPackageInstaller();
                    } else if (!isDownloading) {
                        startUpdateDownload();
                    }
                })
                .show();
    }

    private void startUpdateDownload() {
        if (isDownloading) return;
        String apkUrl = CorePreferences.getPendingApkUrl(this);
        if (apkUrl.isEmpty()) {
            // Re-fetch metadata from GitHub before failing
            com.azim.fast.dl.w5q.core.AppExecutors.network().execute(() -> {
                UpdateDescriptor desc = GitHubUpdateChecker.checkForUpdatesForce(getApplicationContext());
                runOnUiThread(() -> {
                    if (desc != null && desc.apkDownloadUrl != null && !desc.apkDownloadUrl.isEmpty()) {
                        String refreshedLog = GitHubUpdateChecker.formatChangelogBullets(desc.changelog);
                        TextView tvCl = findViewById(R.id.tv_gate_changelog);
                        if (tvCl != null && !refreshedLog.isEmpty()) {
                            tvCl.setText(refreshedLog);
                        }
                        beginDownloadInternal(desc.apkDownloadUrl, desc.sha256);
                    } else {
                        Toast.makeText(this, R.string.update_check_failed, Toast.LENGTH_SHORT).show();
                    }
                });
            });
            return;
        }
        beginDownloadInternal(apkUrl, CorePreferences.getPendingSha256(this));
    }

    private void beginDownloadInternal(String apkUrl, String expectedSha256) {
        isDownloading = true;
        btnDownload.setEnabled(false);
        btnInstall.setVisibility(View.GONE);
        layoutProgress.setVisibility(View.VISIBLE);
        pbDownload.setProgress(0);

        com.azim.fast.dl.w5q.core.AppExecutors.network().execute(() -> {
            try {
                File dir = new File(getExternalFilesDir("updates"), "");
                if (!dir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                }
                File outFile = new File(dir, "FastDL-update.apk");
                if (outFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }

                Request req = new Request.Builder()
                        .url(apkUrl)
                        .addHeader("User-Agent", "FastDL-Updater/" + BuildConfig.VERSION_NAME)
                        .get()
                        .build();

                try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new Exception("HTTP " + resp.code());
                    }
                    ResponseBody body = resp.body();
                    long total = Math.max(body.contentLength(), CorePreferences.getPendingSizeBytes(this));
                    long done = 0L;
                    long lastUi = 0L;
                    byte[] buf = new byte[32768];
                    try (InputStream in = body.byteStream();
                         FileOutputStream fos = new FileOutputStream(outFile)) {
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                            done += n;
                            long now = System.currentTimeMillis();
                            if (now - lastUi >= 200L) {
                                lastUi = now;
                                long dSnap = done;
                                int pct = total > 0 ? (int) Math.min(99L, (dSnap * 100L) / total) : 0;
                                runOnUiThread(() -> {
                                    pbDownload.setProgress(pct);
                                    tvProgress.setText(getString(R.string.downloading_update, pct, DownloadTaskItem.formatMb(dSnap)));
                                });
                            }
                        }
                        fos.flush();
                    }
                }

                if (expectedSha256 != null && !expectedSha256.trim().isEmpty()) {
                    String actual = NativeCoreBridge.sha256File(outFile.getAbsolutePath());
                    if (!actual.equalsIgnoreCase(expectedSha256.trim())) {
                        //noinspection ResultOfMethodCallIgnored
                        outFile.delete();
                        throw new Exception(getString(R.string.sha256_mismatch));
                    }
                }

                downloadedApkFile = outFile;
                runOnUiThread(() -> {
                    isDownloading = false;
                    pbDownload.setProgress(100);
                    tvProgress.setText("100% • " + DownloadTaskItem.formatMb(downloadedApkFile.length()));
                    btnDownload.setEnabled(true);
                    btnInstall.setVisibility(View.VISIBLE);
                    launchPackageInstaller();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    isDownloading = false;
                    btnDownload.setEnabled(true);
                    Toast.makeText(this, t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void launchPackageInstaller() {
        if (downloadedApkFile == null || !downloadedApkFile.exists()) {
            startUpdateDownload();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, R.string.install_permission_needed, Toast.LENGTH_LONG).show();
            Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            permIntent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(permIntent);
            return;
        }

        Uri apkUri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                downloadedApkFile
        );
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(install);
    }
}
