package io.github.kotselidis.voxelflow.voice;

import java.io.IOException;

/** Where a player's speech comes from, as 16-bit samples. */
public interface Microphone {
    /** Samples per second. */
    int RATE = 16_000;
    /** Nothing after this is kept. */
    int MAX_SECONDS = 15;

    /** Starts listening afresh. */
    void start() throws IOException;

    /** Everything since the start. */
    short[] soFar();

    /** Stops listening and returns everything since the start. */
    short[] stop();
}
