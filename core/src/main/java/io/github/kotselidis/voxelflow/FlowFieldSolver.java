package io.github.kotselidis.voxelflow;

/** Every implementation returns exactly the same field for the same terrain. Not thread-safe. */
public interface FlowFieldSolver extends AutoCloseable {
    FlowField solve(Terrain terrain);

    @Override
    default void close() {
    }
}
