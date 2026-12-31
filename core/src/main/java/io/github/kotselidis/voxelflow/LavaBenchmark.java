package io.github.kotselidis.voxelflow;

import java.util.Arrays;

/** Compares the CPU and the GPU at moving lava. */
public final class LavaBenchmark {
    private static final int STEPS = 8;
    private static final int WARM_UP = 60;
    private static final int RUNS = 200;

    private LavaBenchmark() {
    }

    public static void main(String[] args) {
        for (int side : new int[]{128, 256, 512}) {
            int[] ground = new int[side * side];
            int[] vents = new int[side * side];
            VolcanoShape shape = new VolcanoShape(44, 46, 9, 0, 1);
            for (int i = 0; i < ground.length; i++) {
                int x = i % side - side / 2;
                int z = i / side - side / 2;
                ground[i] = (int) (shape.rise(x, z) * Lava.BLOCK);
                vents[i] = Math.hypot(x, z) < 4 ? 60 : 0;
            }
            try (Lava cpu = new CpuLava(ground, side)) {
                System.out.printf("%d by %d, %d steps: CPU %.2f ms", side, side, STEPS, median(cpu, vents, side));
            }
            if (GpuRuntime.isAvailable()) {
                try (Lava gpu = new GpuLava(ground, side)) {
                    System.out.printf(", GPU %.2f ms", median(gpu, vents, side));
                }
            }
            System.out.println();
        }
    }

    private static double median(Lava lava, int[] vents, int side) {
        Lava.State state = new Lava.State(side);
        double[] millis = new double[RUNS];
        for (int i = -WARM_UP; i < RUNS; i++) {
            long start = System.nanoTime();
            lava.flow(vents, STEPS, state);
            if (i >= 0) {
                millis[i] = (System.nanoTime() - start) / 1e6;
            }
        }
        Arrays.sort(millis);
        return millis[RUNS / 2];
    }
}
