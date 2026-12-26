package com.azim.fast.dl;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.k4w.ThreeDeltaActivity;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.model.UpdateDescriptor;
import com.azim.fast.dl.n2j.FiveRelayActivity;
import com.azim.fast.dl.p9v.FourSigmaActivity;
import com.azim.fast.dl.r7m.ActivityTwo;
import com.azim.fast.dl.service.DownloadRepository;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.AppShareHelper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.w5q.core.OemCompatibilityHelper;
import com.azim.fast.dl.z8c.SixGateActivity;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private EditText etUrlInput;
    private TextView tvSummaryCounts;
    private View cardPermissions;
    private View cardBattery;
    private String lastThemeApplied;

    private final ActivityResultLauncher<String[]> runtimePermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                refreshPermissionCard();
                promptAllFilesAccessIfNeeded();
            });

    private final BroadcastReceiver transferReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshSummaryCounts();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        lastThemeApplied = CorePreferences.getThemeMode(this);
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.main_root));

        if (ShadowGatekeeper.isUpdateLocked(this)) {
            openMandatoryUpdateGate();
            return;
        }

        etUrlInput = findViewById(R.id.et_url_input);
        tvSummaryCounts = findViewById(R.id.tv_summary_counts);
        cardPermissions = findViewById(R.id.card_permissions_status);
        cardBattery = findViewById(R.id.card_battery_opt);

        TextView tvVer = findViewById(R.id.tv_main_version);
        tvVer.setText(BuildConfig.VERSION_NAME);

        findViewById(R.id.btn_paste_url).setOnClickListener(v -> pasteFromClipboard());
        findViewById(R.id.btn_fetch_download).setOnClickListener(v -> launchFormatPicker());

        findViewById(R.id.btn_top_share).setOnClickListener(v -> AppShareHelper.showShareOptionsDialog(this));
        findViewById(R.id.btn_top_settings).setOnClickListener(v -> startActivity(new Intent(this, ActivityTwo.class)));
        findViewById(R.id.btn_nav_settings).setOnClickListener(v -> startActivity(new Intent(this, ActivityTwo.class)));

        findViewById(R.id.btn_top_about).setOnClickListener(v -> startActivity(new Intent(this, FourSigmaActivity.class)));
        findViewById(R.id.btn_nav_about).setOnClickListener(v -> startActivity(new Intent(this, FourSigmaActivity.class)));

        findViewById(R.id.btn_nav_downloads).setOnClickListener(v -> startActivity(new Intent(this, ThreeDeltaActivity.class)));
        findViewById(R.id.card_downloads_summary).setOnClickListener(v -> startActivity(new Intent(this, ThreeDeltaActivity.class)));

        findViewById(R.id.btn_grant_permissions).setOnClickListener(v -> requestAllNeededPermissions(true));
        findViewById(R.id.btn_battery_unrestricted_home).setOnClickListener(
                v -> OemCompatibilityHelper.requestIgnoreBatteryOptimizations(this));

        refreshSummaryCounts();
        refreshPermissionCard();
        refreshBatteryCard();

        if (!CorePreferences.werePermissionsPrompted(this)) {
            CorePreferences.markPermissionsPrompted(this);
            requestAllNeededPermissions(false);
        }

        checkGitHubUpdatesInBackground();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!CorePreferences.getThemeMode(this).equals(lastThemeApplied)) {
            recreate();
            return;
        }
        if (ShadowGatekeeper.isUpdateLocked(this)) {
            openMandatoryUpdateGate();
            return;
        }
        ContextCompat.registerReceiver(
                this,
                transferReceiver,
                new IntentFilter(DownloadRepository.ACTION_TRANSFERS_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );
        refreshSummaryCounts();
        refreshPermissionCard();
        refreshBatteryCard();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(transferReceiver);
        } catch (IllegalArgumentException ignored) {}
    }

    private void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
            ClipData.Item item = cm.getPrimaryClip().getItemAt(0);
            if (item != null && item.getText() != null) {
                String raw = item.getText().toString();
                String extracted = NativeCoreBridge.extractFirstUrl(raw);
                etUrlInput.setText(extracted.isEmpty() ? raw : extracted);
                etUrlInput.setSelection(etUrlInput.getText().length());
            }
        }
    }

    private void launchFormatPicker() {
        if (ShadowGatekeeper.isUpdateLocked(this)) {
            openMandatoryUpdateGate();
            return;
        }
        String raw = etUrlInput.getText() != null ? etUrlInput.getText().toString().trim() : "";
        String url = NativeCoreBridge.extractFirstUrl(raw);
        if (url.isEmpty()) {
            Toast.makeText(this, R.string.invalid_url_msg, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent sheetIntent = new Intent(this, FiveRelayActivity.class);
        sheetIntent.putExtra(FiveRelayActivity.EXTRA_DIRECT_URL, url);
        sheetIntent.putExtra(FiveRelayActivity.EXTRA_OPENED_FROM_HOME, true);
        startActivity(sheetIntent);
    }

    private void refreshSummaryCounts() {
        DownloadRepository repo = DownloadRepository.get(this);
        int completed = repo.countByStatus(DownloadTaskItem.Status.COMPLETED);
        int running = repo.countByStatus(DownloadTaskItem.Status.RUNNING);
        int interrupted = repo.countByStatus(DownloadTaskItem.Status.INTERRUPTED);
        tvSummaryCounts.setText(getString(R.string.summary_counts_fmt, completed, running, interrupted));
    }

    private void refreshPermissionCard() {
        boolean allGranted = hasBasicRuntimePermissions() && hasStorageManagerOrNotNeeded();
        cardPermissions.setVisibility(allGranted ? View.GONE : View.VISIBLE);
    }

    private void refreshBatteryCard() {
        if (cardBattery == null) return;
        boolean unrestricted = OemCompatibilityHelper.isIgnoringBatteryOptimizations(this);
        cardBattery.setVisibility(unrestricted ? View.GONE : View.VISIBLE);
    }

    private boolean hasBasicRuntimePermissions() {
        List<String> needed = collectMissingRuntimePermissions();
        return needed.isEmpty();
    }

    private boolean hasStorageManagerOrNotNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    private List<String> collectMissingRuntimePermissions() {
        List<String> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.POST_NOTIFICATIONS);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.READ_MEDIA_AUDIO);
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.READ_MEDIA_VIDEO);
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            }
            if (Build.VERSION.SDK_INT <= 29 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
            }
        }
        return list;
    }

    private void requestAllNeededPermissions(boolean userInitiated) {
        List<String> missing = collectMissingRuntimePermissions();
        if (!missing.isEmpty()) {
            runtimePermLauncher.launch(missing.toArray(new String[0]));
        } else if (userInitiated) {
            promptAllFilesAccessIfNeeded();
        }
    }

    private void promptAllFilesAccessIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.permissions_needed_title)
                    .setMessage(R.string.permissions_needed_desc)
                    .setPositiveButton(R.string.grant_permissions, (d, w) -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                            i.setData(Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            Intent i = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                            startActivity(i);
                        }
                    })
                    .setNegativeButton(R.string.not_now, null)
                    .show();
        }
    }

    private void checkGitHubUpdatesInBackground() {
        com.azim.fast.dl.w5q.core.AppExecutors.network().execute(() -> {
            UpdateDescriptor d = GitHubUpdateChecker.checkForUpdates(getApplicationContext());
            if ((d != null && d.updateAvailable) || ShadowGatekeeper.isUpdateLocked(getApplicationContext())) {
                runOnUiThread(this::openMandatoryUpdateGate);
            }
        });
    }

    private void openMandatoryUpdateGate() {
        Intent gate = new Intent(this, SixGateActivity.class);
        gate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(gate);
        finish();
    }
}
