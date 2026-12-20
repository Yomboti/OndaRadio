package com.ondaradio.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.AudioManager;
import android.view.MotionEvent;
import android.view.View;

/**
 * Slider de volumen personalizado (sustituye al SeekBar nativo):
 * pista redondeada, relleno con degradado violeta y pulgar circular.
 * Lee/escribe STREAM_MUSIC.
 */
public class VolumeSliderView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AudioManager am;
    private final int maxVol;
    private float fraction = 0.7f;

    public VolumeSliderView(Context ctx) {
        super(ctx);
        am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        maxVol = am != null ? am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 25;
        int cur = am != null ? am.getStreamVolume(AudioManager.STREAM_MUSIC) : Math.round(maxVol * 0.7f);
        fraction = maxVol > 0 ? (float) cur / maxVol : 0.7f;
        setFocusable(true);
    }

    public void refresh() {
        if (am != null && maxVol > 0) {
            fraction = (float) am.getStreamVolume(AudioManager.STREAM_MUSIC) / maxVol;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float cy = h / 2f;
        float thumbR = dp(11);
        float left = thumbR + dp(2);
        float right = w - thumbR - dp(2);
        if (right <= left) return;
        float trackH = dp(5);
        float x = left + fraction * (right - left);

        // pista
        paint.setColor(Color.rgb(55, 52, 78));
        c.drawRoundRect(left, cy - trackH / 2f, right, cy + trackH / 2f, trackH, trackH, paint);
        // relleno
        paint.setColor(Color.rgb(155, 105, 255));
        if (x > left) c.drawRoundRect(left, cy - trackH / 2f, x, cy + trackH / 2f, trackH, trackH, paint);
        // pulgar con sombra
        paint.setColor(Color.argb(60, 0, 0, 0));
        c.drawCircle(x, cy + dp(2), thumbR, paint);
        paint.setColor(Color.WHITE);
        c.drawCircle(x, cy, thumbR, paint);
        paint.setColor(Color.rgb(124, 58, 237));
        c.drawCircle(x, cy, thumbR * 0.45f, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float w = getWidth();
        float thumbR = dp(11);
        float left = thumbR + dp(2);
        float right = w - thumbR - dp(2);
        if (right <= left) return true;
        switch (e.getAction()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                fraction = Math.max(0f, Math.min(1f, (e.getX() - left) / (right - left)));
                invalidate();
                if (am != null && maxVol > 0) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(fraction * maxVol), 0);
                }
                return true;
            default:
                return true;
        }
    }

    private int dp(double v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5);
    }
}
