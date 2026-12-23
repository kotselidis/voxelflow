package io.github.kotselidis.voxelflow.trust;

/** A warning and how it turned out. */
public record Experience(Warning warning, boolean wasTrue) {
}
