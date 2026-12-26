package com.azim.fast.dl.p9v;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.azim.fast.dl.BuildConfig;
import com.azim.fast.dl.R;
import com.azim.fast.dl.d3y.vault.NativeCoreBridge;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.AppShareHelper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.z8c.SixGateActivity;

public class FourSigmaActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_four_sigma);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.about_root));

        if (ShadowGatekeeper.isUpdateLocked(this)) {
            startActivity(new Intent(this, SixGateActivity.class));
            finish();
            return;
        }

        findViewById(R.id.btn_about_back).setOnClickListener(v -> finish());

        TextView tvVer = findViewById(R.id.tv_about_version);
        TextView tvDev = findViewById(R.id.tv_about_developer);
        TextView tvPowered = findViewById(R.id.tv_about_powered);

        tvVer.setText(BuildConfig.VERSION_NAME);
        tvDev.setText(NativeCoreBridge.getDeveloperCredit());
        tvPowered.setText(NativeCoreBridge.getPoweredByCredit());

        findViewById(R.id.card_dev_photo).setOnClickListener(v -> showDeveloperPhotoDialog());
        findViewById(R.id.btn_share_app).setOnClickListener(v -> AppShareHelper.showShareOptionsDialog(this));
        findViewById(R.id.btn_support_whatsapp).setOnClickListener(v -> openWhatsAppSupport());
        findViewById(R.id.btn_support_email).setOnClickListener(v -> openEmailSupport());
    }

    private void showDeveloperPhotoDialog() {
        ImageView preview = new ImageView(this);
        preview.setImageResource(R.drawable.dev_azim_photo);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        preview.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle(NativeCoreBridge.getDeveloperCredit())
                .setView(preview)
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private void openWhatsAppSupport() {
        String waUrl = NativeCoreBridge.getWhatsAppUri();
        if (waUrl.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(waUrl));
            if (isPackageInstalled("com.whatsapp")) {
                intent.setPackage("com.whatsapp");
            } else if (isPackageInstalled("com.whatsapp.w4b")) {
                intent.setPackage("com.whatsapp.w4b");
            }
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(this, R.string.whatsapp_not_installed, Toast.LENGTH_SHORT).show();
        }
    }

    private void openEmailSupport() {
        String email = NativeCoreBridge.getSupportEmail();
        if (email.isEmpty()) return;
        try {
            Intent intent = new Intent(Intent.ACTION_SENDTO);
            intent.setData(Uri.parse("mailto:"));
            intent.putExtra(Intent.EXTRA_EMAIL, new String[]{email});
            intent.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.email_subject_fmt, BuildConfig.VERSION_NAME));
            if (isPackageInstalled("com.google.android.gm")) {
                intent.setPackage("com.google.android.gm");
                startActivity(intent);
            } else {
                startActivity(Intent.createChooser(intent, getString(R.string.email_button)));
            }
        } catch (Throwable t) {
            Toast.makeText(this, R.string.email_client_missing, Toast.LENGTH_SHORT).show();
        }
    }

    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
