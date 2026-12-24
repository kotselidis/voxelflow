package io.github.kotselidis.voxelflow.voice;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

final class SampleSpeech {
    private SampleSpeech() {
    }

    public static void main(String[] args) throws IOException {
        String[] lines = {"Run, run, everyone! The storm is coming!", "I won't fall for that again, traveler.",
                "Did you hear? There are ten zombies by the river!", "You lied to me! I left my books outside.",
                "aaaa.", "eeee.", "oooo."};
        Voice voice = args.length > 1 ? new ModelVoice(Path.of(args[1])) : new SpeechSynthesiser();
        voice.speak(lines[0], Speaker.of(new UUID(0, 0), false));
        for (int i = 0; i < lines.length; i++) {
            long start = System.nanoTime();
            short[] samples = voice.speak(lines[i], Speaker.of(new UUID(i, i * 31L), false));
            System.out.printf("%.1f s of speech in %.1f ms: %s  /%s/%n", samples.length / (double) Voice.RATE,
                    (System.nanoTime() - start) / 1e6, lines[i], Pronunciation.of(lines[i]));
            WavFile.write(Path.of(args[0], i + ".wav"), samples);
        }
    }
}
