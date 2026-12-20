package com.ondaradio.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.media3.common.util.UnstableApi;

import java.util.Locale;

/** Gráfico logarítmico de la respuesta calculada del EQ paramétrico. */
@UnstableApi
public final class EqCurveView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ParametricEqAudioProcessor.Band[] bands = new ParametricEqAudioProcessor.Band[0];
    private float preampDb = 0f;
    private boolean enabled = false;
    private int sampleRate = 48000;
    private ParametricEqAudioProcessor.ResponseModel responseModel =
            ParametricEqAudioProcessor.createResponseModel(bands,0f,false,sampleRate);

    public EqCurveView(Context context) { super(context); init(); }
    public EqCurveView(Context context, AttributeSet attrs) { super(context, attrs); init(); }

    private void init() {
        setBackgroundColor(0xff100f19);
        setMinimumHeight(dp(170));
        setPadding(dp(8),dp(8),dp(8),dp(8));
    }

    public void setConfiguration(ParametricEqAudioProcessor.Band[] nextBands,
                                 float nextPreampDb, boolean nextEnabled) {
        bands = nextBands == null ? new ParametricEqAudioProcessor.Band[0] : nextBands.clone();
        preampDb = nextPreampDb;
        enabled = nextEnabled;
        responseModel = ParametricEqAudioProcessor.createResponseModel(bands,preampDb,enabled,sampleRate);
        invalidate();
    }

    public void setSampleRate(int value) {
        if (value > 0 && value != sampleRate) {
            sampleRate = value;
            responseModel = ParametricEqAudioProcessor.createResponseModel(bands,preampDb,enabled,sampleRate);
            invalidate();
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left=dp(36), right=getWidth()-dp(8), top=dp(12), bottom=getHeight()-dp(24);
        if (right<=left || bottom<=top) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        paint.setColor(0xff3b394e);

        float[] dbLines={-24,-12,0,12};
        for(float db:dbLines) {
            float y=yForDb(db,top,bottom);
            canvas.drawLine(left,y,right,y,paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(sp(9));
            paint.setTypeface(Typeface.MONOSPACE);
            paint.setColor(0xffaaa6bd);
            canvas.drawText(String.format(Locale.ROOT,"%.0f",db),dp(3),y+dp(3),paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xff3b394e);
        }

        double[] frequencies={20,50,100,200,500,1000,2000,5000,10000,20000};
        for(double frequency:frequencies) {
            float x=xForFrequency(frequency,left,right);
            canvas.drawLine(x,top,x,bottom,paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(sp(8));
            paint.setTypeface(Typeface.DEFAULT);
            paint.setColor(0xffaaa6bd);
            String label=frequency>=1000
                    ? (frequency%1000==0 ? (int)(frequency/1000)+"k" : String.format(Locale.ROOT,"%.1fk",frequency/1000))
                    : String.valueOf((int)frequency);
            canvas.drawText(label,Math.max(left,Math.min(right-dp(18),x-dp(8))),getHeight()-dp(5),paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(0xff3b394e);
        }

        Path curve=new Path();
        int points=180;
        for(int i=0;i<points;i++) {
            double fraction=i/(double)(points-1);
            double frequency=20.0*Math.pow(1000.0,fraction);
            double response=responseModel.responseDb(frequency);
            float x=left+(right-left)*(float)fraction;
            float y=yForDb((float)response,top,bottom);
            if(i==0) curve.moveTo(x,y); else curve.lineTo(x,y);
        }
        paint.setColor(enabled?0xff38d9bd:0xff88869a);
        paint.setStrokeWidth(dp(2));
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(curve,paint);

        if(enabled) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffb45f);
            for(ParametricEqAudioProcessor.Band band:bands) {
                if(band==null) continue;
                float x=xForFrequency(band.frequencyHz,left,right);
                double response=responseModel.responseDb(band.frequencyHz);
                float y=yForDb((float)response,top,bottom);
                canvas.drawCircle(x,y,dp(3.5f),paint);
            }
        }
    }

    private float xForFrequency(double frequency,float left,float right) {
        double fraction=(Math.log10(Math.max(20,Math.min(20000,frequency)))-Math.log10(20))
                /(Math.log10(20000)-Math.log10(20));
        return left+(right-left)*(float)fraction;
    }

    private float yForDb(float db,float top,float bottom) {
        float bounded=Math.max(-24f,Math.min(12f,db));
        return bottom-(bounded+24f)/36f*(bottom-top);
    }

    private int dp(float value) {
        return (int)(value*getResources().getDisplayMetrics().density+0.5f);
    }
    private float sp(float value) {
        return value*getResources().getDisplayMetrics().scaledDensity;
    }
}
