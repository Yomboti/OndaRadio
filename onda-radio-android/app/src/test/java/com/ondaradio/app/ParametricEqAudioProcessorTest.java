package com.ondaradio.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.util.UnstableApi;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@UnstableApi
public class ParametricEqAudioProcessorTest {
    private static final int RATE = 48000;

    private ByteBuffer process(ParametricEqAudioProcessor processor, float[] samples) throws Exception {
        AudioProcessor.AudioFormat format =
                new AudioProcessor.AudioFormat(RATE, 1, C.ENCODING_PCM_FLOAT);
        processor.configure(format);
        processor.flush();
        ByteBuffer input = ByteBuffer.allocateDirect(samples.length * 4).order(ByteOrder.nativeOrder());
        for (float sample : samples) input.putFloat(sample);
        input.flip();
        processor.queueInput(input);
        return processor.getOutput().order(ByteOrder.nativeOrder());
    }

    private float[] sine(float frequency, int frames, float amplitude) {
        float[] samples = new float[frames];
        for (int i = 0; i < frames; i++) {
            samples[i] = (float)(Math.sin(2.0 * Math.PI * frequency * i / RATE) * amplitude);
        }
        return samples;
    }

    private double rms(ByteBuffer buffer, int skipFrames) {
        double sum = 0;
        int count = 0;
        buffer.rewind();
        int index = 0;
        while (buffer.remaining() >= 4) {
            float value = buffer.getFloat();
            if (index++ >= skipFrames) {
                sum += value * value;
                count++;
            }
        }
        return Math.sqrt(sum / Math.max(1, count));
    }

    @Test public void disabledProcessorPassesPcmUnchanged() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        processor.setConfiguration(false, 0f, new ParametricEqAudioProcessor.Band[0]);
        float[] source = {0.0f, 0.1f, -0.2f, 0.3f, -0.4f, 0.5f};
        ByteBuffer output = process(processor, source);
        for (float expected : source) assertEquals(expected, output.getFloat(), 0.000001f);
    }

    @Test public void disabledProcessorPreservesPcm16MinimumSampleExactly() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        processor.setConfiguration(false, 0f, new ParametricEqAudioProcessor.Band[0]);
        AudioProcessor.AudioFormat format =
                new AudioProcessor.AudioFormat(RATE, 1, C.ENCODING_PCM_16BIT);
        processor.configure(format);
        processor.flush();
        short[] source = {Short.MIN_VALUE, -12345, 0, 12345, Short.MAX_VALUE};
        ByteBuffer input = ByteBuffer.allocateDirect(source.length * 2).order(ByteOrder.nativeOrder());
        for (short value : source) input.putShort(value);
        input.flip();
        processor.queueInput(input);
        ByteBuffer output = processor.getOutput().order(ByteOrder.nativeOrder());
        for (short expected : source) assertEquals(expected, output.getShort());
    }

    @Test public void peakFilterAppliesConfiguredGainAtCenterFrequency() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        processor.setConfiguration(true, 0f, new ParametricEqAudioProcessor.Band[]{
                new ParametricEqAudioProcessor.Band(ParametricEqAudioProcessor.PEAK, 1000, 6, 1, 12)
        });
        float[] source = sine(1000, RATE, 0.1f);
        double inputRms = rms(ByteBuffer.wrap(toBytes(source)).order(ByteOrder.nativeOrder()), 1000);
        double outputRms = rms(process(processor, source), 1000);
        assertEquals(1.995, outputRms / inputRms, 0.06);
    }

    @Test public void preampWorksWithoutAnyBands() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        processor.setConfiguration(true, 6f, new ParametricEqAudioProcessor.Band[0]);
        float[] source = sine(500, RATE, 0.1f);
        double inputRms = rms(ByteBuffer.wrap(toBytes(source)).order(ByteOrder.nativeOrder()), 1000);
        double outputRms = rms(process(processor, source), 1000);
        assertEquals(1.995, outputRms / inputRms, 0.06);
    }

    @Test public void processesBigEndianPcm16WithoutChangingByteOrder() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        AudioProcessor.AudioFormat format =
                new AudioProcessor.AudioFormat(RATE,1,C.ENCODING_PCM_16BIT_BIG_ENDIAN);
        processor.configure(format);
        processor.setConfiguration(true,0f,new ParametricEqAudioProcessor.Band[0]);
        processor.flush();
        ByteBuffer input=ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
        input.put((byte)0x80).put((byte)0x00).put((byte)0x7f).put((byte)0xff).flip();
        processor.queueInput(input);
        ByteBuffer output=processor.getOutput();
        assertEquals(4,output.remaining());
        assertEquals((byte)0x80,output.get());
        assertEquals((byte)0x00,output.get());
        byte high=output.get(), low=output.get();
        int positive=((high&0xff)<<8)|(low&0xff);
        assertTrue(positive >= 32766 && positive <= 32767);
    }

    @Test public void responseModelReportsPeakGainAtCenterFrequency() {
        ParametricEqAudioProcessor.ResponseModel model =
                ParametricEqAudioProcessor.createResponseModel(
                        new ParametricEqAudioProcessor.Band[]{
                                new ParametricEqAudioProcessor.Band(
                                        ParametricEqAudioProcessor.PEAK,1000,6,1,12)
                        },0f,true,RATE);
        assertEquals(6.0,model.responseDb(1000),0.1);
    }

    @Test public void disabledResponseModelIsFlat() {
        ParametricEqAudioProcessor.ResponseModel model =
                ParametricEqAudioProcessor.createResponseModel(
                        new ParametricEqAudioProcessor.Band[0],6f,false,RATE);
        assertEquals(0.0,model.responseDb(1000),0.001);
    }

    @Test public void lowPassSlopeRejectsHighFrequencies() throws Exception {
        ParametricEqAudioProcessor processor = new ParametricEqAudioProcessor();
        processor.setConfiguration(true, 0f, new ParametricEqAudioProcessor.Band[]{
                new ParametricEqAudioProcessor.Band(ParametricEqAudioProcessor.LOW_PASS, 1000, 0, 0.707f, 24)
        });
        float[] source = sine(4000, RATE, 0.1f);
        double outputRms = rms(process(processor, source), 1000);
        assertTrue("24 dB/oct low-pass should attenuate 4 kHz strongly", outputRms < 0.01);
    }

    private byte[] toBytes(float[] values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4).order(ByteOrder.nativeOrder());
        for (float value : values) buffer.putFloat(value);
        return buffer.array();
    }
}
