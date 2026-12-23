package io.github.kotselidis.voxelflow.trust;

import ai.beestream.jitnn.F;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.nn.optim.Adam;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Trains many villagers' networks at once with jitNN, each on what that villager has been through.
 * Use from one thread.
 */
public final class TrustTrainer {
    /** How many villagers learn together. */
    static final int BATCH = 64;
    /** A villager learns from its latest experiences only. */
    public static final int REMEMBERED = 16;
    /** Imagined honest strangers, so that villagers start out trusting. */
    private static final int STRANGERS = 32;
    private static final int SAMPLES = REMEMBERED + STRANGERS;
    /** To a trusting villager, somebody's only false alarm was more likely an honest mistake. */
    private static final float HONEST_MISTAKE = 0.75f;
    private static final int STEPS = 150;
    private static final float LEARNING_RATE = 0.03f;

    /** @param trusting forgives more easily */
    public record Pupil(UUID id, boolean trusting, List<Experience> experiences) {
    }

    private final Tensor inputWeights = Tensor.parameter(Tensor.zeros(BATCH, Mind.INPUTS, Mind.HIDDEN));
    private final Tensor inputBias = Tensor.parameter(Tensor.zeros(BATCH, 1, Mind.HIDDEN));
    private final Tensor outputWeights = Tensor.parameter(Tensor.zeros(BATCH, Mind.HIDDEN, 1));
    private final Tensor outputBias = Tensor.parameter(Tensor.zeros(BATCH, 1, 1));

    /** Returns a mind for each pupil, in the same order. */
    public List<Mind> train(List<Pupil> pupils) {
        List<Mind> minds = new ArrayList<>();
        for (int first = 0; first < pupils.size(); first += BATCH) {
            minds.addAll(trainBatch(pupils.subList(first, Math.min(pupils.size(), first + BATCH))));
        }
        return minds;
    }

    private List<Mind> trainBatch(List<Pupil> pupils) {
        float[] inputs = new float[BATCH * SAMPLES * Mind.INPUTS];
        float[] truths = new float[BATCH * SAMPLES];
        float[] weights = new float[BATCH * SAMPLES];
        float[] w1 = new float[BATCH * Mind.INPUTS * Mind.HIDDEN];
        float[] w2 = new float[BATCH * Mind.HIDDEN];
        float[] b1 = new float[BATCH * Mind.HIDDEN];
        for (int p = 0; p < pupils.size(); p++) {
            Pupil pupil = pupils.get(p);
            Random random = new Random(pupil.id.getLeastSignificantBits());
            for (int i = 0; i < Mind.INPUTS * Mind.HIDDEN; i++) {
                w1[p * Mind.INPUTS * Mind.HIDDEN + i] = (float) random.nextGaussian() * 0.3f;
            }
            for (int i = 0; i < Mind.HIDDEN; i++) {
                w2[p * Mind.HIDDEN + i] = (float) random.nextGaussian() * 0.3f;
                b1[p * Mind.HIDDEN + i] = (float) random.nextGaussian() * 0.3f;
            }
            Warning.Topic[] topics = Warning.Topic.values();
            for (int s = 0; s < STRANGERS; s++) {
                Warning w = new Warning(new UUID(random.nextLong(), random.nextLong()), topics[s % topics.length],
                        random.nextBoolean(), random.nextBoolean());
                put(p, s, w, 1, 0.2f, inputs, truths, weights);
            }
            List<Experience> all = pupil.experiences;
            List<Experience> recent = all.subList(Math.max(0, all.size() - REMEMBERED), all.size());
            for (int e = 0; e < recent.size(); e++) {
                // The latest counts most.
                float weight = (float) Math.pow(0.85, recent.size() - 1 - e);
                Experience now = recent.get(e);
                float truth = now.wasTrue() ? 1 : pupil.trusting && falseAlarms(all, now) == 1 ? HONEST_MISTAKE : 0;
                put(p, STRANGERS + e, now.warning(), truth, weight, inputs, truths, weights);
            }
        }
        inputWeights.copyFrom(w1);
        inputBias.copyFrom(b1);
        outputWeights.copyFrom(w2);
        outputBias.copyFrom(new float[BATCH]);
        Tensor x = Tensor.of(inputs, BATCH, SAMPLES, Mind.INPUTS);
        Tensor y = Tensor.of(truths, BATCH, SAMPLES, 1);
        Tensor w = Tensor.of(weights, BATCH, SAMPLES, 1);
        Adam adam = new Adam(List.of(inputWeights, inputBias, outputWeights, outputBias), LEARNING_RATE);
        for (int step = 0; step < STEPS; step++) {
            Tensor hidden = x.matmul(inputWeights).add(inputBias).tanh();
            Tensor belief = hidden.matmul(outputWeights).add(outputBias);
            Tensor loss = F.binaryCrossEntropyWithLogits(belief, y, F.Reduction.NONE).mul(w).sum();
            loss.backward();
            adam.step();
            loss.item();
            adam.zeroGrad();
        }
        w1 = inputWeights.toFloatArray();
        b1 = inputBias.toFloatArray();
        w2 = outputWeights.toFloatArray();
        float[] b2 = outputBias.toFloatArray();
        List<Mind> minds = new ArrayList<>();
        for (int p = 0; p < pupils.size(); p++) {
            int size = Mind.INPUTS * Mind.HIDDEN;
            minds.add(new Mind(Arrays.copyOfRange(w1, p * size, (p + 1) * size),
                    Arrays.copyOfRange(b1, p * Mind.HIDDEN, (p + 1) * Mind.HIDDEN),
                    Arrays.copyOfRange(w2, p * Mind.HIDDEN, (p + 1) * Mind.HIDDEN), b2[p]));
        }
        return minds;
    }

    private static long falseAlarms(List<Experience> all, Experience like) {
        return all.stream().filter(e -> !e.wasTrue() && e.warning().speaker().equals(like.warning().speaker())).count();
    }

    private static void put(int pupil, int sample, Warning warning, float truth, float weight,
                            float[] inputs, float[] truths, float[] weights) {
        int i = pupil * SAMPLES + sample;
        Mind.encode(warning, inputs, i * Mind.INPUTS);
        truths[i] = truth;
        weights[i] = weight;
    }
}
