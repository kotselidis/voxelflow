package io.github.kotselidis.voxelflow;

/**
 * For every column, the distance to the nearest goal and the neighbour to step to.
 * Neighbours are numbered 0..8 row by row, so 4 means "stay".
 */
public record FlowField(int width, int depth, int[] distance, byte[] direction) {
    public static final int UNREACHABLE = 1 << 29;
    public static final int STAY = 4;

    public int distanceAt(int x, int z) {
        return distance[z * width + x];
    }

    public int stepX(int x, int z) {
        return direction[z * width + x] % 3 - 1;
    }

    public int stepZ(int x, int z) {
        return direction[z * width + x] / 3 - 1;
    }

    public boolean isReachable(int x, int z) {
        return distanceAt(x, z) < UNREACHABLE;
    }
}
