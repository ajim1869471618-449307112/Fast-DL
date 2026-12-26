package com.azim.fast.dl.d3y.vault;

import android.content.Context;
import com.azim.fast.dl.BuildConfig;

public final class NativeCoreBridge {

    private static volatile boolean sLibraryLoaded = false;

    static {
        try {
            System.loadLibrary("fastdl_native");
            sLibraryLoaded = true;
        } catch (Throwable ignored) {
            sLibraryLoaded = false;
        }
    }

    private NativeCoreBridge() {}

    public static boolean isNativeReady() {
        return sLibraryLoaded;
    }

    private static int deriveCallerToken() {
        int a = 0x13370000 | 0xBEEF;
        int b = 0x4A5A0000 | 0x494D;
        return a ^ b;
    }

    public static String getWhatsAppUri() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(0, deriveCallerToken());
    }

    public static String getSupportEmail() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(1, deriveCallerToken());
    }

    public static String getUpdateJsonUrl() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(2, deriveCallerToken());
    }

    public static String getReleasesApiUrl() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(3, deriveCallerToken());
    }

    public static String getGitHubRepoUrl() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(4, deriveCallerToken());
    }

    public static String getDeveloperCredit() {
        if (!sLibraryLoaded) return "Developer MD Azim";
        String val = nResolveVaultSlot(5, deriveCallerToken());
        return val.isEmpty() ? "Developer MD Azim" : val;
    }

    public static String getPoweredByCredit() {
        if (!sLibraryLoaded) return "Powered by Lover AI";
        String val = nResolveVaultSlot(6, deriveCallerToken());
        return val.isEmpty() ? "Powered by Lover AI" : val;
    }

    public static String getFallbackRelayUrl() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(7, deriveCallerToken());
    }

    public static String getBackupRelayUrl() {
        if (!sLibraryLoaded) return "";
        return nResolveVaultSlot(8, deriveCallerToken());
    }

    public static boolean verifyAppIntegrity(Context context) {
        if (!sLibraryLoaded || context == null) return true;
        return nVerifyIntegrity(context.getPackageName(), BuildConfig.VERSION_CODE);
    }

    public static int computeSeal(String seed) {
        if (!sLibraryLoaded || seed == null) return 0;
        return nComputeSessionSeal(seed);
    }

    public static String extractFirstUrl(String rawText) {
        if (rawText == null) return "";
        if (sLibraryLoaded) {
            return nExtractFirstUrl(rawText);
        }
        int idx = rawText.indexOf("https://");
        if (idx < 0) idx = rawText.indexOf("http://");
        if (idx < 0) return "";
        int end = idx;
        while (end < rawText.length() && !Character.isWhitespace(rawText.charAt(end))) {
            end++;
        }
        return rawText.substring(idx, end);
    }

    public static String sanitizeFileName(String title, String fallback) {
        if (title == null) return fallback;
        if (sLibraryLoaded) {
            return nSanitizeFileName(title, fallback);
        }
        String clean = title.replaceAll("[\\\\/:*?\"<>|]", " ").trim();
        return clean.isEmpty() ? fallback : (clean.length() > 80 ? clean.substring(0, 80) : clean);
    }

    public static String sha256File(String filePath) {
        if (!sLibraryLoaded || filePath == null) return "";
        return nSha256File(filePath);
    }

    public static long[] computeTransferMetrics(long done, long total, long deltaBytes, long deltaMs, long prevEmaBps) {
        if (sLibraryLoaded) {
            return nComputeTransferMetrics(done, total, deltaBytes, deltaMs, prevEmaBps);
        }
        long pct = (total > 0 && done > 0) ? Math.min(100L, (done * 100L) / total) : 0L;
        long bps = (deltaMs > 0 && deltaBytes > 0) ? ((deltaBytes * 1000L) / deltaMs) : prevEmaBps;
        long eta = (total > done && bps > 0) ? ((total - done) / bps) : -1L;
        return new long[]{pct, bps, eta};
    }

    public static int compareVersions(String currentVer, String remoteVer) {
        if (currentVer == null || remoteVer == null) return 0;
        if (sLibraryLoaded) {
            return nCompareVersions(currentVer, remoteVer);
        }
        return 0;
    }

    public static long estimateMediaBytes(int durationSec, int bitrateKbps) {
        if (sLibraryLoaded) {
            return nEstimateMediaBytes(durationSec, bitrateKbps);
        }
        if (durationSec <= 0 || bitrateKbps <= 0) return 0L;
        return ((long) durationSec * (long) bitrateKbps * 1000L) / 8L;
    }

    public static int updateCrc32(int prevCrc, byte[] buffer, int length) {
        if (!sLibraryLoaded || buffer == null || length <= 0) return prevCrc;
        return nUpdateCrc32(prevCrc, buffer, length);
    }

    private static native String nResolveVaultSlot(int slotId, int callerToken);
    private static native boolean nVerifyIntegrity(String packageName, int versionCode);
    private static native int nComputeSessionSeal(String seed);
    private static native String nExtractFirstUrl(String rawText);
    private static native String nSanitizeFileName(String rawTitle, String fallbackName);
    private static native String nSha256File(String filePath);
    private static native long[] nComputeTransferMetrics(long bytesDone, long totalBytes, long deltaBytes, long deltaMs, long prevEmaBps);
    private static native int nCompareVersions(String currentVer, String remoteVer);
    private static native long nEstimateMediaBytes(int durationSec, int bitrateKbps);
    private static native int nUpdateCrc32(int prevCrc, byte[] buffer, int length);
}
