package com.azim.fast.dl.service;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.model.MediaFormatOption;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class StorageOrganizer {

    public static final String ROOT_FOLDER_NAME = "Fast DL";
    public static final String AUDIO_SUBFOLDER = "Audio";
    public static final String VIDEO_SUBFOLDER = "Video";

    public static final class SavedDestination {
        public String filePath;
        public String contentUri;
    }

    private StorageOrganizer() {}

    public static File getStagingDir(Context context, String taskId) {
        File dir = new File(context.getCacheDir(), "dl_staging/" + taskId);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    public static void cleanupStagingDir(Context context, String taskId) {
        File dir = new File(context.getCacheDir(), "dl_staging/" + taskId);
        deleteRecursively(dir);
    }

    public static void deleteRecursively(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    public static boolean canWriteDirectInternalRoot(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return androidx.core.content.ContextCompat.checkSelfPermission(
                    context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public static SavedDestination publishCleanMediaFile(
            Context context,
            File sourceFile,
            String rawTitle,
            String extension,
            MediaFormatOption.MediaKind kind
    ) throws IOException {
        if (sourceFile == null || !sourceFile.exists() || sourceFile.length() <= 0) {
            throw new IOException("Output media file missing or empty");
        }
        String cleanExt = (extension == null || extension.isEmpty())
                ? (kind == MediaFormatOption.MediaKind.AUDIO ? "mp3" : "mp4")
                : extension.toLowerCase(Locale.US).replace(".", "");
        String baseName = NativeCoreBridge.sanitizeFileName(rawTitle, "FastDL_" + System.currentTimeMillis());
        String subFolder = (kind == MediaFormatOption.MediaKind.AUDIO) ? AUDIO_SUBFOLDER : VIDEO_SUBFOLDER;
        String mimeType = resolveMimeType(cleanExt, kind);

        SavedDestination dest = new SavedDestination();

        // 1. Direct root /Fast DL/Audio or /Fast DL/Video (API < 30 or MANAGE_EXTERNAL_STORAGE)
        if (canWriteDirectInternalRoot(context)) {
            try {
                File targetDir = new File(Environment.getExternalStorageDirectory(), ROOT_FOLDER_NAME + File.separator + subFolder);
                if (!targetDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    targetDir.mkdirs();
                }
                if (targetDir.exists() && targetDir.canWrite()) {
                    File targetFile = resolveUniqueFile(targetDir, baseName, cleanExt);
                    copyFile(sourceFile, targetFile);
                    if (targetFile.exists() && targetFile.length() > 0) {
                        dest.filePath = targetFile.getAbsolutePath();
                        dest.contentUri = scanMediaBlocking(context.getApplicationContext(), targetFile.getAbsolutePath(), mimeType);
                        return dest;
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 2. Scoped Storage MediaStore Audio/Video collection (visible immediately in Gallery / Music / Files)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            String relMedia = (kind == MediaFormatOption.MediaKind.AUDIO ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_MOVIES)
                    + "/" + ROOT_FOLDER_NAME + "/" + subFolder;
            Uri mediaUri = tryWriteMediaStore(
                    context.getContentResolver(),
                    sourceFile,
                    baseName + "." + cleanExt,
                    mimeType,
                    relMedia,
                    kind == MediaFormatOption.MediaKind.AUDIO
                            ? MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                            : MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            );
            if (mediaUri != null) {
                dest.contentUri = mediaUri.toString();
                return dest;
            }

            // 3. Fallback: MediaStore.Downloads (e.g. MKV/WebM/3GP containers rejected by some strict Music/Video tables)
            Uri dlUri = tryWriteMediaStore(
                    context.getContentResolver(),
                    sourceFile,
                    baseName + "." + cleanExt,
                    mimeType,
                    Environment.DIRECTORY_DOWNLOADS + "/" + ROOT_FOLDER_NAME + "/" + subFolder,
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            );
            if (dlUri != null) {
                dest.contentUri = dlUri.toString();
                return dest;
            }
        }

        // 4. App-scoped external directory fallback
        File fallbackDir = new File(context.getExternalFilesDir(null), ROOT_FOLDER_NAME + File.separator + subFolder);
        if (!fallbackDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            fallbackDir.mkdirs();
        }
        File targetFile = resolveUniqueFile(fallbackDir, baseName, cleanExt);
        copyFile(sourceFile, targetFile);
        dest.filePath = targetFile.getAbsolutePath();
        dest.contentUri = scanMediaBlocking(context.getApplicationContext(), targetFile.getAbsolutePath(), mimeType);
        return dest;
    }

    private static String scanMediaBlocking(Context appContext, String absPath, String mimeType) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> ref = new AtomicReference<>(null);
        try {
            MediaScannerConnection.scanFile(
                    appContext,
                    new String[]{absPath},
                    new String[]{mimeType},
                    (path, uri) -> {
                        if (uri != null) ref.set(uri.toString());
                        latch.countDown();
                    }
            );
            latch.await(1200, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {}
        return ref.get();
    }

    private static Uri tryWriteMediaStore(
            ContentResolver resolver,
            File sourceFile,
            String displayName,
            String mimeType,
            String relativePath,
            Uri collection
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null;
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri uri = resolver.insert(collection, values);
            if (uri == null) return null;

            try (OutputStream out = resolver.openOutputStream(uri);
                 InputStream in = new FileInputStream(sourceFile)) {
                if (out == null) throw new IOException("Unable to open MediaStore stream");
                byte[] buf = new byte[131072];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.flush();
            } catch (Throwable err) {
                resolver.delete(uri, null, null);
                return null;
            }

            ContentValues doneVals = new ContentValues();
            doneVals.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(uri, doneVals, null, null);
            return uri;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File resolveUniqueFile(File dir, String baseName, String ext) {
        File candidate = new File(dir, baseName + "." + ext);
        int idx = 1;
        while (candidate.exists()) {
            candidate = new File(dir, baseName + " (" + idx + ")." + ext);
            idx++;
        }
        return candidate;
    }

    private static void copyFile(File src, File dst) throws IOException {
        try (InputStream in = new FileInputStream(src);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[131072];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
        }
    }

    public static String resolveMimeType(String ext, MediaFormatOption.MediaKind kind) {
        if ("mp3".equals(ext)) return "audio/mpeg";
        if ("m4a".equals(ext)) return "audio/mp4";
        if ("aac".equals(ext)) return "audio/aac";
        if ("ogg".equals(ext)) return "audio/ogg";
        if ("mp4".equals(ext) && kind == MediaFormatOption.MediaKind.AUDIO) return "audio/mp4";
        if ("wav".equals(ext)) return "audio/wav";
        if ("opus".equals(ext)) return "audio/opus";
        if ("3gp".equals(ext)) return "video/3gpp";
        if ("mp4".equals(ext)) return "video/mp4";
        if ("mkv".equals(ext)) return "video/x-matroska";
        if ("webm".equals(ext)) return kind == MediaFormatOption.MediaKind.AUDIO ? "audio/webm" : "video/webm";
        return kind == MediaFormatOption.MediaKind.AUDIO ? "audio/*" : "video/*";
    }
}
