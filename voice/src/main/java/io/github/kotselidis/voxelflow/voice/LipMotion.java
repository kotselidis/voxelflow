package io.github.kotselidis.voxelflow.voice;

import java.util.Arrays;

/** How a mouth moves while it says a line. */
public final class LipMotion {
    /** Steps a second. */
    private static final int RATE = 50;
    private static final int LETTERS_PER_SECOND = 14;

    private final float[] open;
    private final float[] wide;

    private LipMotion(float[] open, float[] wide) {
        this.open = smooth(open);
        this.wide = smooth(wide);
    }

    /** Follows the sound: loud is open, and hissing sounds are wide. */
    public static LipMotion of(short[] samples, int samplesPerSecond) {
        int step = Math.max(1, samplesPerSecond / RATE);
        int count = (samples.length + step - 1) / step;
        float[] open = new float[count];
        float[] wide = new float[count];
        for (int i = 0; i < count; i++) {
            double sum = 0;
            int crossings = 0;
            int end = Math.min(samples.length, (i + 1) * step);
            for (int j = i * step; j < end; j++) {
                sum += (double) samples[j] * samples[j];
                if (j > i * step && samples[j] < 0 != samples[j - 1] < 0) {
                    crossings++;
                }
            }
            open[i] = (float) Math.sqrt(sum / (end - i * step));
            wide[i] = Math.clamp((crossings * (float) RATE - 1500) / 4000, 0f, 1f);
        }
        float[] sorted = open.clone();
        Arrays.sort(sorted);
        float loud = count == 0 ? 0 : sorted[(int) ((count - 1) * 0.95)];
        for (int i = 0; i < count; i++) {
            open[i] = loud < 1 ? 0 : Math.min(1, open[i] / loud) * (1 - 0.5f * wide[i]);
        }
        return new LipMotion(open, wide);
    }

    /** For a line that nobody hears: goes by its letters. */
    public static LipMotion of(String text) {
        int steps = RATE / LETTERS_PER_SECOND;
        float[] open = new float[text.length() * steps];
        float[] wide = new float[open.length];
        for (int i = 0; i < open.length; i++) {
            char c = Character.toLowerCase(text.charAt(i / steps));
            open[i] = "ao".indexOf(c) >= 0 ? 1 : "eiuy".indexOf(c) >= 0 ? 0.65f : "mbp".indexOf(c) >= 0 || !Character.isLetter(c) ? 0 : 0.35f;
            wide[i] = "eis".indexOf(c) >= 0 ? 0.8f : 0;
        }
        return new LipMotion(open, wide);
    }

    private static float[] smooth(float[] values) {
        float[] out = new float[values.length];
        for (int i = 0; i < out.length; i++) {
            float before = values[Math.max(0, i - 1)];
            float after = values[Math.min(out.length - 1, i + 1)];
            out[i] = 0.25f * before + 0.5f * values[i] + 0.25f * after;
        }
        return out;
    }

    public double seconds() {
        return open.length / (double) RATE;
    }

    /** From 0, shut, to 1. */
    public float open(double seconds) {
        return at(open, seconds);
    }

    /** From 0, round, to 1. */
    public float wide(double seconds) {
        return at(wide, seconds);
    }

    private static float at(float[] values, double seconds) {
        double place = seconds * RATE;
        int i = (int) Math.floor(place);
        if (i < 0 || i >= values.length) {
            return 0;
        }
        float next = i + 1 < values.length ? values[i + 1] : 0;
        return values[i] + (next - values[i]) * (float) (place - i);
    }
}
