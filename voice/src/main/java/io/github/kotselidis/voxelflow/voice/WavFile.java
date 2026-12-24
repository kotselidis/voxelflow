package io.github.kotselidis.voxelflow.voice;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

public final class WavFile {
    private WavFile() {
    }

    /** For samples at {@link Voice#RATE}. */
    public static void write(Path file, short[] samples) throws IOException {
        write(file, samples, Voice.RATE);
    }

    public static void write(Path file, short[] samples, int rate) throws IOException {
        ByteBuffer bytes = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        bytes.asShortBuffer().put(samples);
        Files.createDirectories(file.toAbsolutePath().getParent());
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(bytes.array()),
                new AudioFormat(rate, 16, 1, true, false), samples.length), AudioFileFormat.Type.WAVE, file.toFile());
    }
}
