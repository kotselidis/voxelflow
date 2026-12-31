package io.github.kotselidis.voxelflow;

import java.util.Random;

/** The shape of a volcano: steeper towards the top, with ridges, a crater and gullies that lead lava down. */
public final class VolcanoShape {
    private static final int GULLIES = 3;
    private static final int WAVES = 5;

    private final int radius;
    private final int height;
    private final int crater;
    private final double[] gullies = new double[GULLIES];
    private final double[] phases = new double[WAVES];

    /**
     * @param radius of the foot, in blocks
     * @param height of the rim
     * @param crater the radius of the crater
     * @param towards the angle that the deepest gully points at
     */
    public VolcanoShape(int radius, int height, int crater, double towards, long seed) {
        this.radius = radius;
        this.height = height;
        this.crater = crater;
        Random random = new Random(seed);
        for (int i = 0; i < GULLIES; i++) {
            gullies[i] = towards + (i == 0 ? 0 : i * 2 * Math.PI / GULLIES + random.nextDouble() - 0.5);
        }
        for (int i = 0; i < WAVES; i++) {
            phases[i] = random.nextDouble() * 2 * Math.PI;
        }
    }

    public int radius() {
        return radius;
    }

    public int height() {
        return height;
    }

    public int crater() {
        return crater;
    }

    /** How many blocks it adds to the ground this far from its middle. */
    public double rise(double dx, double dz) {
        double r = Math.hypot(dx, dz);
        double angle = Math.atan2(dz, dx);
        double ridges = 0;
        for (int i = 0; i < WAVES; i++) {
            ridges += Math.sin(angle * (2 * i + 3) + phases[i] + r * 0.05 * (i - 2)) / (i + 2);
        }
        double edge = radius * (1 + 0.07 * ridges);
        if (r >= edge) {
            return 0;
        }
        double share = (r - crater) / (edge - crater);
        double rise = height * Math.pow(1 - Math.max(0, share), 1.55);
        rise += ridges * 1.4 * Math.min(1, Math.max(0, share) * 4) * (1 - Math.max(0, share));
        // Down into the crater, whose floor is flat.
        double floor = crater * 0.8;
        if (r < crater) {
            rise -= floor * Math.min(1, (1 - r / crater) * 2.2);
        }
        for (int i = 0; i < GULLIES; i++) {
            double aside = Math.abs(Math.IEEEremainder(angle - gullies[i], 2 * Math.PI)) * Math.max(r, 1);
            if (r > crater * 0.6) {
                double wide = 1.6 + r * 0.05;
                double deep = (i == 0 ? 3.2 : 2.2) * Math.min(1, height / 24.0) * Math.exp(-aside * aside / (wide * wide));
                rise -= deep * (r < crater ? 0.6 : 1 - Math.max(0, share));
            }
        }
        return Math.max(0, rise);
    }
}
