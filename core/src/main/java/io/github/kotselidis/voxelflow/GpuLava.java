package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.TornadoExecutionResult;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/** Lava on the default TornadoVM device. Needs TornadoVM. */
public final class GpuLava implements Lava {
    private static final int LOCAL = 64;

    private final IntArray ground;
    private final IntArray depth;
    private final IntArray warmth;
    private final IntArray vents;
    private final TornadoExecutionPlan plan;

    /** @param side a multiple of 8 */
    public GpuLava(int[] ground, int side) {
        int count = side * side;
        if (ground.length != count || side % 8 != 0) {
            throw new IllegalArgumentException("the side must be a multiple of 8, and the ground a square");
        }
        GpuRuntime.start();
        this.ground = new IntArray(count);
        depth = new IntArray(count);
        warmth = new IntArray(count);
        vents = new IntArray(count);
        IntArray leaving = new IntArray(4 * count);
        IntArray nextDepth = new IntArray(count);
        IntArray nextWarmth = new IntArray(count);
        MemorySegment.copy(ground, 0, this.ground.getSegment(), ValueLayout.JAVA_INT, 0, count);
        depth.init(0);
        warmth.init(0);
        vents.init(0);
        leaving.init(0);
        nextDepth.init(0);
        nextWarmth.init(0);
        KernelContext context = new KernelContext();
        WorkerGrid grid = new WorkerGrid1D(count);
        grid.setLocalWork(LOCAL, 1, 1);
        plan = new TornadoExecutionPlan(new TaskGraph("lava")
                .transferToDevice(DataTransferMode.FIRST_EXECUTION, this.ground, depth, warmth, leaving, nextDepth, nextWarmth)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, vents)
                .task("pour", LavaKernels::pour, context, this.ground, depth, warmth, leaving, side, count)
                .task("settle", LavaKernels::settle, context, depth, warmth, leaving, vents, nextDepth, nextWarmth, side, count)
                .task("harden", LavaKernels::harden, context, this.ground, depth, warmth, nextDepth, nextWarmth, count)
                .transferToHost(DataTransferMode.UNDER_DEMAND, this.ground, depth, warmth)
                .snapshot());
        GridScheduler scheduler = new GridScheduler();
        scheduler.addWorkerGrid("lava.pour", grid);
        scheduler.addWorkerGrid("lava.settle", grid);
        scheduler.addWorkerGrid("lava.harden", grid);
        plan.withGridScheduler(scheduler);
    }

    @Override
    public void flow(int[] vents, int steps, State out) {
        MemorySegment.copy(vents, 0, this.vents.getSegment(), ValueLayout.JAVA_INT, 0, vents.length);
        TornadoExecutionResult result = null;
        for (int i = 0; i < steps; i++) {
            result = plan.execute();
        }
        if (result != null) {
            result.transferToHost(ground, depth, warmth);
        }
        copy(ground, out.ground());
        copy(depth, out.depth());
        copy(warmth, out.warmth());
    }

    private static void copy(IntArray from, int[] to) {
        MemorySegment.copy(from.getSegment(), ValueLayout.JAVA_INT, 0, to, 0, to.length);
    }

    @Override
    public void close() {
        try {
            plan.close();
        } catch (TornadoExecutionPlanException e) {
            throw new IllegalStateException(e);
        }
    }
}
