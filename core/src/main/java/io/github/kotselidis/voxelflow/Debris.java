package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * Thousands of loose pieces that a whirlwind picks up, moved on the default TornadoVM device, where they stay from one
 * step to the next. Needs TornadoVM. Not safe for use by several threads at once.
 */
public final class Debris implements AutoCloseable {
    private static final int LOCAL = 64;

    /**
     * What a step results in. For each piece, {@code places} holds x, y, z and the seconds it has left, none while it
     * is not there; {@code speeds} holds x, y, z in blocks per second and the size.
     */
    public record State(float[] places, float[] speeds, int[] colors) {
        public State(int count) {
            this(new float[4 * count], new float[4 * count], new int[count]);
        }
    }

    private final int count;
    private final int side;
    private final FloatArray scene = new FloatArray(DebrisKernels.SCENE);
    private final FloatArray land;
    private final IntArray cover;
    private final FloatArray places;
    private final FloatArray speeds;
    private final IntArray colors;
    private final TornadoExecutionPlan plan;
    private int turn;

    /**
     * @param count how many pieces, a multiple of 64
     * @param side  how many columns wide the land is
     */
    public Debris(int count, int side) {
        if (count < 1 || count % LOCAL != 0 || side < 1) {
            throw new IllegalArgumentException("the count must be a multiple of " + LOCAL);
        }
        GpuRuntime.start();
        this.count = count;
        this.side = side;
        land = new FloatArray(side * side);
        cover = new IntArray(side * side);
        places = new FloatArray(4 * count);
        speeds = new FloatArray(4 * count);
        colors = new IntArray(count);
        places.init(0);
        speeds.init(0);
        colors.init(0);
        WorkerGrid grid = new WorkerGrid1D(count);
        grid.setLocalWork(LOCAL, 1, 1);
        plan = new TornadoExecutionPlan(new TaskGraph("debris")
                .transferToDevice(DataTransferMode.FIRST_EXECUTION, places, speeds, colors)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, scene, land, cover)
                .task("step", DebrisKernels::step, new KernelContext(), scene, land, cover, places, speeds, colors, count, side)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, places, speeds, colors)
                .snapshot());
        plan.withGridScheduler(new GridScheduler("debris.step", grid));
    }

    /**
     * Row by row, for the square around the origin.
     *
     * @param heights of the ground
     * @param colors  of what lies there, or 0 for nothing that can be picked up
     */
    public void setLand(float[] heights, int[] colors) {
        if (heights.length != side * side || colors.length != side * side) {
            throw new IllegalArgumentException("expected " + side * side + " columns");
        }
        MemorySegment.copy(heights, 0, land.getSegment(), ValueLayout.JAVA_FLOAT, 0, heights.length);
        MemorySegment.copy(colors, 0, cover.getSegment(), ValueLayout.JAVA_INT, 0, colors.length);
    }

    /**
     * Moves every piece on.
     *
     * @param seconds  how far
     * @param time     the same as for {@link WhirlwindPainter#paint}, for the debris to follow its bends
     * @param footX    where the whirlwind touches the ground
     * @param moveX    how fast it moves, in blocks per second
     * @param strength 0 when it is not there, 1 when it is fully grown
     */
    public void step(float seconds, float time, float footX, float footY, float footZ, float moveX, float moveZ,
                     float strength, State out) {
        scene.set(0, seconds);
        scene.set(1, time);
        scene.set(2, footX);
        scene.set(3, footY);
        scene.set(4, footZ);
        scene.set(5, moveX);
        scene.set(6, moveZ);
        scene.set(7, strength);
        // Makes chance fall differently each time.
        scene.set(8, 100 + turn);
        turn = (turn + 1) % 4096;
        plan.execute();
        MemorySegment.copy(places.getSegment(), ValueLayout.JAVA_FLOAT, 0, out.places, 0, 4 * count);
        MemorySegment.copy(speeds.getSegment(), ValueLayout.JAVA_FLOAT, 0, out.speeds, 0, 4 * count);
        MemorySegment.copy(colors.getSegment(), ValueLayout.JAVA_INT, 0, out.colors, 0, count);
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
