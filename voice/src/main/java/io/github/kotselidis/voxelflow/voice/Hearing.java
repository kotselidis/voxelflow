package io.github.kotselidis.voxelflow.voice;

import com.qxotic.jinfer.models.parakeet.Parakeet;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.file.Path;

/** Writes down speech with a Parakeet model, which jinfer runs in this JVM on the CPU. Not safe for use by several threads at once. */
public final class Hearing implements AutoCloseable {
    /** Anything quieter throughout is taken for silence, in which the model may imagine words. */
    private static final int QUIET = 250;
    private static final int SHORTEST = Microphone.RATE / 5;

    private final Arena arena = Arena.ofShared();
    private final Parakeet model;
    private final Parakeet.State state;

    /** @param weights a Parakeet TDT model as a .gguf file */
    public Hearing(Path weights) throws IOException {
        try {
            model = Parakeet.load(weights, arena);
            if (model.sampleRate() != Microphone.RATE) {
                throw new IOException("Expected " + Microphone.RATE + " samples per second, not " + model.sampleRate());
            }
            state = model.newState();
        } catch (Throwable e) {
            arena.close();
            throw e;
        }
    }

    /** Returns the words in 16-bit samples at {@link Microphone#RATE}, or an empty text if there are none. */
    public String understand(short[] samples) {
        if (samples.length < SHORTEST || loudest(samples) < QUIET) {
            return "";
        }
        float[] pcm = new float[samples.length];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = samples[i] / 32768f;
        }
        return model.transcribe(state, pcm).text().strip();
    }

    public static int loudest(short[] samples) {
        int loudest = 0;
        for (short s : samples) {
            loudest = Math.max(loudest, Math.abs(s));
        }
        return loudest;
    }

    @Override
    public void close() {
        state.close();
        arena.close();
    }
}
