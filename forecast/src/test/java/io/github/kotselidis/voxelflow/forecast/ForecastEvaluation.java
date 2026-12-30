package io.github.kotselidis.voxelflow.forecast;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.WhirlwindPath;

import java.util.Locale;

/** Watches whirlwinds one after another as the game does, and compares how far each guess is off three seconds later. */
public final class ForecastEvaluation {
    private static final int LENGTH = 90;
    private static final int AHEAD = 3;
    private static final int WHIRLWINDS = 4;

    private ForecastEvaluation() {
    }

    public static void main(String[] args) {
        int firstSeed = Integer.getInteger("seed", 1000);
        int villages = Integer.getInteger("villages", 5);
        int rounds = Integer.getInteger("rounds", 10);
        GpuRuntime.start();
        // Blocks off: by whirlwind, by third of its time, then straight on, turning on and learned.
        double[][][] off = new double[WHIRLWINDS][3][3];
        int[][] count = new int[WHIRLWINDS][3];
        long nanos = 0;
        int updates = 0;
        for (int village = 0; village < villages; village++) {
            Forecaster forecaster = new Forecaster();
            for (int w = 0; w < WHIRLWINDS; w++) {
                WhirlwindPath path = new WhirlwindPath(firstSeed + 100L * village + w);
                Track track = new Track();
                forecaster.watch(track);
                for (int step = 0; step < LENGTH * Forecaster.STEPS_PER_SECOND; step++) {
                    double now = (double) step / Forecaster.STEPS_PER_SECOND;
                    track.add(path.x(now), path.z(now));
                    if (step % 2 == 1) {
                        long start = System.nanoTime();
                        forecaster.learn(rounds);
                        double[] learned = forecaster.forecast(track);
                        nanos += System.nanoTime() - start;
                        updates++;
                        if (learned != null) {
                            int third = step * 3 / (LENGTH * Forecaster.STEPS_PER_SECOND);
                            double x = path.x(now + AHEAD);
                            double z = path.z(now + AHEAD);
                            double[] straight = track.straightOn(AHEAD * Forecaster.STEPS_PER_SECOND);
                            double[] turning = track.turningOn(AHEAD * Forecaster.STEPS_PER_SECOND);
                            off[w][third][0] += Math.hypot(straight[0] - x, straight[1] - z);
                            off[w][third][1] += Math.hypot(turning[0] - x, turning[1] - z);
                            off[w][third][2] += Math.hypot(learned[2 * AHEAD - 2] - x, learned[2 * AHEAD - 1] - z);
                            count[w][third]++;
                        }
                    }
                }
            }
        }
        System.out.println("Blocks off after " + AHEAD + " seconds, by whirlwind and third of its time");
        System.out.println("whirlwind third straight turning learned");
        for (int w = 0; w < WHIRLWINDS; w++) {
            for (int t = 0; t < 3; t++) {
                int n = count[w][t];
                System.out.printf(Locale.ROOT, "%9d %5d %8.2f %7.2f %7.2f%n", w + 1, t + 1, off[w][t][0] / n, off[w][t][1] / n, off[w][t][2] / n);
            }
        }
        System.out.printf(Locale.ROOT, "One update takes %.1f ms on average%n", nanos / 1e6 / updates);
        System.exit(0);
    }
}
