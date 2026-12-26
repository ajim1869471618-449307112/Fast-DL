package com.azim.fast.dl.k4w;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.azim.fast.dl.R;
import com.azim.fast.dl.model.DownloadTaskItem;
import com.azim.fast.dl.service.DownloadRepository;
import com.azim.fast.dl.service.FastDlTransferService;
import com.azim.fast.dl.service.PlaybackLauncher;
import com.azim.fast.dl.t1n.shadow.ShadowGatekeeper;
import com.azim.fast.dl.ui.EdgeToEdgeHelper;
import com.azim.fast.dl.w5q.core.CorePreferences;
import com.azim.fast.dl.z8c.SixGateActivity;
import com.google.android.material.button.MaterialButton;
import java.util.List;

public class ThreeDeltaActivity extends AppCompatActivity implements DownloadTaskAdapter.TaskActionListener {

    private DownloadTaskItem.Status activeTab = DownloadTaskItem.Status.COMPLETED;
    private DownloadTaskAdapter adapter;
    private TextView tvEmpty;
    private MaterialButton btnCompleted;
    private MaterialButton btnRunning;
    private MaterialButton btnInterrupted;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshList();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(CorePreferences.resolveThemeRes(this, false));
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_three_delta);
        EdgeToEdgeHelper.apply(this, findViewById(R.id.downloads_root));

        if (ShadowGatekeeper.isUpdateLocked(this)) {
            startActivity(new Intent(this, SixGateActivity.class));
            finish();
            return;
        }

        findViewById(R.id.btn_downloads_back).setOnClickListener(v -> finish());

        btnCompleted = findViewById(R.id.btn_tab_completed);
        btnRunning = findViewById(R.id.btn_tab_running);
        btnInterrupted = findViewById(R.id.btn_tab_interrupted);
        tvEmpty = findViewById(R.id.tv_downloads_empty);

        RecyclerView rv = findViewById(R.id.rv_downloads);
        rv.setLayoutManager(new LinearLayoutManager(this));
        rv.setItemAnimator(null);
        adapter = new DownloadTaskAdapter(this, this);
        rv.setAdapter(adapter);

        // If running downloads exist on open, default to Running tab, else Completed
        if (DownloadRepository.get(this).countByStatus(DownloadTaskItem.Status.RUNNING) > 0) {
            activeTab = DownloadTaskItem.Status.RUNNING;
        }

        btnCompleted.setOnClickListener(v -> switchTab(DownloadTaskItem.Status.COMPLETED));
        btnRunning.setOnClickListener(v -> switchTab(DownloadTaskItem.Status.RUNNING));
        btnInterrupted.setOnClickListener(v -> switchTab(DownloadTaskItem.Status.INTERRUPTED));

        updateTabStyles();
        refreshList();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (ShadowGatekeeper.isUpdateLocked(this)) {
            startActivity(new Intent(this, SixGateActivity.class));
            finish();
            return;
        }
        ContextCompat.registerReceiver(
                this,
                receiver,
                new IntentFilter(DownloadRepository.ACTION_TRANSFERS_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
        );
        refreshList();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {}
    }

    private void switchTab(DownloadTaskItem.Status tab) {
        activeTab = tab;
        updateTabStyles();
        refreshList();
    }

    private void updateTabStyles() {
        int accent = resolveAttrColor(R.attr.fastdlAccent);
        int cardAlt = resolveAttrColor(R.attr.fastdlCardAltBg);
        int textPrimary = resolveAttrColor(R.attr.fastdlTextPrimary);
        int accentText = resolveAttrColor(R.attr.fastdlAccentText);

        styleTabBtn(btnCompleted, activeTab == DownloadTaskItem.Status.COMPLETED, accent, cardAlt, accentText, textPrimary);
        styleTabBtn(btnRunning, activeTab == DownloadTaskItem.Status.RUNNING, accent, cardAlt, accentText, textPrimary);
        styleTabBtn(btnInterrupted, activeTab == DownloadTaskItem.Status.INTERRUPTED, accent, cardAlt, accentText, textPrimary);
    }

    private void styleTabBtn(MaterialButton btn, boolean selected, int accent, int cardAlt, int accentText, int textPrimary) {
        int fg = selected ? accentText : textPrimary;
        btn.setBackgroundColor(selected ? accent : cardAlt);
        btn.setTextColor(fg);
        btn.setIconTint(android.content.res.ColorStateList.valueOf(fg));
    }

    private int resolveAttrColor(int attrRes) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attrRes, tv, true);
        return tv.data;
    }

    private void refreshList() {
        DownloadRepository repo = DownloadRepository.get(this);
        List<DownloadTaskItem> list = repo.getByStatus(activeTab);
        adapter.submitList(list);
        tvEmpty.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);

        btnCompleted.setText(getString(R.string.tab_completed) + " (" + repo.countByStatus(DownloadTaskItem.Status.COMPLETED) + ")");
        btnRunning.setText(getString(R.string.tab_running) + " (" + repo.countByStatus(DownloadTaskItem.Status.RUNNING) + ")");
        btnInterrupted.setText(getString(R.string.tab_interrupted) + " (" + repo.countByStatus(DownloadTaskItem.Status.INTERRUPTED) + ")");
    }

    @Override
    public void onPrimaryAction(DownloadTaskItem item) {
        if (item.status == DownloadTaskItem.Status.COMPLETED) {
            PlaybackLauncher.openWithExternalPlayer(this, item);
        } else if (item.status == DownloadTaskItem.Status.RUNNING) {
            FastDlTransferService.pauseDownload(this, item.taskId);
        } else {
            FastDlTransferService.resumeDownload(this, item.taskId);
        }
    }

    @Override
    public void onDeleteAction(DownloadTaskItem item) {
        FastDlTransferService.deleteDownload(this, item.taskId);
    }

    @Override
    public void onShareAction(DownloadTaskItem item) {
        PlaybackLauncher.shareDownloadedMedia(this, item);
    }

    @Override
    public void onCardClicked(DownloadTaskItem item) {
        if (item.status == DownloadTaskItem.Status.COMPLETED) {
            PlaybackLauncher.openWithExternalPlayer(this, item);
        } else if (item.status == DownloadTaskItem.Status.RUNNING) {
            new AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setMessage(item.progressPercent + "% • " + item.getFormattedProgressMb())
                    .setPositiveButton(R.string.pause_download, (d, w) -> FastDlTransferService.pauseDownload(this, item.taskId))
                    .setNegativeButton(R.string.delete_download, (d, w) -> FastDlTransferService.deleteDownload(this, item.taskId))
                    .setNeutralButton(R.string.back, null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(item.title)
                    .setMessage(getString(R.string.continue_download) + " (" + item.getFormattedProgressMb() + ")?")
                    .setPositiveButton(R.string.continue_download, (d, w) -> FastDlTransferService.resumeDownload(this, item.taskId))
                    .setNegativeButton(R.string.delete_download, (d, w) -> FastDlTransferService.deleteDownload(this, item.taskId))
                    .show();
        }
    }
}
