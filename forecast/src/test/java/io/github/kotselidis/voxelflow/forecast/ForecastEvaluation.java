package io.github.kotselidis.voxelflow.forecast;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.Steering;
import io.github.kotselidis.voxelflow.WhirlwindPath;

import java.util.Locale;
import java.util.Random;

/**
 * Watches whirlwinds one after another as the game does, and compares how far each guess is off three seconds later.
 * They wander, or a made-up player steers them, who has the same habits every time.
 */
public final class ForecastEvaluation {
    private static final int LENGTH = 90;
    private static final int AHEAD = 3;
    private static final int WHIRLWINDS = 4;

    private ForecastEvaluation() {
    }

    private static double[][] wandering(long seed) {
        WhirlwindPath path = new WhirlwindPath(seed);
        double[][] way = new double[(LENGTH + AHEAD) * Forecaster.STEPS_PER_SECOND][];
        for (int step = 0; step < way.length; step++) {
            double now = (double) step / Forecaster.STEPS_PER_SECOND;
            way[step] = new double[]{path.x(now), path.z(now)};
        }
        return way;
    }

    /** Goes from one villager to the next. How fast the hand is and how much it swerves is up to the player. */
    private static double[][] steered(long player, int flight) {
        Random habits = new Random(player);
        double turn = 2 + 5 * habits.nextDouble();
        double swerve = 50 * habits.nextDouble();
        double period = 40 + 80 * habits.nextDouble();
        Random random = new Random(player * 31 + flight);
        Steering steering = new Steering();
        double[][] way = new double[(LENGTH + AHEAD) * Forecaster.STEPS_PER_SECOND][];
        double yaw = random.nextDouble() * 360;
        double targetX = 0;
        double targetZ = 0;
        int ticks = Steering.TICKS_PER_SECOND / Forecaster.STEPS_PER_SECOND;
        for (int tick = 0; tick < way.length * ticks; tick++) {
            if (tick % ticks == 0) {
                way[tick / ticks] = new double[]{steering.x(), steering.z()};
            }
            if (Math.hypot(targetX - steering.x(), targetZ - steering.z()) < 9) {
                double radius = Steering.LIMIT * Math.sqrt(random.nextDouble());
                double angle = random.nextDouble() * 2 * Math.PI;
                targetX = radius * Math.cos(angle);
                targetZ = radius * Math.sin(angle);
            }
            double wanted = Math.toDegrees(Math.atan2(steering.x() - targetX, targetZ - steering.z())) + swerve * Math.sin(2 * Math.PI * tick / period);
            yaw += Math.clamp(Math.IEEEremainder(wanted - yaw, 360), -turn, turn);
            steering.step(1, 0, yaw);
        }
        return way;
    }

    public static void main(String[] args) {
        int firstSeed = Integer.getInteger("seed", 1000);
        int villages = Integer.getInteger("villages", 5);
        int rounds = Integer.getInteger("rounds", 10);
        boolean pilots = Boolean.getBoolean("pilots");
        GpuRuntime.start();
        // Blocks off: by whirlwind, by third of its time, then straight on, turning on and learned.
        double[][][] off = new double[WHIRLWINDS][3][3];
        int[][] count = new int[WHIRLWINDS][3];
        long nanos = 0;
        int updates = 0;
        for (int village = 0; village < villages; village++) {
            Forecaster forecaster = new Forecaster();
            for (int w = 0; w < WHIRLWINDS; w++) {
                double[][] way = pilots ? steered(firstSeed + 100L * village, w) : wandering(firstSeed + 100L * village + w);
                Track track = new Track();
                forecaster.watch(track);
                for (int step = 0; step < LENGTH * Forecaster.STEPS_PER_SECOND; step++) {
                    track.add(way[step][0], way[step][1]);
                    if (step % 2 == 1) {
                        long start = System.nanoTime();
                        forecaster.learn(rounds);
                        double[] learned = forecaster.forecast(track);
                        nanos += System.nanoTime() - start;
                        updates++;
                        if (learned != null) {
                            int third = step * 3 / (LENGTH * Forecaster.STEPS_PER_SECOND);
                            double x = way[step + AHEAD * Forecaster.STEPS_PER_SECOND][0];
                            double z = way[step + AHEAD * Forecaster.STEPS_PER_SECOND][1];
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
