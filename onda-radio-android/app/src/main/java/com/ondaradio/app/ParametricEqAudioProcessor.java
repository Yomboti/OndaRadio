package com.ondaradio.app;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.ArrayList;

/** Parametric RBJ biquad EQ for decoded PCM in the Media3 AudioSink chain. */
public final class ParametricEqAudioProcessor extends BaseAudioProcessor {
    public static final String PEAK = "peak_dip";
    public static final String LOW_SHELF = "low_shelf";
    public static final String HIGH_SHELF = "high_shelf";
    public static final String LOW_PASS = "low_pass";
    public static final String HIGH_PASS = "high_pass";
    public static final String BAND_PASS = "band_pass";
    public static final String BAND_STOP = "band_stop";

    public static final class Band {
        public final String type;
        public final float frequencyHz, gainDb, q, slope;
        public Band(String type, float frequencyHz, float gainDb, float q, float slope) {
            this.type = type == null ? PEAK : type.toLowerCase(java.util.Locale.ROOT);
            this.frequencyHz = frequencyHz;
            this.gainDb = gainDb;
            this.q = q;
            this.slope = slope;
        }
    }

    private static final class Config {
        final boolean enabled;
        final float preampDb;
        final Band[] bands;
        final long version;
        Config(boolean enabled, float preampDb, Band[] bands, long version) {
            this.enabled = enabled;
            this.preampDb = preampDb;
            this.bands = bands == null ? new Band[0] : bands.clone();
            this.version = version;
        }
    }

    private static final class Coefficients {
        final double b0, b1, b2, a1, a2;
        Coefficients(double b0, double b1, double b2, double a1, double a2) {
            this.b0=b0; this.b1=b1; this.b2=b2; this.a1=a1; this.a2=a2;
        }
    }

    private volatile Config config = new Config(false, 0f, new Band[0], 0);
    private long nextVersion = 1, appliedVersion = -1;
    private int sampleRate, channels, encoding, appliedSampleRate = -1, appliedChannels = -1;
    private Coefficients[] coefficients = new Coefficients[0];
    private double[][] x1, x2, y1, y2;
    private double preamp = 1.0;

    public synchronized void setConfiguration(boolean enabled, float preampDb, Band[] bands) {
        config = new Config(enabled, clamp(preampDb, -24f, 12f), bands, nextVersion++);
    }

    public boolean isEnabled() { return config.enabled; }

    @Override protected AudioFormat onConfigure(AudioFormat input) throws UnhandledAudioFormatException {
        if (input.sampleRate <= 0 || input.channelCount <= 0
                || (input.encoding != C.ENCODING_PCM_16BIT && input.encoding != C.ENCODING_PCM_FLOAT)) {
            throw new UnhandledAudioFormatException(input);
        }
        sampleRate = input.sampleRate;
        channels = input.channelCount;
        encoding = input.encoding;
        rebuildIfNeeded();
        return input;
    }

    @Override protected void onFlush() {
        clearState();
        rebuildIfNeeded();
    }

    @Override protected void onReset() {
        sampleRate = channels = 0;
        encoding = C.ENCODING_INVALID;
        appliedVersion = -1;
        appliedSampleRate = appliedChannels = -1;
        coefficients = new Coefficients[0];
        clearState();
    }

    @Override public void queueInput(ByteBuffer input) {
        if (!input.hasRemaining()) return;
        input.order(ByteOrder.nativeOrder());
        rebuildIfNeeded();

        int bytesPerSample = encoding == C.ENCODING_PCM_FLOAT ? 4 : 2;
        int frameBytes = bytesPerSample * Math.max(1, channels);
        int usableBytes = input.remaining();
        usableBytes -= usableBytes % frameBytes;
        if (usableBytes <= 0) return;

        ByteBuffer output = replaceOutputBuffer(usableBytes).order(ByteOrder.nativeOrder());
        boolean process = config.enabled
                && (coefficients.length > 0 || Math.abs(preamp - 1.0) > 1.0e-9);
        int offset = 0;
        while (offset < usableBytes) {
            int channel = (offset / bytesPerSample) % channels;
            double sample = encoding == C.ENCODING_PCM_FLOAT
                    ? input.getFloat() : input.getShort() / 32768.0;

            if (process) {
                sample *= preamp;
                for (int band = 0; band < coefficients.length; band++) {
                    Coefficients c = coefficients[band];
                    double result = c.b0 * sample + c.b1 * x1[band][channel]
                            + c.b2 * x2[band][channel] - c.a1 * y1[band][channel]
                            - c.a2 * y2[band][channel];
                    x2[band][channel] = x1[band][channel];
                    x1[band][channel] = sample;
                    y2[band][channel] = y1[band][channel];
                    y1[band][channel] = result;
                    sample = result;
                }
            }

            sample = Math.max(-1.0, Math.min(1.0, sample));
            if (encoding == C.ENCODING_PCM_FLOAT) output.putFloat((float) sample);
            else {
                int pcm = (int) Math.round(sample * 32767.0);
                output.putShort((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, pcm)));
            }
            offset += bytesPerSample;
        }
        output.flip();
    }

    private void rebuildIfNeeded() {
        Config snapshot = config;
        if (snapshot.version == appliedVersion && sampleRate == appliedSampleRate
                && channels == appliedChannels) return;
        if (sampleRate <= 0 || channels <= 0) return;
        preamp = Math.pow(10.0, snapshot.preampDb / 20.0);
        if (!snapshot.enabled) coefficients = new Coefficients[0];
        else {
            ArrayList<Coefficients> built = new ArrayList<>();
            for (Band band : snapshot.bands) {
                built.addAll(buildAll(band, sampleRate));
            }
            coefficients = built.toArray(new Coefficients[0]);
        }
        x1 = new double[coefficients.length][channels];
        x2 = new double[coefficients.length][channels];
        y1 = new double[coefficients.length][channels];
        y2 = new double[coefficients.length][channels];
        appliedVersion = snapshot.version;
        appliedSampleRate = sampleRate;
        appliedChannels = channels;
    }

    private void clearState() {
        if (x1 != null) for (double[] row : x1) Arrays.fill(row, 0);
        if (x2 != null) for (double[] row : x2) Arrays.fill(row, 0);
        if (y1 != null) for (double[] row : y1) Arrays.fill(row, 0);
        if (y2 != null) for (double[] row : y2) Arrays.fill(row, 0);
    }

    private static ArrayList<Coefficients> buildAll(Band band, int rate) {
        ArrayList<Coefficients> out = new ArrayList<>();
        if (band == null || band.type == null) return out;
        double f = Math.max(10.0, Math.min(rate * 0.45, band.frequencyHz));
        double q = clamp(band.q, 0.1f, 18f);
        double gain = clamp(band.gainDb, -24f, 24f);

        if (LOW_PASS.equals(band.type) || HIGH_PASS.equals(band.type)) {
            // OPRA define la pendiente en dB/octava: cada orden añade 6 dB/oct.
            int order = Math.max(1, Math.min(6, Math.round(clamp(band.slope, 6f, 36f) / 6f)));
            if ((order & 1) == 1) out.add(firstOrderPass(band.type, f, rate));
            int sections = order / 2;
            for (int k = 1; k <= sections; k++) {
                double sectionQ = 1.0 / (2.0 * Math.sin((2.0 * k - 1.0) * Math.PI / (2.0 * order)));
                out.add(secondOrderPass(band.type, f, sectionQ, rate));
            }
            return out;
        }

        Coefficients single = buildSingle(band.type, f, gain, q, rate);
        if (single != null) out.add(single);
        return out;
    }

    private static Coefficients firstOrderPass(String type, double frequency, int rate) {
        double k = Math.tan(Math.PI * frequency / rate);
        double a0 = 1.0 + k;
        if (LOW_PASS.equals(type)) {
            double b = k / a0;
            return new Coefficients(b, b, 0.0, (k - 1.0) / a0, 0.0);
        }
        double b = 1.0 / a0;
        return new Coefficients(b, -b, 0.0, (k - 1.0) / a0, 0.0);
    }

    private static Coefficients secondOrderPass(String type, double frequency, double q, int rate) {
        double w = 2.0 * Math.PI * frequency / rate;
        double cos = Math.cos(w), sin = Math.sin(w);
        double alpha = sin / (2.0 * q);
        double b0, b1, b2;
        if (LOW_PASS.equals(type)) {
            b0 = (1.0 - cos) / 2.0; b1 = 1.0 - cos; b2 = (1.0 - cos) / 2.0;
        } else {
            b0 = (1.0 + cos) / 2.0; b1 = -(1.0 + cos); b2 = (1.0 + cos) / 2.0;
        }
        double a0 = 1.0 + alpha, a1 = -2.0 * cos, a2 = 1.0 - alpha;
        return new Coefficients(b0/a0, b1/a0, b2/a0, a1/a0, a2/a0);
    }

    private static Coefficients buildSingle(String type, double f, double gain, double q, int rate) {
        double w = 2.0 * Math.PI * f / rate, cos = Math.cos(w), sin = Math.sin(w);
        double alpha = sin / (2.0 * q), b0, b1, b2, a0, a1, a2;
        switch (type) {
            case PEAK: {
                double A = Math.pow(10.0, gain / 40.0);
                b0=1+alpha*A; b1=-2*cos; b2=1-alpha*A;
                a0=1+alpha/A; a1=-2*cos; a2=1-alpha/A;
                break;
            }
            case BAND_PASS:
                b0=alpha; b1=0; b2=-alpha;
                a0=1+alpha; a1=-2*cos; a2=1-alpha;
                break;
            case BAND_STOP:
                b0=1; b1=-2*cos; b2=1;
                a0=1+alpha; a1=-2*cos; a2=1-alpha;
                break;
            case LOW_SHELF:
            case HIGH_SHELF: {
                // OPRA expresa Q para shelves; se usa alpha=sin(w0)/(2Q).
                double A = Math.pow(10.0, gain / 40.0);
                double beta = 2.0 * Math.sqrt(A) * alpha;
                if (LOW_SHELF.equals(type)) {
                    b0=A*((A+1)-(A-1)*cos+beta);
                    b1=2*A*((A-1)-(A+1)*cos);
                    b2=A*((A+1)-(A-1)*cos-beta);
                    a0=(A+1)+(A-1)*cos+beta;
                    a1=-2*((A-1)+(A+1)*cos);
                    a2=(A+1)+(A-1)*cos-beta;
                } else {
                    b0=A*((A+1)+(A-1)*cos+beta);
                    b1=-2*A*((A-1)+(A+1)*cos);
                    b2=A*((A+1)+(A-1)*cos-beta);
                    a0=(A+1)-(A-1)*cos+beta;
                    a1=2*((A-1)-(A+1)*cos);
                    a2=(A+1)-(A-1)*cos-beta;
                }
                break;
            }
            default: return null;
        }
        if (Math.abs(a0) < 1.0e-12) return null;
        return new Coefficients(b0/a0,b1/a0,b2/a0,a1/a0,a2/a0);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
