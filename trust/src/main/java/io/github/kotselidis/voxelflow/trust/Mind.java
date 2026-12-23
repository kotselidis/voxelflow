package io.github.kotselidis.voxelflow.trust;

import java.util.Random;
import java.util.UUID;

/**
 * A villager's own small network, which judges how likely a warning is to be true. Trained by
 * {@link TrustTrainer}; asking it takes about a microsecond and needs no GPU.
 */
public final class Mind {
    static final int SPEAKER = 8;
    /** Makes who is speaking matter more than any one circumstance. */
    private static final double SPEAKER_LENGTH = 2;
    static final int INPUTS = SPEAKER + Warning.Topic.values().length + 2;
    static final int HIDDEN = 16;

    final float[] inputWeights;
    final float[] inputBias;
    final float[] outputWeights;
    final float outputBias;

    Mind(float[] inputWeights, float[] inputBias, float[] outputWeights, float outputBias) {
        this.inputWeights = inputWeights;
        this.inputBias = inputBias;
        this.outputWeights = outputWeights;
        this.outputBias = outputBias;
    }

    /** From 0, surely a lie, to 1, surely true. */
    public double belief(Warning warning) {
        float[] x = new float[INPUTS];
        encode(warning, x, 0);
        double sum = outputBias;
        for (int h = 0; h < HIDDEN; h++) {
            double in = inputBias[h];
            for (int i = 0; i < INPUTS; i++) {
                in += x[i] * inputWeights[i * HIDDEN + h];
            }
            sum += Math.tanh(in) * outputWeights[h];
        }
        return 1 / (1 + Math.exp(-sum));
    }

    static void encode(Warning w, float[] to, int at) {
        speaker(w.speaker(), to, at);
        to[at + SPEAKER + w.topic().ordinal()] = 1;
        to[at + INPUTS - 2] = w.raining() ? 1 : 0;
        to[at + INPUTS - 1] = w.dark() ? 1 : 0;
    }

    /** A random but fixed direction for each speaker, so that no list of players is needed. */
    private static void speaker(UUID id, float[] to, int at) {
        Random random = new Random(id.getMostSignificantBits() * 31 + id.getLeastSignificantBits());
        double length = 0;
        for (int i = 0; i < SPEAKER; i++) {
            to[at + i] = (float) random.nextGaussian();
            length += to[at + i] * to[at + i];
        }
        for (int i = 0; i < SPEAKER; i++) {
            to[at + i] *= (float) (SPEAKER_LENGTH / Math.sqrt(length));
        }
    }
}
