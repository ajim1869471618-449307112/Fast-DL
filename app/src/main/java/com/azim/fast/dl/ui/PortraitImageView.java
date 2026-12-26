package com.azim.fast.dl.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

public class PortraitImageView extends AppCompatImageView {

    public PortraitImageView(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);
    }

    public PortraitImageView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
    }

    public PortraitImageView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setScaleType(ScaleType.MATRIX);
    }

    @Override
    protected boolean setFrame(int l, int t, int r, int b) {
        boolean changed = super.setFrame(l, t, r, b);
        applyTopBiasedCrop();
        return changed;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        applyTopBiasedCrop();
    }

    private void applyTopBiasedCrop() {
        Drawable d = getDrawable();
        if (d == null) return;
        int vw = getWidth() - getPaddingLeft() - getPaddingRight();
        int vh = getHeight() - getPaddingTop() - getPaddingBottom();
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (vw <= 0 || vh <= 0 || dw <= 0 || dh <= 0) return;

        float scale = Math.max((float) vw / (float) dw, (float) vh / (float) dh);
        float scaledW = dw * scale;
        float scaledH = dh * scale;
        float dx = (vw - scaledW) * 0.5f;
        // Bias towards upper 22% so face & glasses remain framed cleanly in portrait avatars
        float dy = (vh - scaledH) * 0.22f;

        Matrix m = new Matrix();
        m.setScale(scale, scale);
        m.postTranslate(dx + getPaddingLeft(), dy + getPaddingTop());
        setImageMatrix(m);
    }
}
