package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.ImmutableTaskGraph;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.TornadoExecutionResult;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.WorkerGrid2D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.ByteArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.stream.IntStream;

/** Solves flow fields of one fixed size on the default TornadoVM device. */
public final class GpuFlowFieldSolver implements FlowFieldSolver {
    private static final int PASSES = 12;
    /** How many tiles beyond the pending ones a round also covers, as changes spread during it. */
    private static final int REACH = 4;
    /** How far ahead of the wavefront tiles are relaxed. */
    private static final int WINDOW = 500;

    private final int width;
    private final int depth;
    private final int batch;
    private final int cellsPerMap;
    /** All the maps' rows, one map below the other. */
    private final int rows;
    private final int tiles;
    private final IntArray cells;
    private final IntArray dist;
    private final IntArray links;
    private final IntArray stamps;
    private final IntArray low;
    private final IntArray seen;
    private final IntArray list;
    private final IntArray round = new IntArray(2);
    private final IntArray limits;
    private final WorkerGrid listed;
    private final int[] keys;
    private final int[][] lists;
    private final boolean[] wanted;
    private final ByteArray direction;
    private final TornadoExecutionPlan plan;

    public GpuFlowFieldSolver(int width, int depth) {
        this(width, depth, 1);
    }

    /** @param batch how many fields to solve at once; more are solved in several goes */
    public GpuFlowFieldSolver(int width, int depth, int batch) {
        new Terrain(width, depth); // validates the size
        if (batch < 1) {
            throw new IllegalArgumentException("batch must be positive");
        }
        GpuRuntime.start();
        this.width = width;
        this.depth = depth;
        this.batch = batch;
        cellsPerMap = width * depth;
        rows = Math.multiplyExact(depth, batch);
        int total = Math.multiplyExact(width, rows);
        tiles = total / (Terrain.TILE * Terrain.TILE);
        cells = new IntArray(total);
        dist = new IntArray(total);
        links = new IntArray(total);
        stamps = new IntArray(tiles);
        list = new IntArray(tiles);
        low = new IntArray(tiles);
        seen = new IntArray(tiles);
        limits = new IntArray(batch);
        keys = new int[tiles];
        lists = new int[batch][tiles / batch];
        wanted = new boolean[tiles];
        listed = new WorkerGrid1D(tiles * FlowFieldKernels.GROUP);
        listed.setLocalWork(FlowFieldKernels.GROUP, 1, 1);
        direction = new ByteArray(total);

        KernelContext ctx = new KernelContext();
        GridScheduler grid = new GridScheduler();

        grid.addWorkerGrid("seed.fill", tiled());
        ImmutableTaskGraph seed = new TaskGraph("seed")
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, cells, stamps, low, seen)
                .task("fill", FlowFieldKernels::seed, ctx, cells, dist, links, width, rows, depth)
                .persistOnDevice(links, dist, stamps, low, seen)
                .snapshot();

        TaskGraph relax = new TaskGraph("relax")
                .consumeFromDevice("seed", links, dist, stamps, low, seen)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, list, round, limits);
        for (int k = 0; k < PASSES; k++) {
            grid.addWorkerGrid("relax.pass" + k, listed);
            relax.task("pass" + k, FlowFieldKernels::relax, ctx, links, dist, stamps, low, seen, list, round, limits,
                    width, rows, depth, k);
        }
        relax.persistOnDevice(links, dist)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, stamps, low, seen)
                .transferToHost(DataTransferMode.UNDER_DEMAND, dist);

        grid.addWorkerGrid("steer.directions", tiled());
        ImmutableTaskGraph steer = new TaskGraph("steer")
                .consumeFromDevice("relax", links, dist)
                .task("directions", FlowFieldKernels::directions, ctx, links, dist, direction, width, rows)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, direction)
                .snapshot();

        plan = new TornadoExecutionPlan(seed, relax.snapshot(), steer);
        plan.withGridScheduler(grid);
    }

    private WorkerGrid tiled() {
        WorkerGrid grid = new WorkerGrid2D(width, rows);
        grid.setLocalWork(Terrain.TILE, Terrain.TILE, 1);
        return grid;
    }

    @Override
    public FlowField solve(Terrain terrain) {
        return solveAll(terrain)[0];
    }

    @Override
    public FlowField[] solveAll(Terrain... terrains) {
        FlowField[] fields = new FlowField[terrains.length];
        for (int from = 0; from < terrains.length; from += batch) {
            solveBatch(terrains, from, Math.min(batch, terrains.length - from), fields);
        }
        return fields;
    }

    private void solveBatch(Terrain[] terrains, int from, int count, FlowField[] fields) {
        for (int m = 0; m < count; m++) {
            if (terrains[from + m].width != width || terrains[from + m].depth != depth) {
                throw new IllegalArgumentException("solver was built for " + width + "x" + depth);
            }
        }
        // Only tiles next to a goal start out pending.
        stamps.init(-1);
        low.init(0);
        seen.init(0);
        IntStream.range(0, batch).parallel().forEach(m -> {
            if (m < count) {
                load(terrains[from + m].cells, m);
            } else {
                cells.getSegment().asSlice(4L * m * cellsPerMap, 4L * cellsPerMap).fill((byte) 0);
            }
        });
        plan.withGraph(0).execute();
        TornadoExecutionResult relaxed;
        int first = 1;
        int active = listTiles();
        do {
            round.set(0, first);
            round.set(1, active);
            // Without any goals there is nothing to list, but the distances still have to come back.
            listed.setGlobalWork((long) Math.max(1, active) * FlowFieldKernels.GROUP, 1, 1);
            relaxed = plan.withGraph(1).execute();
            first += PASSES;
            active = listTiles();
        } while (active > 0);
        relaxed.transferToHost(dist);
        plan.withGraph(2).execute();

        IntStream.range(0, count).parallel().forEach(m -> {
            long start = (long) m * cellsPerMap;
            int[] distance = dist.getSegment().asSlice(4 * start, 4L * cellsPerMap).toArray(ValueLayout.JAVA_INT);
            byte[] steps = direction.getSegment().asSlice(start, cellsPerMap).toArray(ValueLayout.JAVA_BYTE);
            fields[from + m] = new FlowField(width, depth, distance, steps);
        });
    }

    /** Lists the tiles that may be due in the next round and returns how many there are. */
    private int listTiles() {
        int[] counts = new int[batch];
        IntStream.range(0, batch).parallel().forEach(m -> counts[m] = listTiles(m));
        int count = 0;
        for (int m = 0; m < batch; m++) {
            for (int i = 0; i < counts[m]; i++) {
                list.set(count++, lists[m][i]);
            }
        }
        return count;
    }

    private int listTiles(int m) {
        int tilesX = width / Terrain.TILE;
        int tilesZ = depth / Terrain.TILE;
        int top = m * tilesZ;
        int front = FlowField.UNREACHABLE;
        for (int z = 0; z < tilesZ; z++) {
            for (int x = 0; x < tilesX; x++) {
                int tile = (top + z) * tilesX + x;
                int last = seen.get(tile);
                int key = FlowField.UNREACHABLE;
                for (int nz = Math.max(0, z - 1); nz <= Math.min(tilesZ - 1, z + 1); nz++) {
                    for (int nx = Math.max(0, x - 1); nx <= Math.min(tilesX - 1, x + 1); nx++) {
                        int from = (top + nz) * tilesX + nx;
                        if (stamps.get(from) >= last) {
                            key = Math.min(key, low.get(from));
                        }
                    }
                }
                keys[tile] = key;
                front = Math.min(front, key);
            }
        }
        if (front == FlowField.UNREACHABLE) {
            return 0;
        }
        limits.set(m, front + WINDOW);
        int furthest = front + WINDOW + PASSES * FlowFieldKernels.ADVANCE;
        int count = 0;
        Arrays.fill(wanted, top * tilesX, (top + tilesZ) * tilesX, false);
        for (int z = 0; z < tilesZ; z++) {
            for (int x = 0; x < tilesX; x++) {
                int key = keys[(top + z) * tilesX + x];
                if (key == FlowField.UNREACHABLE || key > furthest) {
                    continue;
                }
                for (int nz = Math.max(0, z - REACH); nz <= Math.min(tilesZ - 1, z + REACH); nz++) {
                    for (int nx = Math.max(0, x - REACH); nx <= Math.min(tilesX - 1, x + REACH); nx++) {
                        int tile = (top + nz) * tilesX + nx;
                        if (!wanted[tile]) {
                            wanted[tile] = true;
                            lists[m][count++] = tile;
                        }
                    }
                }
            }
        }
        return count;
    }

    private void load(int[] map, int m) {
        MemorySegment.copy(map, 0, cells.getSegment(), ValueLayout.JAVA_INT, 4L * m * cellsPerMap, map.length);
        int tilesX = width / Terrain.TILE;
        int firstTile = m * (depth / Terrain.TILE) * tilesX;
        for (int i = 0; i < map.length; i++) {
            if ((map[i] & Terrain.GOAL) != 0) {
                stamps.set(firstTile + i / width / Terrain.TILE * tilesX + i % width / Terrain.TILE, 0);
            }
        }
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
