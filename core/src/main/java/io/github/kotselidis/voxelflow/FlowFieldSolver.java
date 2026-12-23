package io.github.kotselidis.voxelflow;

import java.util.Arrays;

/** Every implementation returns exactly the same field for the same terrain. Not thread-safe. */
public interface FlowFieldSolver extends AutoCloseable {
    FlowField solve(Terrain terrain);

    /** Solves several separate terrains; the fields come back in the same order. */
    default FlowField[] solveAll(Terrain... terrains) {
        FlowField[] fields = new FlowField[terrains.length];
        Arrays.setAll(fields, i -> solve(terrains[i]));
        return fields;
    }

    @Override
    default void close() {
    }
}
