package io.github.kotselidis.voxelflow.installer;

/** Told how the installation is going. Throwing from here stops it. */
interface Progress {
    void step(String what);

    void bytes(long done, long total);
}
