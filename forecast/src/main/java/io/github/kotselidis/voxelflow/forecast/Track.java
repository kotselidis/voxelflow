package io.github.kotselidis.voxelflow.forecast;

import java.util.Arrays;

/** Where something has been, looked at in equal steps of time, as x and z in turns. */
public final class Track {
    private double[] places = new double[64];
    private int size;

    public void add(double x, double z) {
        if (2 * size == places.length) {
            places = Arrays.copyOf(places, 2 * places.length);
        }
        places[2 * size] = x;
        places[2 * size + 1] = z;
        size++;
    }

    public int size() {
        return size;
    }

    public double x(int step) {
        return places[2 * step];
    }

    public double z(int step) {
        return places[2 * step + 1];
    }

    /** Straight on from the latest place, at the latest speed. */
    public double[] straightOn(int steps) {
        return straightOn(size - 1, steps);
    }

    double[] straightOn(int from, int steps) {
        int before = Math.max(0, from - 1);
        return new double[]{x(from) + (x(from) - x(before)) * steps, z(from) + (z(from) - z(before)) * steps};
    }

    /** From the latest place at the latest speed, and turning on as it did last. */
    public double[] turningOn(int steps) {
        return turningOn(size - 1, steps);
    }

    double[] turningOn(int from, int steps) {
        if (from < 2) {
            return straightOn(from, steps);
        }
        double dx = x(from) - x(from - 1);
        double dz = z(from) - z(from - 1);
        double before = Math.atan2(z(from - 1) - z(from - 2), x(from - 1) - x(from - 2));
        double turn = Math.IEEEremainder(Math.atan2(dz, dx) - before, 2 * Math.PI);
        double x = x(from);
        double z = z(from);
        for (int i = 1; i <= steps; i++) {
            x += dx * Math.cos(turn * i) - dz * Math.sin(turn * i);
            z += dx * Math.sin(turn * i) + dz * Math.cos(turn * i);
        }
        return new double[]{x, z};
    }
}
