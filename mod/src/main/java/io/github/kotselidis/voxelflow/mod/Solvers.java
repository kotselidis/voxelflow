package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.CpuFlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.FlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.Terrain;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Solves flow fields on the GPU or the CPU, and times both. The fields are the same either way. Solving and closing
 * happen on the solver thread; everything else may be called from any.
 */
public final class Solvers {
    /** The middle one of this many times is shown, so that a slow start is soon forgotten. */
    private static final int LATEST = 9;

    private static final int CPU_WARM_UP = 10;

    /** The usual times in milliseconds for maps of this size, 0 while unknown. */
    public record Times(int width, int depth, boolean onGpu, double gpu, double cpu, long solved) {
    }

    // Only touched by the solver thread.
    private final CpuFlowFieldSolver cpu = new CpuFlowFieldSolver();
    private FlowFieldSolver gpu;
    private int gpuWidth;
    private int gpuDepth;
    private boolean cpuIsWarm;
    private final Deque<Double> gpuTimes = new ArrayDeque<>();
    private final Deque<Double> cpuTimes = new ArrayDeque<>();

    /** Null to go by the size of the map. */
    private volatile Boolean wanted;
    private volatile Times times = new Times(0, 0, false, 0, 0, 0);
    private volatile double lastMillis;
    private long counted;
    private volatile int perSecond;

    /** Returns false when there is no GPU to use. */
    public boolean use(boolean onGpu) {
        if (onGpu && !GpuRuntime.isAvailable()) {
            return false;
        }
        wanted = onGpu;
        return true;
    }

    /** What {@link #use} was last told, or null when the size of the map decides. */
    Boolean wanted() {
        return wanted;
    }

    /** Goes by the size of the map again. */
    public void useBest() {
        wanted = null;
    }

    public Times times() {
        return times;
    }

    /** Called every second. */
    void count() {
        long solved = times.solved;
        perSecond = (int) (solved - counted);
        counted = solved;
    }

    int perSecond() {
        return perSecond;
    }

    double lastMillis() {
        return lastMillis;
    }

    FlowField solve(Terrain terrain) {
        int width = terrain.width();
        int depth = terrain.depth();
        Boolean choice = wanted;
        boolean onGpu = choice != null ? choice : FlowFieldSolvers.prefersGpu(width, depth);
        boolean first = false;
        if (onGpu && (gpu == null || gpuWidth != width || gpuDepth != depth)) {
            close();
            gpu = FlowFieldSolvers.gpu(width, depth);
            gpuWidth = width;
            gpuDepth = depth;
            first = true;
        }
        if (choice != null && !onGpu && !cpuIsWarm) {
            // Java gets faster while it runs, and whoever compares the two wants to know how fast it really is.
            for (int i = 0; i < CPU_WARM_UP; i++) {
                cpu.solve(terrain);
            }
            cpuIsWarm = true;
        }
        long start = System.nanoTime();
        FlowField field = (onGpu ? gpu : cpu).solve(terrain);
        double millis = (System.nanoTime() - start) / 1e6;
        lastMillis = millis;
        Times last = times;
        if (last.width != width || last.depth != depth) {
            last = new Times(width, depth, onGpu, 0, 0, last.solved);
            gpuTimes.clear();
            cpuTimes.clear();
        }
        // The first time on the GPU includes compiling for it.
        times = new Times(width, depth, onGpu,
                onGpu && !first ? usual(gpuTimes, millis) : last.gpu,
                onGpu ? last.cpu : usual(cpuTimes, millis), last.solved + 1);
        VoxelFlowMod.LOGGER.debug("Solved {}x{} on the {} in {} ms", width, depth, onGpu ? "GPU" : "CPU", millis);
        return field;
    }

    private static double usual(Deque<Double> latest, double now) {
        latest.add(now);
        if (latest.size() > LATEST) {
            latest.removeFirst();
        }
        return latest.stream().sorted().skip(latest.size() / 2).findFirst().orElseThrow();
    }

    void close() {
        if (gpu != null) {
            gpu.close();
            gpu = null;
        }
    }
}
