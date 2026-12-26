package com.azim.fast.dl.ui;

import android.app.Activity;
import android.view.View;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

public final class EdgeToEdgeHelper {

    private EdgeToEdgeHelper() {}

    public static void apply(Activity activity, View rootView) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        if (rootView == null) return;
        final int origLeft = rootView.getPaddingLeft();
        final int origTop = rootView.getPaddingTop();
        final int origRight = rootView.getPaddingRight();
        final int origBottom = rootView.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(
                    origLeft + sysBars.left,
                    origTop + sysBars.top,
                    origRight + sysBars.right,
                    origBottom + sysBars.bottom
            );
            return insets;
        });
    }
}
