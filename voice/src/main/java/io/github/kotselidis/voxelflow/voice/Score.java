package io.github.kotselidis.voxelflow.voice;

import java.util.Arrays;

/** How pitch, resonances and hiss change while a line is spoken, in steps of 5 ms. */
final class Score {
    static final int STEPS_PER_SECOND = 200;
    /** Turns of the voice so far, pitch, three resonances, voice, middle of the hiss, its width, its loudness. */
    static final int FIELDS = 9;
    private static final int GLIDE = 5;

    final float[] steps;
    final int count;

    private Score(float[] steps, int count) {
        this.steps = steps;
        this.count = count;
    }

    static Score of(String text, Speaker speaker, int maxSteps) {
        String sounds = Pronunciation.of(text);
        float[][] raw = new float[maxSteps][];
        float[] pitch = new float[maxSteps];
        int n = 0;
        int sentence = 0;
        boolean isQuestion = text.strip().endsWith("?");
        boolean isShout = text.contains("!");
        int accents = 0;
        for (int s = 0; s < sounds.length() && n < maxSteps - 20; s++) {
            char c = sounds.charAt(s);
            Sound sound = Sound.of(c);
            // Glides like the one in "time" share the time of one vowel.
            boolean isGlide = sound.isVowel() && s + 1 < sounds.length() && Sound.of(sounds.charAt(s + 1)).isVowel();
            boolean ends = s + 1 >= sounds.length() || " .,".indexOf(sounds.charAt(s + 1)) >= 0;
            double millis = sound.millis() * (isGlide ? 0.8 : 1) * (ends && sound.isVowel() ? 1.25 : 1) / speaker.pace();
            int length = Math.max(2, (int) Math.round(millis * STEPS_PER_SECOND / 1000));
            if (sound.isVowel() && (s == 0 || !Sound.of(sounds.charAt(s - 1)).isVowel())) {
                accents++;
            }
            for (int i = 0; i < length && n < maxSteps - 20; i++, n++) {
                raw[n] = new float[]{sound.f1() * speaker.size(), sound.f2() * speaker.size(), sound.f3() * speaker.size(),
                        sound.voice(), sound.hiss(), sound.hissWidth(), sound.breath()};
                double t = (n - sentence) / (double) STEPS_PER_SECOND;
                double fall = Math.exp(-t * 0.35) * 0.3;
                double accent = (accents % 2 == 1 ? 0.16 : 0) * speaker.lilt();
                pitch[n] = (float) (speaker.pitch() * (isShout ? 1.18 : 1) * (0.85 + fall + accent
                        + 0.012 * Math.sin(t * 2 * Math.PI * 5.5)));
            }
            if (c == '.') {
                sentence = n;
                accents = 0;
            }
        }
        if (isQuestion) {
            for (int i = Math.max(0, n - 60); i < n; i++) {
                pitch[i] *= 1 + 0.45f * (i - Math.max(0, n - 60)) / 60;
            }
        }
        float[] silence = {500, 1500, 2500, 0, 3000, 1500, 0};
        Arrays.fill(raw, n, Math.min(maxSteps, n + 10), silence);
        n = Math.min(maxSteps, n + 10);
        for (int i = 1; i < n; i++) {
            pitch[i] = pitch[i] == 0 ? pitch[i - 1] : pitch[i - 1] + (pitch[i] - pitch[i - 1]) * 0.12f;
        }
        float[] steps = new float[n * FIELDS];
        double turns = 0;
        for (int i = 0; i < n; i++) {
            steps[i * FIELDS] = (float) (turns % 1);
            steps[i * FIELDS + 1] = pitch[i];
            float next = pitch[Math.min(i + 1, n - 1)];
            turns += (pitch[i] + next) / 2.0 / STEPS_PER_SECOND;
            for (int f = 0; f < 7; f++) {
                // Resonances glide, while bursts and hisses start sharply.
                int reach = f < 3 ? GLIDE : f == 3 ? 2 : f == 6 ? 1 : 0;
                float sum = 0;
                for (int d = -reach; d <= reach; d++) {
                    sum += raw[Math.clamp(i + d, 0, n - 1)][f];
                }
                steps[i * FIELDS + 2 + f] = sum / (2 * reach + 1);
            }
        }
        return new Score(steps, n);
    }
}
