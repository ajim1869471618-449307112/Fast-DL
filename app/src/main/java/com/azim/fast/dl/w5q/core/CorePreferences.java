package com.azim.fast.dl.w5q.core;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.MediaFormatOption;
import java.util.List;
import java.util.Locale;

public final class CorePreferences {

    private static final String PREFS_NAME = "fastdl_vault_prefs";

    public static final int NETWORK_WIFI_ONLY = 1;
    public static final int NETWORK_MOBILE_ONLY = 2;
    public static final int NETWORK_BOTH = 3; // Default

    public static final int CONCURRENCY_AUTO = 0; // 2 on mobile data, 3 on Wi-Fi

    public static final String THEME_WHITE = "white";
    public static final String THEME_BLACK = "black";
    public static final String THEME_BLUE = "blue";
    public static final String THEME_RED = "red";

    public static final String DEFAULT_LANG = "en";

    private static final String KEY_NETWORK_MODE = "k_net_mode";
    private static final String KEY_CONCURRENCY_LIMIT = "k_max_concurrent";
    private static final String KEY_THEME = "k_ui_theme";
    private static final String KEY_LANG = "k_ui_lang";
    private static final String KEY_PERMS_PROMPTED = "k_perms_prompted";
    private static final String KEY_LAST_UPD_CHECK_MS = "k_upd_last_chk_ms";
    private static final String KEY_MANDATORY_UPDATE_LOCK = "k_upd_lock";
    private static final String KEY_PENDING_VERSION_CODE = "k_upd_ver_code";
    private static final String KEY_PENDING_VERSION_NAME = "k_upd_ver_name";
    private static final String KEY_PENDING_APK_URL = "k_upd_apk_url";
    private static final String KEY_PENDING_CHANGELOG = "k_upd_changelog";
    private static final String KEY_PENDING_SHA256 = "k_upd_sha256";
    private static final String KEY_PENDING_SIZE_BYTES = "k_upd_size_bytes";

    private static final String KEY_LAST_FMT_KIND = "k_last_fmt_kind";
    private static final String KEY_LAST_FMT_EXT = "k_last_fmt_ext";
    private static final String KEY_LAST_FMT_TAG = "k_last_fmt_tag";
    private static final String KEY_LAST_FMT_HEIGHT = "k_last_fmt_h";
    private static final String KEY_LAST_FMT_BITRATE = "k_last_fmt_br";
    private static final String KEY_LAST_FMT_CODEC = "k_last_fmt_codec";

    private CorePreferences() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static int getNetworkMode(Context context) {
        return prefs(context).getInt(KEY_NETWORK_MODE, NETWORK_BOTH);
    }

    public static void setNetworkMode(Context context, int mode) {
        prefs(context).edit().putInt(KEY_NETWORK_MODE, mode).apply();
    }

    public static int getConcurrencyPreference(Context context) {
        int val = prefs(context).getInt(KEY_CONCURRENCY_LIMIT, CONCURRENCY_AUTO);
        return (val >= 0 && val <= 3) ? val : CONCURRENCY_AUTO;
    }

    public static void setConcurrencyPreference(Context context, int val) {
        int clamped = (val >= 0 && val <= 3) ? val : CONCURRENCY_AUTO;
        prefs(context).edit().putInt(KEY_CONCURRENCY_LIMIT, clamped).apply();
    }

    public static int resolveEffectiveConcurrency(Context context, boolean isWifi) {
        int pref = getConcurrencyPreference(context);
        if (pref >= 1 && pref <= 3) {
            return pref;
        }
        return isWifi ? 3 : 2;
    }

    public static String getThemeMode(Context context) {
        return prefs(context).getString(KEY_THEME, THEME_BLACK);
    }

    public static void setThemeMode(Context context, String theme) {
        prefs(context).edit().putString(KEY_THEME, theme).apply();
    }

    public static int resolveThemeRes(Context context, boolean translucentSheet) {
        String theme = getThemeMode(context);
        if (translucentSheet) {
            if (THEME_WHITE.equals(theme)) return R.style.Theme_FastDl_TranslucentSheet_White;
            if (THEME_BLUE.equals(theme)) return R.style.Theme_FastDl_TranslucentSheet_Blue;
            if (THEME_RED.equals(theme)) return R.style.Theme_FastDl_TranslucentSheet_Red;
            return R.style.Theme_FastDl_TranslucentSheet;
        }
        if (THEME_WHITE.equals(theme)) return R.style.Theme_FastDl_White;
        if (THEME_BLUE.equals(theme)) return R.style.Theme_FastDl_Blue;
        if (THEME_RED.equals(theme)) return R.style.Theme_FastDl_Red;
        return R.style.Theme_FastDl_Dark;
    }

    public static String getLanguageTag(Context context) {
        return prefs(context).getString(KEY_LANG, DEFAULT_LANG);
    }

    public static void setLanguageTag(Context context, String langTag) {
        prefs(context).edit().putString(KEY_LANG, langTag).apply();
        applySavedLocale(langTag);
    }

    public static void applySavedLocale(Context context) {
        applySavedLocale(getLanguageTag(context));
    }

    public static void applySavedLocale(String langTag) {
        if (langTag == null || langTag.isEmpty()) langTag = DEFAULT_LANG;
        LocaleListCompat locales = LocaleListCompat.forLanguageTags(langTag);
        AppCompatDelegate.setApplicationLocales(locales);
    }

    public static boolean werePermissionsPrompted(Context context) {
        return prefs(context).getBoolean(KEY_PERMS_PROMPTED, false);
    }

    public static void markPermissionsPrompted(Context context) {
        prefs(context).edit().putBoolean(KEY_PERMS_PROMPTED, true).apply();
    }

    public static long getLastUpdateCheckMs(Context context) {
        return prefs(context).getLong(KEY_LAST_UPD_CHECK_MS, 0L);
    }

    public static void setLastUpdateCheckMs(Context context, long timeMs) {
        prefs(context).edit().putLong(KEY_LAST_UPD_CHECK_MS, timeMs).apply();
    }

    public static void saveLastUsedFormat(Context context, MediaFormatOption opt) {
        if (context == null || opt == null) return;
        prefs(context).edit()
                .putString(KEY_LAST_FMT_KIND, opt.kind != null ? opt.kind.name() : "VIDEO")
                .putString(KEY_LAST_FMT_EXT, opt.extension != null ? opt.extension.toLowerCase(Locale.US) : "")
                .putString(KEY_LAST_FMT_TAG, opt.resolutionTag != null ? opt.resolutionTag.toLowerCase(Locale.US) : "")
                .putInt(KEY_LAST_FMT_HEIGHT, opt.heightPx)
                .putInt(KEY_LAST_FMT_BITRATE, opt.bitrateKbps)
                .putString(KEY_LAST_FMT_CODEC, opt.codecFamily != null ? opt.codecFamily.toLowerCase(Locale.US) : "")
                .apply();
    }

    public static MediaFormatOption pickBestRememberedFormat(
            Context context,
            List<MediaFormatOption> audioOptions,
            List<MediaFormatOption> videoOptions
    ) {
        SharedPreferences sp = prefs(context);
        String kindStr = sp.getString(KEY_LAST_FMT_KIND, "");
        if (!kindStr.isEmpty()) {
            String ext = sp.getString(KEY_LAST_FMT_EXT, "");
            String tag = sp.getString(KEY_LAST_FMT_TAG, "");
            int targetHeight = sp.getInt(KEY_LAST_FMT_HEIGHT, 0);
            int targetBitrate = sp.getInt(KEY_LAST_FMT_BITRATE, 0);
            String targetCodec = sp.getString(KEY_LAST_FMT_CODEC, "");

            List<MediaFormatOption> pool = "AUDIO".equals(kindStr) ? audioOptions : videoOptions;
            if (pool != null && !pool.isEmpty()) {
                // 1. Exact match (kind + ext + tag + codecFamily)
                for (MediaFormatOption o : pool) {
                    String oExt = o.extension != null ? o.extension.toLowerCase(Locale.US) : "";
                    String oTag = o.resolutionTag != null ? o.resolutionTag.toLowerCase(Locale.US) : "";
                    String oCodec = o.codecFamily != null ? o.codecFamily.toLowerCase(Locale.US) : "";
                    if (oExt.equals(ext) && oTag.equals(tag) && (targetCodec.isEmpty() || oCodec.equals(targetCodec))) {
                        return o;
                    }
                }
                // 2. Exact resolution/bitrate + extension (ignoring codec variant)
                for (MediaFormatOption o : pool) {
                    String oExt = o.extension != null ? o.extension.toLowerCase(Locale.US) : "";
                    String oTag = o.resolutionTag != null ? o.resolutionTag.toLowerCase(Locale.US) : "";
                    if (oExt.equals(ext) && oTag.equals(tag)) {
                        return o;
                    }
                }
                // 3. Closest equivalent in same kind & extension (else closest in same kind)
                MediaFormatOption bestSameExt = null;
                int bestSameExtDist = Integer.MAX_VALUE;
                MediaFormatOption bestAny = null;
                int bestAnyDist = Integer.MAX_VALUE;

                int targetVal = "AUDIO".equals(kindStr) ? targetBitrate : targetHeight;
                for (MediaFormatOption o : pool) {
                    int val = "AUDIO".equals(kindStr) ? o.bitrateKbps : o.heightPx;
                    int dist = Math.abs(val - targetVal);
                    String oExt = o.extension != null ? o.extension.toLowerCase(Locale.US) : "";
                    if (oExt.equals(ext) && dist < bestSameExtDist) {
                        bestSameExtDist = dist;
                        bestSameExt = o;
                    }
                    if (dist < bestAnyDist) {
                        bestAnyDist = dist;
                        bestAny = o;
                    }
                }
                if (bestSameExt != null) return bestSameExt;
                if (bestAny != null) return bestAny;
            }
        }

        // Default fallback when no history saved: 360p-720p video, or first available
        if (videoOptions != null) {
            for (MediaFormatOption v : videoOptions) {
                if (v.heightPx >= 360 && v.heightPx <= 720) {
                    return v;
                }
            }
            if (!videoOptions.isEmpty()) {
                return videoOptions.get(videoOptions.size() - 1);
            }
        }
        if (audioOptions != null && !audioOptions.isEmpty()) {
            return audioOptions.get(0);
        }
        return null;
    }

    public static void saveMandatoryUpdate(
            Context context,
            int remoteVersionCode,
            String remoteVersionName,
            String apkUrl,
            String changelog,
            String sha256,
            long sizeBytes
    ) {
        prefs(context).edit()
                .putBoolean(KEY_MANDATORY_UPDATE_LOCK, true)
                .putInt(KEY_PENDING_VERSION_CODE, remoteVersionCode)
                .putString(KEY_PENDING_VERSION_NAME, remoteVersionName)
                .putString(KEY_PENDING_APK_URL, apkUrl)
                .putString(KEY_PENDING_CHANGELOG, changelog)
                .putString(KEY_PENDING_SHA256, sha256)
                .putLong(KEY_PENDING_SIZE_BYTES, sizeBytes)
                .apply();
    }

    public static void clearStaleUpdateLockIfCurrent(Context context) {
        int pendingCode = prefs(context).getInt(KEY_PENDING_VERSION_CODE, 0);
        if (pendingCode <= BuildConfig.VERSION_CODE) {
            prefs(context).edit().putBoolean(KEY_MANDATORY_UPDATE_LOCK, false).apply();
        }
    }

    public static boolean isMandatoryUpdateLocked(Context context) {
        if (!prefs(context).getBoolean(KEY_MANDATORY_UPDATE_LOCK, false)) return false;
        int pendingCode = prefs(context).getInt(KEY_PENDING_VERSION_CODE, 0);
        if (pendingCode > BuildConfig.VERSION_CODE) return true;
        String pendingName = prefs(context).getString(KEY_PENDING_VERSION_NAME, "");
        return com.azim.fast.dl.d3y.vault.NativeCoreBridge.compareVersions(
                BuildConfig.VERSION_NAME, pendingName
        ) > 0;
    }

    public static int getPendingVersionCode(Context context) {
        return prefs(context).getInt(KEY_PENDING_VERSION_CODE, 0);
    }

    public static String getPendingVersionName(Context context) {
        return prefs(context).getString(KEY_PENDING_VERSION_NAME, "");
    }

    public static String getPendingApkUrl(Context context) {
        return prefs(context).getString(KEY_PENDING_APK_URL, "");
    }

    public static String getPendingChangelog(Context context) {
        return prefs(context).getString(KEY_PENDING_CHANGELOG, "");
    }

    public static String getPendingSha256(Context context) {
        return prefs(context).getString(KEY_PENDING_SHA256, "");
    }

    public static long getPendingSizeBytes(Context context) {
        return prefs(context).getLong(KEY_PENDING_SIZE_BYTES, 0L);
    }
}
