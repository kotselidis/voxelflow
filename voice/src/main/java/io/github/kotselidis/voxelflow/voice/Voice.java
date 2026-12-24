package io.github.kotselidis.voxelflow.voice;

/** Turns lines of text into sound. Not safe for use by several threads at once. */
public interface Voice extends AutoCloseable {
    /** Samples per second. */
    int RATE = 24_000;

    /** Returns 16-bit samples at {@link #RATE}, or none if there is nothing to say. */
    short[] speak(String text, Speaker speaker);

    @Override
    default void close() {
    }
}
