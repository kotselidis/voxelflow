package io.github.kotselidis.voxelflow.voice;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** The computer's default microphone. It is only open between {@link #start} and {@link #stop}. */
public final class SystemMicrophone implements Microphone {
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);

    private final short[] samples = new short[MAX_SECONDS * RATE];
    private int length;
    private TargetDataLine line;
    private Thread reader;

    @Override
    public void start() throws IOException {
        try {
            line = AudioSystem.getTargetDataLine(FORMAT);
            line.open(FORMAT);
            line.start();
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            if (line != null) {
                line.close();
            }
            throw new IOException("No microphone to listen to", e);
        }
        synchronized (this) {
            length = 0;
        }
        TargetDataLine open = line;
        reader = Thread.ofPlatform().name("voxelflow-microphone").daemon().start(() -> read(open));
    }

    private void read(TargetDataLine open) {
        byte[] bytes = new byte[RATE / 10];
        int count;
        while ((count = open.read(bytes, 0, bytes.length)) > 0) {
            synchronized (this) {
                int kept = Math.min(count / 2, samples.length - length);
                ByteBuffer.wrap(bytes, 0, count).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples, length, kept);
                length += kept;
            }
        }
    }

    @Override
    public synchronized short[] soFar() {
        return Arrays.copyOf(samples, length);
    }

    @Override
    public short[] stop() {
        line.stop();
        line.close();
        try {
            reader.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return soFar();
    }
}
