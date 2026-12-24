package io.github.kotselidis.voxelflow.voice;

import com.qxotic.jinfer.SpeechOptions;
import com.qxotic.jinfer.media.Media;
import com.qxotic.jinfer.models.inflect2.Inflect2;
import com.qxotic.jinfer.models.inflect2.InflectTTS;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Speaks with an Inflect 2 speech model, which jinfer runs in this JVM on the CPU. */
public final class ModelVoice implements Voice {
    private static final double MIN_SPEED = 0.5;
    private static final double MAX_SPEED = 2;

    private final Arena arena = Arena.ofShared();
    private final InflectTTS model;
    private final Inflect2.State state;

    /** @param folder holds the model, a .gguf file, and its lexicon.bin */
    public ModelVoice(Path folder) throws IOException {
        Path weights;
        try (Stream<Path> files = Files.list(folder)) {
            weights = files.filter(f -> f.toString().endsWith(".gguf")).sorted().findFirst()
                    .orElseThrow(() -> new IOException("No .gguf file in " + folder));
        }
        try {
            Path lexicon = folder.resolve("lexicon.bin");
            model = InflectTTS.load(weights, arena, lexicon).phonemizer(WordSounds.with(lexicon));
            if (model.sampleRate() != RATE) {
                throw new IOException("Expected " + RATE + " samples per second, not " + model.sampleRate());
            }
            state = model.newState();
        } catch (Throwable e) {
            arena.close();
            throw e;
        }
    }

    @Override
    public short[] speak(String text, Speaker speaker) {
        if (Pronunciation.of(text).isBlank()) {
            return new short[0];
        }
        // The model has one voice. Playing it faster or slower makes a smaller or bigger person of it, so it
        // first speaks slower or faster by as much.
        double shift = speaker.shift();
        double speed = Math.clamp(speaker.pace() / shift, MIN_SPEED, MAX_SPEED);
        List<float[]> parts = new ArrayList<>();
        model.seed(Float.floatToIntBits(speaker.pitch())).speak(state, Pronunciation.spokenForm(text), SpeechOptions.speed(speed), (Media.Audio a) -> parts.add(a.pcm()));
        int length = parts.stream().mapToInt(p -> p.length).sum();
        float[] whole = new float[length];
        int at = 0;
        for (float[] part : parts) {
            System.arraycopy(part, 0, whole, at, part.length);
            at += part.length;
        }
        return Loudness.level(resample(whole, shift));
    }

    static float[] resample(float[] in, double step) {
        float[] out = new float[(int) (in.length / step)];
        for (int i = 0; i < out.length; i++) {
            double at = i * step;
            int n = (int) at;
            float part = (float) (at - n);
            out[i] = in[n] * (1 - part) + in[Math.min(n + 1, in.length - 1)] * part;
        }
        return out;
    }

    @Override
    public void close() {
        state.close();
        arena.close();
    }
}
