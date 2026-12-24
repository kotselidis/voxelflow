package io.github.kotselidis.voxelflow.voice;

import java.io.IOException;
import java.nio.file.Path;

final class SampleHearing {
    private static final int SECONDS = 5;

    private SampleHearing() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        try (Hearing hearing = new Hearing(Path.of(args[0]))) {
            Microphone microphone = new SystemMicrophone();
            microphone.start();
            System.out.println("Say something. Listening for " + SECONDS + " seconds.");
            Thread.sleep(SECONDS * 1000);
            short[] samples = microphone.stop();
            long start = System.nanoTime();
            String text = hearing.understand(samples);
            System.out.printf("Heard in %.0f ms: \"%s\"%n", (System.nanoTime() - start) / 1e6, text);
            int loudest = Hearing.loudest(samples);
            System.out.println(loudest == 0 ? "The microphone is silent. This program may not be allowed to use it."
                    : "Loudest sound: " + loudest * 100 / 32768 + "% of the most the microphone can record");
        }
    }
}
