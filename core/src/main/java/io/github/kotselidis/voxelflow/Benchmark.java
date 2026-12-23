package io.github.kotselidis.voxelflow;

import java.util.Arrays;

/** Median and 95th percentile of complete solves, including transfers. */
public final class Benchmark {
    private static final long WARMUP_NANOS = 1_500_000_000L;
    private static final int RUNS = 30;

    private Benchmark() {
    }

    public static void main(String[] args) {
        System.out.printf("%-12s %8s %12s %12s %12s %12s %8s%n",
                "world", "size", "cpu p50 ms", "cpu p95 ms", "gpu p50 ms", "gpu p95 ms", "cpu/gpu");
        for (int size : new int[]{128, 256, 512, 1024, 2048}) {
            compare("hills", Worlds.hills(size, size, 7));
        }
        compare("serpentine", Worlds.serpentine(256, 256));
    }

    private static void compare(String name, Terrain t) {
        try (FlowFieldSolver cpu = new CpuFlowFieldSolver();
             FlowFieldSolver gpu = new GpuFlowFieldSolver(t.width(), t.depth())) {
            FlowField a = cpu.solve(t);
            FlowField b = gpu.solve(t);
            if (!Arrays.equals(a.distance(), b.distance()) || !Arrays.equals(a.direction(), b.direction())) {
                throw new IllegalStateException("CPU and GPU disagree on " + name + " " + t.width());
            }
            double[] c = time(cpu, t);
            double[] g = time(gpu, t);
            System.out.printf("%-12s %8d %12.2f %12.2f %12.2f %12.2f %7.2fx%n",
                    name, t.width(), c[0], c[1], g[0], g[1], c[0] / g[0]);
        }
    }

    private static double[] time(FlowFieldSolver solver, Terrain t) {
        for (long end = System.nanoTime() + WARMUP_NANOS; System.nanoTime() < end; ) {
            solver.solve(t);
        }
        double[] ms = new double[RUNS];
        for (int i = 0; i < RUNS; i++) {
            long start = System.nanoTime();
            solver.solve(t);
            ms[i] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(ms);
        return new double[]{ms[RUNS / 2], ms[RUNS * 95 / 100]};
    }
}
