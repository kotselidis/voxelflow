package io.github.kotselidis.voxelflow.voice;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * GPU kernel for speech. Every sample is worked out on its own, as a sum of sine waves: the harmonics of the voice,
 * shaped by the resonances of the mouth, plus a band of unrelated tones for hisses.
 */
final class VoiceKernels {
    static final int RATE = 24000;
    static final int SAMPLES_PER_STEP = RATE / Score.STEPS_PER_SECOND;
    static final int TONES = 96;
    /** Keeps the work bounded however low the pitch. */
    private static final int MOST_HARMONICS = 100;
    private static final float TWO_PI = 6.2831855f;

    private VoiceKernels() {
    }

    /** length holds the number of steps; tones holds pairs of a frequency and a starting point in turns. */
    static void speak(KernelContext ctx, FloatArray steps, IntArray length, FloatArray tones, FloatArray samples) {
        int id = ctx.globalIdx;
        if (id < samples.getSize()) {
            float sum = 0;
            int step = id / SAMPLES_PER_STEP;
            if (step + 1 < length.get(0)) {
                float share = (id - step * SAMPLES_PER_STEP) / (float) SAMPLES_PER_STEP;
                int a = step * Score.FIELDS;
                int b = a + Score.FIELDS;
                float pitch = steps.get(a + 1);
                float seconds = share / Score.STEPS_PER_SECOND;
                float turns = steps.get(a) + seconds * (pitch + 0.5f * share * (steps.get(b + 1) - pitch));
                float f1 = mix(steps.get(a + 2), steps.get(b + 2), share);
                float f2 = mix(steps.get(a + 3), steps.get(b + 3), share);
                float f3 = mix(steps.get(a + 4), steps.get(b + 4), share);
                float voice = mix(steps.get(a + 5), steps.get(b + 5), share);
                float middle = mix(steps.get(a + 6), steps.get(b + 6), share);
                float width = mix(steps.get(a + 7), steps.get(b + 7), share);
                float breath = mix(steps.get(a + 8), steps.get(b + 8), share);
                int harmonics = TornadoMath.min(MOST_HARMONICS, (int) (5200 / TornadoMath.max(pitch, 50f)));
                for (int k = 1; k <= harmonics; k++) {
                    float f = k * pitch;
                    float shape = resonance(f, f1, 80) + 0.6f * resonance(f, f2, 110) + 0.35f * resonance(f, f3, 170);
                    float turn = k * turns;
                    turn = turn - TornadoMath.floor(turn);
                    sum += voice * shape * TornadoMath.sin(TWO_PI * turn) / TornadoMath.sqrt((float) k);
                }
                float hiss = 0;
                float time = id / (float) RATE;
                for (int k = 0; k < TONES; k++) {
                    float f = tones.get(2 * k);
                    float away = (f - middle) / width;
                    float turn = f * time + tones.get(2 * k + 1);
                    turn = turn - TornadoMath.floor(turn);
                    hiss += TornadoMath.exp(-away * away) * TornadoMath.sin(TWO_PI * turn);
                }
                sum += breath * 0.22f * hiss;
            }
            samples.set(id, sum);
        }
    }

    private static float mix(float a, float b, float share) {
        return a + (b - a) * share;
    }

    /** How strongly the mouth lets {@code f} through, 1 at the middle of the resonance. */
    private static float resonance(float f, float middle, float width) {
        float away = (f - middle) / width;
        return 1 / TornadoMath.sqrt(1 + away * away);
    }
}
