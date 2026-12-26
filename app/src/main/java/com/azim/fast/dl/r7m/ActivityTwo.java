package com.azim.fast.dl.r7m;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.R;
import com.azim.fast.dl.engine.GitHubUpdateChecker;
import com.azim.fast.dl.engine.YoutubeDlEngine;
import com.azim.fast.dl.model.UpdateDescriptor;
import com.azim.fast.dl.service.DownloadRepository;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.w5q.core.OemCompatibilityHelper;
import com.azim.fast.dl.z8c.SixGateActivity;
import com.google.android.material.button.MaterialButton;
import com.yausername.youtubedl_android.YoutubeDL;
import java.util.concurrent.Executors;

public class ActivityTwo extends AppCompatActivity {

    private static final String[] LANG_LABELS = {
            "English (Default)",
            "বাংলা (Bengali)",
            "اردو (Urdu)",
            "Español (Spanish)",
            "العربية (Arabic)",
            "Русский (Russian)",
            "简体中文 (Chinese)",
            "繁體中文（香港）(Hong Kong)",
            "Français (French)",
            "ಕನ್ನಡ (Kannada)",
            "Türkçe (Turkish)"
    };

    private static final String[] LANG_TAGS = {
            "en", "bn", "ur", "es", "ar", "ru", "zh-CN", "zh-HK", "fr", "kn", "tr"
    };

    private TextView tvBatteryStatus;
    private MaterialButton btnBattery;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_two_settings);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.settings_root));

        if (ShadowGatekeeper.isUpdateLocked(this)) {
            startActivity(new Intent(this, SixGateActivity.class));
            finish();
            return;
        }

        findViewById(R.id.btn_settings_back).setOnClickListener(v -> finish());

        setupNetworkOptions();
        setupConcurrencyOptions();
        setupBatteryOptimization();
        setupLanguagePicker();
        setupThemePickers();
        setupActions();

        TextView tvFooter = findViewById(R.id.tv_settings_version_footer);
        tvFooter.setText(getString(R.string.app_name) + " " + BuildConfig.VERSION_NAME);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshBatteryStatus();
    }

    private void setupConcurrencyOptions() {
        RadioGroup rg = findViewById(R.id.rg_concurrency_limit);
        RadioButton rbAuto = findViewById(R.id.rb_concurrent_auto);
        RadioButton rb1 = findViewById(R.id.rb_concurrent_1);
        RadioButton rb2 = findViewById(R.id.rb_concurrent_2);
        RadioButton rb3 = findViewById(R.id.rb_concurrent_3);

        int pref = CorePreferences.getConcurrencyPreference(this);
        if (pref == 1) rb1.setChecked(true);
        else if (pref == 2) rb2.setChecked(true);
        else if (pref == 3) rb3.setChecked(true);
        else rbAuto.setChecked(true);

        rg.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.rb_concurrent_1) {
                CorePreferences.setConcurrencyPreference(this, 1);
            } else if (checkedId == R.id.rb_concurrent_2) {
                CorePreferences.setConcurrencyPreference(this, 2);
            } else if (checkedId == R.id.rb_concurrent_3) {
                CorePreferences.setConcurrencyPreference(this, 3);
            } else {
                CorePreferences.setConcurrencyPreference(this, CorePreferences.CONCURRENCY_AUTO);
            }
        });
    }

    private void setupBatteryOptimization() {
        tvBatteryStatus = findViewById(R.id.tv_battery_status);
        btnBattery = findViewById(R.id.btn_battery_unrestricted);
        btnBattery.setOnClickListener(v -> OemCompatibilityHelper.requestIgnoreBatteryOptimizations(this));
        refreshBatteryStatus();
    }

    private void refreshBatteryStatus() {
        if (tvBatteryStatus == null || btnBattery == null) return;
        boolean ok = OemCompatibilityHelper.isIgnoringBatteryOptimizations(this);
        tvBatteryStatus.setText(ok
                ? getString(R.string.battery_already_unrestricted) + " (" + OemCompatibilityHelper.getOemFamilySummary() + ")"
                : getString(R.string.battery_optimization_desc));
        btnBattery.setEnabled(!ok);
        btnBattery.setAlpha(ok ? 0.65f : 1.0f);
    }

    private void setupNetworkOptions() {
        RadioGroup rg = findViewById(R.id.rg_network_mode);
        RadioButton rbWifi = findViewById(R.id.rb_wifi_only);
        RadioButton rbMobile = findViewById(R.id.rb_mobile_only);
        RadioButton rbBoth = findViewById(R.id.rb_wifi_and_mobile);

        int mode = CorePreferences.getNetworkMode(this);
        if (mode == CorePreferences.NETWORK_WIFI_ONLY) rbWifi.setChecked(true);
        else if (mode == CorePreferences.NETWORK_MOBILE_ONLY) rbMobile.setChecked(true);
        else rbBoth.setChecked(true);

        rg.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == R.id.rb_wifi_only) {
                CorePreferences.setNetworkMode(this, CorePreferences.NETWORK_WIFI_ONLY);
            } else if (checkedId == R.id.rb_mobile_only) {
                CorePreferences.setNetworkMode(this, CorePreferences.NETWORK_MOBILE_ONLY);
            } else {
                CorePreferences.setNetworkMode(this, CorePreferences.NETWORK_BOTH);
            }
        });
    }

    private void setupLanguagePicker() {
        TextView tvCurrent = findViewById(R.id.tv_current_language);
        String currentTag = CorePreferences.getLanguageTag(this);
        int selectedIdx = 0;
        for (int i = 0; i < LANG_TAGS.length; i++) {
            if (LANG_TAGS[i].equalsIgnoreCase(currentTag)) {
                selectedIdx = i;
                break;
            }
        }
        tvCurrent.setText(LANG_LABELS[selectedIdx]);

        final int initialChoice = selectedIdx;
        findViewById(R.id.btn_select_language).setOnClickListener(v ->
                new AlertDialog.Builder(this)
                        .setTitle(R.string.choose_language)
                        .setSingleChoiceItems(LANG_LABELS, initialChoice, (dialog, which) -> {
                            CorePreferences.setLanguageTag(this, LANG_TAGS[which]);
                            dialog.dismiss();
                            recreate();
                        })
                        .setNegativeButton(R.string.back, null)
                        .show()
        );
    }

    private void setupThemePickers() {
        findViewById(R.id.btn_theme_white).setOnClickListener(v -> applyThemeAndReload(CorePreferences.THEME_WHITE));
        findViewById(R.id.btn_theme_black).setOnClickListener(v -> applyThemeAndReload(CorePreferences.THEME_BLACK));
        findViewById(R.id.btn_theme_blue).setOnClickListener(v -> applyThemeAndReload(CorePreferences.THEME_BLUE));
        findViewById(R.id.btn_theme_red).setOnClickListener(v -> applyThemeAndReload(CorePreferences.THEME_RED));
    }

    private void applyThemeAndReload(String theme) {
        if (!theme.equals(CorePreferences.getThemeMode(this))) {
            CorePreferences.setThemeMode(this, theme);
            recreate();
        }
    }

    private void setupActions() {
        findViewById(R.id.btn_clear_history).setOnClickListener(v -> {
            CheckBox cbFiles = new CheckBox(this);
            cbFiles.setText(R.string.clear_history_also_files);
            cbFiles.setChecked(false);
            int pad = (int) (18 * getResources().getDisplayMetrics().density);
            cbFiles.setPadding(pad, pad / 2, pad, 0);

            new AlertDialog.Builder(this)
                    .setTitle(R.string.clear_history_confirm_title)
                    .setMessage(R.string.clear_history_confirm_msg)
                    .setView(cbFiles)
                    .setPositiveButton(R.string.ok, (d, w) -> {
                        DownloadRepository.get(this).clearCompletedHistory(cbFiles.isChecked());
                        Toast.makeText(this, R.string.history_cleared, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(R.string.back, null)
                    .show();
        });

        findViewById(R.id.btn_check_update).setOnClickListener(v -> {
            Toast.makeText(this, R.string.checking_update, Toast.LENGTH_SHORT).show();
            com.azim.fast.dl.w5q.core.AppExecutors.network().execute(() -> {
                UpdateDescriptor res = GitHubUpdateChecker.checkForUpdatesForce(getApplicationContext());
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if ((res != null && res.updateAvailable) || ShadowGatekeeper.isUpdateLocked(this)) {
                        startActivity(new Intent(this, SixGateActivity.class));
                        finish();
                    } else if (res != null && res.errorMessage != null && !res.errorMessage.isEmpty()) {
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.check_for_update)
                                .setMessage(R.string.update_check_failed)
                                .setPositiveButton(R.string.ok, null)
                                .show();
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle(R.string.check_for_update)
                                .setMessage(getString(R.string.latest_version_msg, BuildConfig.VERSION_NAME))
                                .setPositiveButton(R.string.ok, null)
                                .show();
                    }
                });
            });
        });

        findViewById(R.id.btn_update_ytdlp).setOnClickListener(v -> {
            Toast.makeText(this, R.string.updating_engine, Toast.LENGTH_SHORT).show();
            com.azim.fast.dl.w5q.core.AppExecutors.network().execute(() -> {
                try {
                    YoutubeDlEngine.ensureInitialized(getApplicationContext());
                    YoutubeDL.UpdateStatus status = YoutubeDL.getInstance().updateYoutubeDL(
                            getApplicationContext(), YoutubeDL.UpdateChannel._STABLE
                    );
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        int msg = (status == YoutubeDL.UpdateStatus.DONE)
                                ? R.string.engine_updated
                                : R.string.engine_up_to_date;
                        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(this, t.getMessage(), Toast.LENGTH_SHORT).show());
                }
            });
        });
    }
}
