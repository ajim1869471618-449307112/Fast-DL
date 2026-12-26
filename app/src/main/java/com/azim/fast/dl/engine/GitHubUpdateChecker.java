package com.azim.fast.dl.engine;

import android.content.Context;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.UpdateDescriptor;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Locale;
import okhttp3.Request;
import okhttp3.Response;

public final class GitHubUpdateChecker {

    private static final long UPDATE_CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L; // 6 hours

    private GitHubUpdateChecker() {}

    public static UpdateDescriptor checkForUpdates(Context context) {
        return checkForUpdates(context, false);
    }

    public static UpdateDescriptor checkForUpdatesForce(Context context) {
        return checkForUpdates(context, true);
    }

    public static UpdateDescriptor checkForUpdates(Context context, boolean forceRefresh) {
        UpdateDescriptor desc = new UpdateDescriptor();
        CorePreferences.clearStaleUpdateLockIfCurrent(context);

        if (CorePreferences.isMandatoryUpdateLocked(context)) {
            desc.updateAvailable = true;
            desc.forceUpdate = true;
            desc.latestVersionCode = CorePreferences.getPendingVersionCode(context);
            desc.latestVersionName = CorePreferences.getPendingVersionName(context);
            desc.apkDownloadUrl = CorePreferences.getPendingApkUrl(context);
            desc.changelog = CorePreferences.getPendingChangelog(context);
            desc.sha256 = CorePreferences.getPendingSha256(context);
            desc.fileSizeBytes = CorePreferences.getPendingSizeBytes(context);
            return desc;
        }

        long now = System.currentTimeMillis();
        long lastCheck = CorePreferences.getLastUpdateCheckMs(context);
        if (!forceRefresh && lastCheck > 0L && (now - lastCheck) < UPDATE_CHECK_COOLDOWN_MS) {
            return desc;
        }

        try {
            UpdateDescriptor fromJson = checkRawUpdateJson();
            UpdateDescriptor fromRelease = checkLatestGitHubRelease();

            UpdateDescriptor winner = pickNewer(fromJson, fromRelease);
            if (winner != null && isNewerThanCurrent(winner.latestVersionCode, winner.latestVersionName)) {
                winner.updateAvailable = true;
                winner.forceUpdate = true;
                CorePreferences.setLastUpdateCheckMs(context, now);
                CorePreferences.saveMandatoryUpdate(
                        context,
                        Math.max(winner.latestVersionCode, BuildConfig.VERSION_CODE + 1),
                        winner.latestVersionName,
                        winner.apkDownloadUrl,
                        winner.changelog,
                        winner.sha256,
                        winner.fileSizeBytes
                );
                return winner;
            }

            boolean networkHadResponse = (fromJson != null && (fromJson.errorMessage == null || fromJson.errorMessage.isEmpty()))
                    || (fromRelease != null && (fromRelease.errorMessage == null || fromRelease.errorMessage.isEmpty()));
            if (networkHadResponse) {
                CorePreferences.setLastUpdateCheckMs(context, now);
            } else if (fromJson != null && fromJson.errorMessage != null) {
                desc.errorMessage = fromJson.errorMessage;
            } else if (fromRelease != null && fromRelease.errorMessage != null) {
                desc.errorMessage = fromRelease.errorMessage;
            }
        } catch (Throwable t) {
            desc.errorMessage = t.getMessage();
        }
        return desc;
    }

    private static UpdateDescriptor checkRawUpdateJson() {
        UpdateDescriptor d = new UpdateDescriptor();
        String url = NativeCoreBridge.getUpdateJsonUrl();
        if (url.isEmpty()) return d;
        try {
            String noCacheUrl = url + "?t=" + (System.currentTimeMillis() / 30000L);
            Request req = new Request.Builder()
                    .url(noCacheUrl)
                    .addHeader("Cache-Control", "no-cache")
                    .addHeader("User-Agent", "FastDL/" + BuildConfig.VERSION_NAME)
                    .get()
                    .build();
            try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    d.errorMessage = "HTTP " + resp.code();
                    return d;
                }
                JsonObject obj = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                d.latestVersionCode = obj.has("versionCode") ? obj.get("versionCode").getAsInt() : 0;
                d.latestVersionName = obj.has("versionName") ? obj.get("versionName").getAsString() : "";
                d.apkDownloadUrl = obj.has("apkUrl") ? obj.get("apkUrl").getAsString() : "";
                d.sha256 = obj.has("sha256") ? obj.get("sha256").getAsString() : "";
                d.fileSizeBytes = obj.has("sizeBytes") ? obj.get("sizeBytes").getAsLong() : 0L;
                if (obj.has("changelog")) {
                    JsonElement cl = obj.get("changelog");
                    if (cl.isJsonArray()) {
                        StringBuilder sb = new StringBuilder();
                        for (JsonElement el : cl.getAsJsonArray()) {
                            if (el != null && !el.isJsonNull()) {
                                if (sb.length() > 0) sb.append('\n');
                                sb.append(el.getAsString());
                            }
                        }
                        d.changelog = sb.toString();
                    } else if (!cl.isJsonNull()) {
                        d.changelog = cl.getAsString();
                    } else {
                        d.changelog = "";
                    }
                } else {
                    d.changelog = "";
                }
                d.forceUpdate = !obj.has("forceUpdate") || obj.get("forceUpdate").getAsBoolean();
            }
        } catch (Throwable t) {
            d.errorMessage = t.getMessage();
        }
        return d;
    }

    private static UpdateDescriptor checkLatestGitHubRelease() {
        UpdateDescriptor d = new UpdateDescriptor();
        String url = NativeCoreBridge.getReleasesApiUrl();
        if (url.isEmpty()) return d;
        try {
            Request req = new Request.Builder()
                    .url(url)
                    .addHeader("Accept", "application/vnd.github+json")
                    .addHeader("User-Agent", "FastDL/" + BuildConfig.VERSION_NAME)
                    .get()
                    .build();
            try (Response resp = OkHttpClientProvider.get().newCall(req).execute()) {
                if (!resp.isSuccessful() || resp.body() == null) {
                    d.errorMessage = "HTTP " + resp.code();
                    return d;
                }
                JsonObject obj = JsonParser.parseString(resp.body().string()).getAsJsonObject();
                if (obj.has("draft") && obj.get("draft").getAsBoolean()) return d;
                d.latestVersionName = obj.has("tag_name") ? obj.get("tag_name").getAsString() : "";
                d.changelog = obj.has("body") && !obj.get("body").isJsonNull() ? obj.get("body").getAsString() : "";
                if (obj.has("assets") && obj.get("assets").isJsonArray()) {
                    JsonArray assets = obj.getAsJsonArray("assets");
                    for (JsonElement el : assets) {
                        JsonObject a = el.getAsJsonObject();
                        String name = a.has("name") ? a.get("name").getAsString().toLowerCase(Locale.US) : "";
                        if (name.endsWith(".apk")) {
                            d.apkDownloadUrl = a.get("browser_download_url").getAsString();
                            d.fileSizeBytes = a.has("size") ? a.get("size").getAsLong() : 0L;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            d.errorMessage = t.getMessage();
        }
        return d;
    }

    private static boolean isNewerThanCurrent(int remoteCode, String remoteName) {
        if (remoteCode > BuildConfig.VERSION_CODE) return true;
        if (remoteName != null && !remoteName.isEmpty()) {
            return NativeCoreBridge.compareVersions(BuildConfig.VERSION_NAME, remoteName) > 0;
        }
        return false;
    }

    private static UpdateDescriptor pickNewer(UpdateDescriptor a, UpdateDescriptor b) {
        boolean aValid = a != null && a.apkDownloadUrl != null && !a.apkDownloadUrl.isEmpty();
        boolean bValid = b != null && b.apkDownloadUrl != null && !b.apkDownloadUrl.isEmpty();
        if (!aValid && !bValid) return null;
        if (aValid && !bValid) return a;
        if (!aValid) return b;

        if (b.latestVersionCode > a.latestVersionCode) return b;
        if (a.latestVersionCode > b.latestVersionCode) return a;
        int cmp = NativeCoreBridge.compareVersions(a.latestVersionName, b.latestVersionName);
        return cmp > 0 ? b : a;
    }

    public static String formatChangelogBullets(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
        String[] rawLines = normalized.split("\n");
        StringBuilder out = new StringBuilder();
        for (String line : rawLines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            // Skip pure Markdown headings like "## What's New"
            if (trimmed.startsWith("#")) {
                trimmed = trimmed.replaceFirst("^#+\\s*", "").trim();
                if (trimmed.isEmpty()) continue;
                if (out.length() > 0) out.append("\n");
                out.append(trimmed).append("\n");
                continue;
            }
            // Strip leading markdown dashes/asterisks/bullets/numbering and normalize to bullet
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                trimmed = trimmed.substring(2).trim();
            } else if (trimmed.startsWith("•")) {
                trimmed = trimmed.substring(1).trim();
            }
            if (!trimmed.isEmpty()) {
                out.append("• ").append(trimmed).append("\n");
            }
        }
        return out.toString().trim();
    }
}
