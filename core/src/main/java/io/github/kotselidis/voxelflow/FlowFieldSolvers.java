package io.github.kotselidis.voxelflow;

/** Picks a solver for the machine and the size of the map. */
public final class FlowFieldSolvers {
    /** Smaller maps solve in a few milliseconds on the CPU, so the GPU is left to the renderer. */
    static final int GPU_THRESHOLD = 512 * 512;

    private FlowFieldSolvers() {
    }

    public static FlowFieldSolver create(int width, int depth) {
        return (long) width * depth >= GPU_THRESHOLD && GpuRuntime.isAvailable()
                ? new GpuFlowFieldSolver(width, depth)
                : new CpuFlowFieldSolver();
    }
}
