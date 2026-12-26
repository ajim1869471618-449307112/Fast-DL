package com.azim.fast.dl.w5q.core;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.R;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.concurrent.Executors;

public final class AppShareHelper {

    private AppShareHelper() {}

    public static void showShareOptionsDialog(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        String[] options = new String[]{
                activity.getString(R.string.share_apk_file),
                activity.getString(R.string.share_app_link)
        };
        new AlertDialog.Builder(activity)
                .setTitle(R.string.share_app_friend)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        shareApkFile(activity);
                    } else {
                        shareDownloadLink(activity);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    public static void shareApkFile(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        String sourceApk = activity.getApplicationInfo().sourceDir;
        if (sourceApk == null || sourceApk.isEmpty()) {
            shareDownloadLink(activity);
            return;
        }
        Toast.makeText(activity, R.string.share_preparing_apk, Toast.LENGTH_SHORT).show();
        AppExecutors.disk().execute(() -> {
            File srcFile = new File(sourceApk);
            File shareDir = new File(activity.getCacheDir(), "share");
            if (!shareDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                shareDir.mkdirs();
            }
            String safeVer = BuildConfig.VERSION_NAME.replaceAll("[^A-Za-z0-9._-]", "");
            File targetApk = new File(shareDir, "Fast-DL-" + safeVer + ".apk");
            boolean ready = false;
            if (srcFile.exists() && srcFile.canRead()) {
                if (targetApk.exists() && targetApk.length() == srcFile.length()) {
                    ready = true;
                } else {
                    try (FileInputStream in = new FileInputStream(srcFile);
                         FileOutputStream out = new FileOutputStream(targetApk)) {
                        byte[] buf = new byte[128 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                        out.flush();
                        ready = targetApk.exists() && targetApk.length() > 0;
                    } catch (Throwable ignored) {
                        ready = false;
                    }
                }
            }

            final boolean ok = ready;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (activity.isFinishing()) return;
                if (!ok) {
                    shareDownloadLink(activity);
                    return;
                }
                try {
                    Uri apkUri = FileProvider.getUriForFile(
                            activity,
                            activity.getPackageName() + ".fileprovider",
                            targetApk
                    );
                    Intent sendIntent = new Intent(Intent.ACTION_SEND);
                    sendIntent.setType("application/vnd.android.package-archive");
                    sendIntent.putExtra(Intent.EXTRA_STREAM, apkUri);
                    sendIntent.putExtra(Intent.EXTRA_SUBJECT,
                            activity.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME);
                    sendIntent.putExtra(Intent.EXTRA_TEXT,
                            activity.getString(R.string.share_app_message,
                                    BuildConfig.VERSION_NAME,
                                    NativeCoreBridge.getGitHubRepoUrl()));
                    sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(
                            sendIntent, activity.getString(R.string.share_app_friend)));
                } catch (Throwable t) {
                    shareDownloadLink(activity);
                }
            });
        });
    }

    public static void shareDownloadLink(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        String repoUrl = NativeCoreBridge.getGitHubRepoUrl();
        if (repoUrl == null || repoUrl.isEmpty()) {
            repoUrl = "https://github.com/ajim1869471618-449307112/Fast-DL/releases";
        }
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_SUBJECT,
                activity.getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME);
        sendIntent.putExtra(Intent.EXTRA_TEXT,
                activity.getString(R.string.share_app_message, BuildConfig.VERSION_NAME, repoUrl));
        activity.startActivity(Intent.createChooser(
                sendIntent, activity.getString(R.string.share_app_friend)));
    }
}
