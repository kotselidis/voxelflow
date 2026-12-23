package io.github.kotselidis.voxelflow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** How long it takes to give every army a fresh field after all their targets have moved. */
public final class MovingTargetsBenchmark {
    private static final int SIZE = 1024;
    private static final long WARMUP_NANOS = 1_000_000_000L;
    private static final long MEASURE_NANOS = 1_500_000_000L;
    private static final int THREADS = 8;

    private MovingTargetsBenchmark() {
    }

    private interface Round {
        FlowField[] solve(Terrain[] armies) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        System.out.printf("%6s %16s %16s %16s %16s   median (p95) ms per round, %dx%d%n",
                "armies", "cpu, 1 at a time", "cpu, " + THREADS + " threads", "gpu, 1 at a time", "gpu, batched", SIZE, SIZE);
        FlowFieldSolver[] cpus = new FlowFieldSolver[THREADS];
        Arrays.setAll(cpus, i -> new CpuFlowFieldSolver());
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS);
             FlowFieldSolver gpu = new GpuFlowFieldSolver(SIZE, SIZE)) {
            Round parallel = armies -> {
                List<Callable<Void>> work = new ArrayList<>();
                FlowField[] fields = new FlowField[armies.length];
                for (int t = 0; t < THREADS; t++) {
                    int thread = t;
                    work.add(() -> {
                        for (int a = thread; a < armies.length; a += THREADS) {
                            fields[a] = cpus[thread].solve(armies[a]);
                        }
                        return null;
                    });
                }
                for (Future<Void> f : pool.invokeAll(work)) {
                    f.get();
                }
                return fields;
            };
            for (int armies : new int[]{1, 4, 8, 16}) {
                try (FlowFieldSolver batched = new GpuFlowFieldSolver(SIZE, SIZE, armies)) {
                    System.out.printf("%6d %16s %16s %16s %16s%n", armies, time(armies, cpus[0]::solveAll),
                            time(armies, parallel), time(armies, gpu::solveAll), time(armies, batched::solveAll));
                    check(parallel, batched, armies);
                }
            }
        }
    }

    private static void check(Round expected, FlowFieldSolver actual, int count) throws Exception {
        Terrain[] armies = armies(count);
        FlowField[] a = expected.solve(armies);
        FlowField[] b = actual.solveAll(armies);
        for (int i = 0; i < count; i++) {
            if (!Arrays.equals(a[i].distance(), b[i].distance()) || !Arrays.equals(a[i].direction(), b[i].direction())) {
                throw new IllegalStateException("CPU and GPU disagree");
            }
        }
    }

    private static Terrain[] armies(int count) {
        Terrain[] armies = new Terrain[count];
        Arrays.setAll(armies, i -> Worlds.hills(SIZE, SIZE, 7));
        return armies;
    }

    private static String time(int count, Round round) throws Exception {
        Terrain[] armies = armies(count);
        SplittableRandom random = new SplittableRandom(1);
        List<Double> ms = new ArrayList<>();
        long start = System.nanoTime();
        long now;
        while ((now = System.nanoTime()) < start + WARMUP_NANOS + MEASURE_NANOS || ms.size() < 5) {
            for (Terrain t : armies) {
                t.clearGoals();
                int x;
                int z;
                do {
                    x = random.nextInt(SIZE);
                    z = random.nextInt(SIZE);
                } while (!t.isWalkable(x, z));
                t.addGoal(x, z);
            }
            long from = System.nanoTime();
            round.solve(armies);
            if (now > start + WARMUP_NANOS) {
                ms.add((System.nanoTime() - from) / 1e6);
            }
        }
        ms.sort(null);
        return String.format("%.0f (%.0f)", ms.get(ms.size() / 2), ms.get(ms.size() * 95 / 100));
    }
}
