package com.azim.fast.dl.service;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.MediaFormatOption;
import java.io.File;

public final class PlaybackLauncher {

    private PlaybackLauncher() {}

    public static void openWithExternalPlayer(Context context, DownloadTaskItem item) {
        if (item == null) return;
        Uri uri = null;
        String mime = StorageOrganizer.resolveMimeType(
                item.extension != null ? item.extension : "mp4",
                item.mediaKind != null ? item.mediaKind : MediaFormatOption.MediaKind.VIDEO
        );

        try {
            if (item.finalFilePath != null && !item.finalFilePath.isEmpty()) {
                File f = new File(item.finalFilePath);
                if (f.exists()) {
                    uri = FileProvider.getUriForFile(
                            context,
                            context.getPackageName() + ".fileprovider",
                            f
                    );
                }
            }
            if (uri == null && item.finalContentUri != null && !item.finalContentUri.isEmpty()) {
                uri = Uri.parse(item.finalContentUri);
            }

            if (uri == null) {
                Toast.makeText(context, R.string.file_not_found, Toast.LENGTH_SHORT).show();
                return;
            }

            Intent playIntent = new Intent(Intent.ACTION_VIEW);
            playIntent.setDataAndType(uri, mime);
            // Explicitly required for API 37 URI permission compliance
            playIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            playIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            Intent chooser = Intent.createChooser(playIntent, context.getString(R.string.choose_player));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            context.startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(context, R.string.no_player_found, Toast.LENGTH_SHORT).show();
        }
    }

    public static void shareDownloadedMedia(Context context, DownloadTaskItem item) {
        if (context == null || item == null) return;
        Uri uri = null;
        String mime = StorageOrganizer.resolveMimeType(
                item.extension != null ? item.extension : "mp4",
                item.mediaKind != null ? item.mediaKind : MediaFormatOption.MediaKind.VIDEO
        );

        try {
            if (item.finalFilePath != null && !item.finalFilePath.isEmpty()) {
                File f = new File(item.finalFilePath);
                if (f.exists()) {
                    uri = FileProvider.getUriForFile(
                            context,
                            context.getPackageName() + ".fileprovider",
                            f
                    );
                }
            }
            if (uri == null && item.finalContentUri != null && !item.finalContentUri.isEmpty()) {
                uri = Uri.parse(item.finalContentUri);
            }
            if (uri == null) {
                Toast.makeText(context, R.string.file_not_found, Toast.LENGTH_SHORT).show();
                return;
            }

            String shareTitle = (item.title != null && !item.title.trim().isEmpty())
                    ? item.title.trim()
                    : context.getString(R.string.app_name);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType(mime);
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.putExtra(Intent.EXTRA_SUBJECT, shareTitle);
            shareIntent.putExtra(Intent.EXTRA_TEXT, shareTitle);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(shareIntent, context.getString(R.string.share_media));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Throwable t) {
            Toast.makeText(context, R.string.file_not_found, Toast.LENGTH_SHORT).show();
        }
    }
}
