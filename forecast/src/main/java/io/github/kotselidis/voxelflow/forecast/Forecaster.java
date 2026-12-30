package io.github.kotselidis.voxelflow.forecast;

import ai.beestream.jitnn.Grad;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.nn.GRU;
import ai.beestream.jitnn.nn.Linear;
import ai.beestream.jitnn.nn.optim.Adam;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Learns with jitNN how something moves while it is watched, and says where it will be. The network only learns how
 * far off it would be to keep turning as now, so before it has seen anything, it says just that.
 * Use from one thread.
 */
public final class Forecaster {
    public static final int STEPS_PER_SECOND = 4;
    /** How many seconds ahead it looks. */
    public static final int SECONDS = 4;
    /** How many moves it looks back on. */
    static final int PAST = 16;
    private static final int AHEAD = SECONDS * STEPS_PER_SECOND;
    private static final int HIDDEN = 32;
    private static final int BATCH = 128;
    private static final float LEARNING_RATE = 0.005f;
    /** Tracks watched before this many are forgotten. */
    private static final int REMEMBERED = 8;
    /** Blocks per step and blocks that make about 1 for the network. */
    private static final double MOVE = 1.5;
    private static final double MISS = 5;

    /** What was there to see at one moment, turned so that the latest move points along x. */
    private record View(double x, double z, double cos, double sin) {
        static View at(Track track, int step) {
            double dx = track.x(step) - track.x(step - 1);
            double dz = track.z(step) - track.z(step - 1);
            double length = Math.hypot(dx, dz);
            return length < 1e-6 ? new View(track.x(step), track.z(step), 1, 0)
                    : new View(track.x(step), track.z(step), dx / length, dz / length);
        }

        double along(double dx, double dz) {
            return dx * cos + dz * sin;
        }

        double across(double dx, double dz) {
            return dz * cos - dx * sin;
        }
    }

    private final GRU memory = new GRU(2, HIDDEN, 1, 1);
    private final Linear answer = new Linear(HIDDEN, 2 * SECONDS, 2);
    private final Adam adam;
    private final Random random = new Random(3);
    private final List<Track> tracks = new ArrayList<>();

    public Forecaster() {
        answer.weight().copyFrom(new float[2 * SECONDS * HIDDEN]);
        answer.bias().copyFrom(new float[2 * SECONDS]);
        List<Tensor> parameters = new ArrayList<>(memory.parameters());
        parameters.addAll(answer.parameters());
        adam = new Adam(parameters, LEARNING_RATE);
    }

    /** Starts to watch something new. What was learned before is kept. */
    public void watch(Track track) {
        tracks.add(track);
        if (tracks.size() > REMEMBERED) {
            tracks.removeFirst();
        }
    }

    /** Learns from everything seen so far. Returns how far off it was, or NaN if there was too little to learn from. */
    public float learn(int rounds) {
        // How many moments of each track have both a past and a future.
        int[] moments = tracks.stream().mapToInt(t -> Math.max(0, t.size() - PAST - AHEAD)).toArray();
        int all = 0;
        for (int m : moments) {
            all += m;
        }
        if (all == 0) {
            return Float.NaN;
        }
        float loss = 0;
        for (int round = 0; round < rounds; round++) {
            float[] in = new float[PAST * BATCH * 2];
            float[] out = new float[BATCH * 2 * SECONDS];
            for (int b = 0; b < BATCH; b++) {
                int pick = random.nextInt(all);
                int t = 0;
                while (pick >= moments[t]) {
                    pick -= moments[t++];
                }
                // Turning left is learned from turning right as well.
                example(tracks.get(t), PAST + pick, random.nextBoolean() ? 1 : -1, b, in, out);
            }
            Tensor miss = forward(Tensor.of(in, PAST, BATCH, 2), BATCH).sub(Tensor.of(out, BATCH, 2 * SECONDS)).square().mean();
            miss.backward();
            adam.step();
            loss = miss.item();
            adam.zeroGrad();
        }
        return loss;
    }

    /** Where it will be after each of the next seconds, as x and z in turns, or null after too short a look. */
    public double[] forecast(Track track) {
        int now = track.size() - 1;
        if (now < PAST) {
            return null;
        }
        float[] in = new float[PAST * 2];
        View view = past(track, now, 1, 0, 1, in);
        float[] off = Grad.inference(() -> forward(Tensor.of(in, PAST, 1, 2), 1)).toFloatArray();
        double[] places = new double[2 * SECONDS];
        for (int s = 0; s < SECONDS; s++) {
            double[] guess = track.turningOn((s + 1) * STEPS_PER_SECOND);
            double along = off[2 * s] * MISS;
            double across = off[2 * s + 1] * MISS;
            places[2 * s] = guess[0] + along * view.cos - across * view.sin;
            places[2 * s + 1] = guess[1] + along * view.sin + across * view.cos;
        }
        return places;
    }

    private Tensor forward(Tensor past, int batch) {
        return answer.forward(memory.forward(past, null, null).h().reshape(batch, HIDDEN));
    }

    private static View past(Track track, int now, int mirror, int b, int batch, float[] in) {
        View view = View.at(track, now);
        for (int i = 0; i < PAST; i++) {
            int step = now - PAST + 1 + i;
            double dx = track.x(step) - track.x(step - 1);
            double dz = track.z(step) - track.z(step - 1);
            in[2 * (i * batch + b)] = (float) (view.along(dx, dz) / MOVE);
            in[2 * (i * batch + b) + 1] = (float) (mirror * view.across(dx, dz) / MOVE);
        }
        return view;
    }

    private static void example(Track track, int now, int mirror, int b, float[] in, float[] out) {
        View view = past(track, now, mirror, b, BATCH, in);
        for (int s = 0; s < SECONDS; s++) {
            int ahead = (s + 1) * STEPS_PER_SECOND;
            double[] guess = track.turningOn(now, ahead);
            double dx = track.x(now + ahead) - guess[0];
            double dz = track.z(now + ahead) - guess[1];
            out[2 * (b * SECONDS + s)] = (float) (view.along(dx, dz) / MISS);
            out[2 * (b * SECONDS + s) + 1] = (float) (mirror * view.across(dx, dz) / MISS);
        }
    }
}
