package com.ondaradio.app;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.util.UnstableApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.ArrayList;

/** Parametric RBJ biquad EQ for decoded PCM in the Media3 AudioSink chain. */
@UnstableApi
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
        if (input.sampleRate <= 0 || input.channelCount <= 0 || bytesPerSample(input.encoding) == 0) {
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

        int bytesPerSample = bytesPerSample(encoding);
        int frameBytes = bytesPerSample * Math.max(1, channels);
        int usableBytes = input.remaining();
        usableBytes -= usableBytes % frameBytes;
        if (usableBytes <= 0) return;

        ByteBuffer output = replaceOutputBuffer(usableBytes).order(ByteOrder.nativeOrder());
        boolean process = config.enabled
                && (coefficients.length > 0 || Math.abs(preamp - 1.0) > 1.0e-9);
        if (!process) {
            int oldLimit = input.limit();
            input.limit(input.position() + usableBytes);
            output.put(input);
            input.limit(oldLimit);
            output.flip();
            return;
        }
        int offset = 0;
        while (offset < usableBytes) {
            int channel = (offset / bytesPerSample) % channels;
            double sample = readSample(input, encoding);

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
            writeSample(output, encoding, sample);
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

    private static int bytesPerSample(int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_8BIT: return 1;
            case C.ENCODING_PCM_16BIT:
            case C.ENCODING_PCM_16BIT_BIG_ENDIAN: return 2;
            case C.ENCODING_PCM_24BIT:
            case C.ENCODING_PCM_24BIT_BIG_ENDIAN: return 3;
            case C.ENCODING_PCM_32BIT:
            case C.ENCODING_PCM_32BIT_BIG_ENDIAN:
            case C.ENCODING_PCM_FLOAT: return 4;
            default: return 0;
        }
    }

    private static boolean isBigEndian(int encoding) {
        return encoding == C.ENCODING_PCM_16BIT_BIG_ENDIAN
                || encoding == C.ENCODING_PCM_24BIT_BIG_ENDIAN
                || encoding == C.ENCODING_PCM_32BIT_BIG_ENDIAN;
    }

    private static double readSample(ByteBuffer input, int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_8BIT:
                return ((input.get() & 0xff) - 128) / 128.0;
            case C.ENCODING_PCM_16BIT:
                return input.getShort() / 32768.0;
            case C.ENCODING_PCM_16BIT_BIG_ENDIAN: {
                int high=input.get()&0xff, low=input.get()&0xff;
                int raw=(high<<8)|low;
                if ((raw&0x8000)!=0) raw|=0xffff0000;
                return raw/32768.0;
            }
            case C.ENCODING_PCM_24BIT:
            case C.ENCODING_PCM_24BIT_BIG_ENDIAN: {
                int a=input.get()&0xff, b=input.get()&0xff, c=input.get()&0xff;
                int raw = isBigEndian(encoding) ? (a<<16)|(b<<8)|c : a|(b<<8)|(c<<16);
                if ((raw & 0x800000) != 0) raw |= 0xff000000;
                return raw / 8388608.0;
            }
            case C.ENCODING_PCM_32BIT:
                return input.getInt() / 2147483648.0;
            case C.ENCODING_PCM_32BIT_BIG_ENDIAN: {
                long raw=((long)(input.get()&0xff)<<24)
                        |((long)(input.get()&0xff)<<16)
                        |((long)(input.get()&0xff)<<8)
                        |(long)(input.get()&0xff);
                if ((raw&0x80000000L)!=0) raw-=0x100000000L;
                return raw/2147483648.0;
            }
            case C.ENCODING_PCM_FLOAT:
                return input.getFloat();
            default: return 0.0;
        }
    }

    private static void writeSample(ByteBuffer output, int encoding, double sample) {
        switch (encoding) {
            case C.ENCODING_PCM_8BIT: {
                int pcm=sample<=-1.0?0:(sample>=1.0?255:(int)Math.round(sample*127.5+127.5));
                output.put((byte)Math.max(0,Math.min(255,pcm)));
                break;
            }
            case C.ENCODING_PCM_16BIT: {
                int pcm=sample<=-1.0?Short.MIN_VALUE:(int)Math.round(sample*32767.0);
                output.putShort((short)Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,pcm)));
                break;
            }
            case C.ENCODING_PCM_16BIT_BIG_ENDIAN: {
                int pcm=sample<=-1.0?Short.MIN_VALUE:(int)Math.round(sample*32767.0);
                pcm=Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,pcm));
                output.put((byte)(pcm>>8)); output.put((byte)pcm);
                break;
            }
            case C.ENCODING_PCM_24BIT:
            case C.ENCODING_PCM_24BIT_BIG_ENDIAN: {
                int pcm=sample<=-1.0?-8388608:(int)Math.round(sample*8388607.0);
                pcm=Math.max(-8388608,Math.min(8388607,pcm));
                if (isBigEndian(encoding)) {
                    output.put((byte)(pcm>>16)); output.put((byte)(pcm>>8)); output.put((byte)pcm);
                } else {
                    output.put((byte)pcm); output.put((byte)(pcm>>8)); output.put((byte)(pcm>>16));
                }
                break;
            }
            case C.ENCODING_PCM_32BIT: {
                long pcm=sample<=-1.0?Integer.MIN_VALUE:Math.round(sample*2147483647.0);
                output.putInt((int)Math.max(Integer.MIN_VALUE,Math.min(Integer.MAX_VALUE,pcm)));
                break;
            }
            case C.ENCODING_PCM_32BIT_BIG_ENDIAN: {
                long pcm=sample<=-1.0?Integer.MIN_VALUE:Math.round(sample*2147483647.0);
                int value=(int)Math.max(Integer.MIN_VALUE,Math.min(Integer.MAX_VALUE,pcm));
                output.put((byte)(value>>24)); output.put((byte)(value>>16));
                output.put((byte)(value>>8)); output.put((byte)value);
                break;
            }
            case C.ENCODING_PCM_FLOAT:
                output.putFloat((float)sample);
                break;
        }
    }

    static final class ResponseModel {
        private final Coefficients[][] filters;
        private final float preampDb;
        private final boolean enabled;
        private final int sampleRate;

        ResponseModel(Coefficients[][] filters, float preampDb, boolean enabled, int sampleRate) {
            this.filters=filters;
            this.preampDb=preampDb;
            this.enabled=enabled;
            this.sampleRate=sampleRate;
        }

        double responseDb(double frequencyHz) {
            if (!enabled || sampleRate <= 0) return 0.0;
            double frequency = Math.max(10.0, Math.min(sampleRate * 0.45, frequencyHz));
            double magnitude = Math.pow(10.0, clamp(preampDb, -24f, 12f) / 20.0);
            for (Coefficients[] filter : filters) {
                for (Coefficients coefficients : filter) {
                    double w = 2.0 * Math.PI * frequency / sampleRate;
                    double z1r = Math.cos(w), z1i = -Math.sin(w);
                    double z2r = Math.cos(2.0*w), z2i = -Math.sin(2.0*w);
                    double nr = coefficients.b0 + coefficients.b1*z1r + coefficients.b2*z2r;
                    double ni = coefficients.b1*z1i + coefficients.b2*z2i;
                    double dr = 1.0 + coefficients.a1*z1r + coefficients.a2*z2r;
                    double di = coefficients.a1*z1i + coefficients.a2*z2i;
                    double denominator = Math.hypot(dr,di);
                    if (denominator > 1.0e-12) magnitude *= Math.hypot(nr,ni)/denominator;
                }
            }
            if (magnitude <= 1.0e-12) return -48.0;
            return Math.max(-48.0, Math.min(24.0, 20.0*Math.log10(magnitude)));
        }
    }

    static ResponseModel createResponseModel(Band[] bands, float preampDb,
                                              boolean enabled, int sampleRate) {
        ArrayList<Coefficients[]> filters = new ArrayList<>();
        if (enabled && bands != null && sampleRate > 0) {
            for (Band band : bands) {
                if (band == null) continue;
                ArrayList<Coefficients> built = buildAll(band, sampleRate);
                filters.add(built.toArray(new Coefficients[0]));
            }
        }
        return new ResponseModel(filters.toArray(new Coefficients[0][]),
                preampDb, enabled, sampleRate);
    }

    static double frequencyResponseDb(Band[] bands, float preampDb,
                                      boolean enabled, int sampleRate, double frequencyHz) {
        return createResponseModel(bands,preampDb,enabled,sampleRate).responseDb(frequencyHz);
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
