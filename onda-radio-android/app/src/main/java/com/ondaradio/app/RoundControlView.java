package com.ondaradio.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Control personalizado (sin Button y sin circulo): solo el icono dibujado
 * con Canvas sobre transparente. Iconos: play, pausa, anterior, siguiente, cerrar, corazon.
 */
public class RoundControlView extends View {
    public static final int ICON_PLAY = 0;
    public static final int ICON_PAUSE = 1;
    public static final int ICON_PREV = 2;
    public static final int ICON_NEXT = 3;
    public static final int ICON_DOWN = 4;
    public static final int ICON_HEART_OUTLINE = 5;

    private int icon;
    private boolean primary = false;
    private boolean playing = false; // solo para ICON_PLAY: true => dibujar pausa
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public RoundControlView(Context ctx, int icon) {
        super(ctx);
        this.icon = icon;
        setFocusable(true);
        setClickable(true);
    }

    public void setPrimary(boolean p) { primary = p; invalidate(); }

    /** Para el control principal de play/pausa: refleja el estado real. */
    public void setIcon(boolean isPlaying) {
        this.playing = isPlaying;
        invalidate();
    }

    public void setIconKind(int kind) { icon = kind; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = Math.min(w, h) / 2f;
        float cx = w / 2f, cy = h / 2f;

        // Paso71: disco negro como Poweramp (negro solido, icono blanco).
        // El disco cubre toda la vista; el icono va dentro.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.BLACK);
        c.drawCircle(cx, cy, r, paint);

        int kind = icon;
        if (icon == ICON_PLAY && playing) kind = ICON_PAUSE;

        paint.setColor(Color.WHITE);
        float s = r * 0.48f; // icono sencillo, solo trazo sin circulo
        switch (kind) {
            case ICON_PLAY: {
                Path tri = new Path();
                tri.moveTo(cx - s * 0.55f, cy - s * 0.85f);
                tri.lineTo(cx + s * 0.85f, cy);
                tri.lineTo(cx - s * 0.55f, cy + s * 0.85f);
                tri.close();
                c.drawPath(tri, paint);
                break;
            }
            case ICON_PAUSE: {
                float bw = s * 0.42f, gap = s * 0.30f;
                c.drawRect(cx - gap - bw / 2f, cy - s * 0.85f, cx - gap + bw / 2f, cy + s * 0.85f, paint);
                c.drawRect(cx + gap - bw / 2f, cy - s * 0.85f, cx + gap + bw / 2f, cy + s * 0.85f, paint);
                break;
            }
            case ICON_PREV: {
                Path tri = new Path();
                tri.moveTo(cx + s * 0.75f, cy - s * 0.8f);
                tri.lineTo(cx - s * 0.25f, cy);
                tri.lineTo(cx + s * 0.75f, cy + s * 0.8f);
                tri.close();
                c.drawPath(tri, paint);
                c.drawRect(cx - s * 0.95f, cy - s * 0.85f, cx - s * 0.60f, cy + s * 0.85f, paint);
                break;
            }
            case ICON_NEXT: {
                Path tri = new Path();
                tri.moveTo(cx - s * 0.75f, cy - s * 0.8f);
                tri.lineTo(cx + s * 0.25f, cy);
                tri.lineTo(cx - s * 0.75f, cy + s * 0.8f);
                tri.close();
                c.drawPath(tri, paint);
                c.drawRect(cx + s * 0.60f, cy - s * 0.85f, cx + s * 0.95f, cy + s * 0.85f, paint);
                break;
            }
            case ICON_DOWN: {
                paint.setStrokeWidth(dp(3));
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - s * 0.7f, cy - s * 0.35f, cx, cy + s * 0.45f, paint);
                c.drawLine(cx, cy + s * 0.45f, cx + s * 0.7f, cy - s * 0.35f, paint);
                break;
            }
            case ICON_HEART_OUTLINE: {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(2.5f));
                Path heart = new Path();
                heart.moveTo(cx, cy + s * 0.85f);
                heart.cubicTo(cx - s * 1.5f, cy + s * 0.05f, cx - s * 0.75f, cy - s * 1.05f, cx, cy - s * 0.35f);
                heart.cubicTo(cx + s * 0.75f, cy - s * 1.05f, cx + s * 1.5f, cy + s * 0.05f, cx, cy + s * 0.85f);
                heart.close();
                c.drawPath(heart, paint);
                paint.setStyle(Paint.Style.FILL);
                break;
            }
        }
    }

    private int dp(double v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5);
    }
}
