package io.github.kotselidis.voxelflow;

import java.util.Random;

/** The way of a whirlwind that wanders round a circle. The same seed always gives the same way. */
public final class WhirlwindPath {
    /** Its usual distance from the middle, in blocks. */
    public static final double RADIUS = 54;
    /** How much closer or farther it may get. */
    public static final double SWAY = 12;
    private static final double SECONDS_AROUND = 100;
    private static final double START = -2.2;

    private final double[] rates = new double[4];
    private final double[] phases = new double[4];

    public WhirlwindPath(long seed) {
        Random random = new Random(seed * 0x9E3779B97F4A7C15L);
        double[] shortest = {13, 7.5, 12, 7};
        double[] longest = {20, 11, 19, 10};
        for (int i = 0; i < rates.length; i++) {
            rates[i] = 2 * Math.PI / (shortest[i] + (longest[i] - shortest[i]) * random.nextDouble());
            phases[i] = 2 * Math.PI * random.nextDouble();
        }
    }

    public double x(double seconds) {
        return radius(seconds) * Math.cos(angle(seconds));
    }

    public double z(double seconds) {
        return radius(seconds) * Math.sin(angle(seconds));
    }

    private double radius(double t) {
        return RADIUS + SWAY * (0.65 * Math.sin(rates[0] * t + phases[0]) + 0.35 * Math.sin(rates[1] * t + phases[1]));
    }

    private double angle(double t) {
        return START + 2 * Math.PI * t / SECONDS_AROUND + sway(0.11, 2, t) + sway(0.05, 3, t);
    }

    /** Nothing at the start. */
    private double sway(double size, int i, double t) {
        return size * (Math.sin(rates[i] * t + phases[i]) - Math.sin(phases[i]));
    }
}
