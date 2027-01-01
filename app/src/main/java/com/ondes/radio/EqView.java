package com.ondes.radio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Petit égaliseur animé (4 barres) affiché dans le lecteur. */
public class EqView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] speeds = {0.95f, 1.35f, 0.75f, 1.15f};
    private boolean playing = false;
    private long start = SystemClock.uptimeMillis();

    public EqView(Context c, AttributeSet a) {
        super(c, a);
        paint.setColor(Color.WHITE);
    }

    public void setPlaying(boolean p) {
        if (playing != p) {
            playing = p;
            start = SystemClock.uptimeMillis();
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float t = (SystemClock.uptimeMillis() - start) / 1000f;
        int bars = 4;
        float gap = w * 0.09f;
        float bw = (w - gap * (bars - 1)) / bars;
        for (int i = 0; i < bars; i++) {
            float level;
            if (playing) {
                level = 0.32f + 0.6f * Math.abs((float) Math.sin(t * 5.2f * speeds[i] + i * 1.3f));
            } else {
                level = 0.26f;
            }
            float bh = h * level;
            float left = i * (bw + gap);
            float top = (h - bh) / 2f;
            rect.set(left, top, left + bw, top + bh);
            canvas.drawRoundRect(rect, bw / 2f, bw / 2f, paint);
        }
        if (playing) postInvalidateOnAnimation();
    }
}
