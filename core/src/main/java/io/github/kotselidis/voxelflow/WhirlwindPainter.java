package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.WorkerGrid;
import uk.ac.manchester.tornado.api.WorkerGrid2D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.exceptions.TornadoExecutionPlanException;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;

/**
 * Paints pictures of a whirlwind on the default TornadoVM device, as seen through an upright rectangle that stands at
 * its foot and faces the eye. Needs TornadoVM. Not safe for use by several threads at once.
 */
public final class WhirlwindPainter implements AutoCloseable {
    /** The size of the rectangle in blocks. */
    public static final float HEIGHT = 84;
    public static final float HALF_WIDTH = 30;
    private static final int LOCAL = 8;

    private final int width;
    private final int height;
    private final FloatArray view = new FloatArray(WhirlwindKernels.VIEW);
    private final IntArray pixels;
    private final TornadoExecutionPlan plan;

    /** @param width in pixels, a multiple of 8, as is {@code height} */
    public WhirlwindPainter(int width, int height) {
        if (width < 1 || height < 1 || width % LOCAL != 0 || height % LOCAL != 0) {
            throw new IllegalArgumentException("sides must be multiples of " + LOCAL);
        }
        GpuRuntime.start();
        this.width = width;
        this.height = height;
        pixels = new IntArray(width * height);
        WorkerGrid grid = new WorkerGrid2D(width, height);
        grid.setLocalWork(LOCAL, LOCAL, 1);
        plan = new TornadoExecutionPlan(new TaskGraph("whirlwind")
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, view)
                .task("paint", WhirlwindKernels::paint, new KernelContext(), view, pixels, width, height)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, pixels)
                .snapshot());
        plan.withGridScheduler(new GridScheduler("whirlwind.paint", grid));
    }

    /**
     * The eye's place is relative to the foot of the whirlwind.
     *
     * @param seconds  the time, which moves the dust
     * @param strength 0 when it is not there, 1 when it is fully grown
     * @param flash    how bright the lightning above it is, from 0 to 1
     * @param out      receives the rows from the foot up, as ABGR
     */
    public void paint(float eyeX, float eyeY, float eyeZ, float seconds, float strength, float flash, int[] out) {
        if (out.length != width * height) {
            throw new IllegalArgumentException("expected room for " + width * height + " pixels");
        }
        view.set(0, eyeX);
        view.set(1, eyeY);
        view.set(2, eyeZ);
        view.set(3, seconds);
        view.set(4, strength);
        view.set(5, flash);
        plan.execute();
        MemorySegment.copy(pixels.getSegment(), ValueLayout.JAVA_INT, 0, out, 0, out.length);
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
