package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.ImmutableTaskGraph;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.TornadoExecutionResult;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid2D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.ByteArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/** Solves flow fields of one fixed size on the default TornadoVM device. */
public final class GpuFlowFieldSolver implements FlowFieldSolver {
    private static final int PASSES = 16;

    private final int width;
    private final int depth;
    private final int tiles;
    private final IntArray cells;
    private final IntArray dist;
    private final IntArray links;
    private final IntArray stamps;
    private final IntArray base = new IntArray(1);
    private final ByteArray direction;
    private final TornadoExecutionPlan plan;

    public GpuFlowFieldSolver(int width, int depth) {
        new Terrain(width, depth); // validates the size
        startRuntime();
        this.width = width;
        this.depth = depth;
        int total = width * depth;
        tiles = total / (Terrain.TILE * Terrain.TILE);
        cells = new IntArray(total);
        dist = new IntArray(total);
        links = new IntArray(total);
        stamps = new IntArray(tiles + 1);
        direction = new ByteArray(total);

        KernelContext ctx = new KernelContext();
        GridScheduler grid = new GridScheduler();

        grid.addWorkerGrid("seed.fill", tiled());
        ImmutableTaskGraph seed = new TaskGraph("seed")
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, cells, stamps)
                .task("fill", FlowFieldKernels::seed, ctx, cells, dist, links, width, depth)
                .persistOnDevice(links, dist, stamps)
                .snapshot();

        TaskGraph relax = new TaskGraph("relax")
                .consumeFromDevice("seed", links, dist, stamps)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, base);
        for (int k = 0; k < PASSES; k++) {
            grid.addWorkerGrid("relax.pass" + k, tiled());
            relax.task("pass" + k, FlowFieldKernels::relax, ctx, links, dist, stamps, base, width, depth, k);
        }
        relax.persistOnDevice(links, dist)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, stamps)
                .transferToHost(DataTransferMode.UNDER_DEMAND, dist);

        grid.addWorkerGrid("steer.directions", tiled());
        ImmutableTaskGraph steer = new TaskGraph("steer")
                .consumeFromDevice("relax", links, dist)
                .task("directions", FlowFieldKernels::directions, ctx, links, dist, direction, width, depth)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, direction)
                .snapshot();

        plan = new TornadoExecutionPlan(seed, relax.snapshot(), steer);
        plan.withGridScheduler(grid);
    }

    /**
     * TornadoVM finds its drivers through the thread's context class loader, which inside a game
     * may be one that cannot see them.
     */
    private static void startRuntime() {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        thread.setContextClassLoader(TornadoExecutionPlan.class.getClassLoader());
        try {
            TornadoExecutionPlan.getDefaultDevice();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    private WorkerGrid tiled() {
        WorkerGrid grid = new WorkerGrid2D(width, depth);
        grid.setLocalWork(Terrain.TILE, Terrain.TILE, 1);
        return grid;
    }

    @Override
    public FlowField solve(Terrain t) {
        if (t.width != width || t.depth != depth) {
            throw new IllegalArgumentException("solver was built for " + width + "x" + depth);
        }
        MemorySegment.copy(t.cells, 0, cells.getSegment(), ValueLayout.JAVA_INT, 0, t.cells.length);
        // Pass 1 looks for stamps of 0 or newer, so only tiles near a goal start active.
        stamps.init(-1);
        for (int i = 0; i < t.cells.length; i++) {
            if ((t.cells[i] & Terrain.GOAL) != 0) {
                stamps.set(i / width / Terrain.TILE * (width / Terrain.TILE) + i % width / Terrain.TILE, 0);
            }
        }
        plan.withGraph(0).execute();
        TornadoExecutionResult relaxed;
        int first = 1;
        do {
            base.set(0, first);
            relaxed = plan.withGraph(1).execute();
            first += PASSES;
        } while (stamps.get(tiles) == first - 1);
        relaxed.transferToHost(dist);
        plan.withGraph(2).execute();

        int[] distance = dist.getSegment().toArray(ValueLayout.JAVA_INT);
        byte[] steps = direction.getSegment().toArray(ValueLayout.JAVA_BYTE);
        return new FlowField(width, depth, distance, steps);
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
