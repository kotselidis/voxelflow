package io.github.kotselidis.voxelflow.voice;

import java.util.Arrays;

final class Loudness {
    private Loudness() {
    }

    /** Brings every line to the same loudness. */
    static short[] level(float[] sum) {
        float[] sizes = new float[sum.length];
        for (int i = 0; i < sum.length; i++) {
            sizes[i] = Math.abs(sum[i]);
        }
        Arrays.sort(sizes);
        // Ignores the few highest peaks, which are rounded off instead.
        float loud = sizes.length == 0 ? 1 : Math.max(1e-6f, sizes[(int) (sizes.length * 0.995)]);
        short[] pcm = new short[sum.length];
        for (int i = 0; i < sum.length; i++) {
            pcm[i] = (short) (Math.tanh(sum[i] / loud * 1.1) * 28000);
        }
        return pcm;
    }
}
