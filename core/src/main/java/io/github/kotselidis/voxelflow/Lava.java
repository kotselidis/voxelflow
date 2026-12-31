package io.github.kotselidis.voxelflow;

/**
 * Lava that runs down a square piece of land, column by column, cools and turns to rock. Heights and depths are in
 * 256ths of a block. Not safe for use by several threads at once.
 */
public interface Lava extends AutoCloseable {
    int BLOCK = 256;
    /** The warmth of fresh lava. */
    int HOT = 4096;
    /** Below this it is rock. */
    int COLD = 1400;
    /** Even fresh lava does not run out thinner than this. */
    int THIN = 10;
    /** How much thicker it is before it runs when it is almost rock. */
    int STIFF = 150;
    /** What sticks to the ground. */
    int RESIDUE = 10;
    /** How fast it cools. */
    int LOSS = 120;

    /** Row by row: the height of the ground, how deep the lava is, and how warm. */
    record State(int[] ground, int[] depth, int[] warmth) {
        public State(int side) {
            this(new int[side * side], new int[side * side], new int[side * side]);
        }
    }

    /**
     * Moves everything on.
     *
     * @param vents how much fresh lava comes up in every column at each step, or less than 0 where there is water
     * @param steps how many steps; lava gets one column further in each at most
     * @param out   what it is like afterwards
     */
    void flow(int[] vents, int steps, State out);

    @Override
    void close();

    /** On the GPU when there is one. */
    static Lava on(int[] ground, int side) {
        return GpuRuntime.isAvailable() ? new GpuLava(ground, side) : new CpuLava(ground, side);
    }
}
