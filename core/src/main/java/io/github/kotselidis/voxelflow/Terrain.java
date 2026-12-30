package io.github.kotselidis.voxelflow;

/**
 * The walkable surface of a square-celled world, one packed int per column:
 * bits 0-7 movement cost (0 = blocked), bits 8-23 floor height, bit 24 goal.
 * Dimensions must be multiples of {@link #TILE}.
 */
public final class Terrain {
    public static final int TILE = 16;
    public static final int MAX_COST = 15;
    static final int GOAL = 1 << 24;

    final int width;
    final int depth;
    final int[] cells;

    public Terrain(int width, int depth) {
        if (width <= 0 || depth <= 0 || width % TILE != 0 || depth % TILE != 0) {
            throw new IllegalArgumentException("dimensions must be positive multiples of " + TILE);
        }
        this.width = width;
        this.depth = depth;
        this.cells = new int[Math.multiplyExact(width, depth)];
    }

    public int width() {
        return width;
    }

    public int depth() {
        return depth;
    }

    /** Sets a walkable column. {@code height} is relative to the bottom of the world. */
    public void setWalkable(int x, int z, int height, int cost) {
        if (cost < 1 || cost > MAX_COST) {
            throw new IllegalArgumentException("cost must be in 1.." + MAX_COST);
        }
        if (height < 0 || height > 0xFFFF) {
            throw new IllegalArgumentException("height must be in 0..65535");
        }
        cells[index(x, z)] = cost | height << 8;
    }

    public void setBlocked(int x, int z) {
        cells[index(x, z)] = 0;
    }

    public Terrain copy() {
        Terrain copy = new Terrain(width, depth);
        System.arraycopy(cells, 0, copy.cells, 0, cells.length);
        return copy;
    }

    /** Makes a walkable column cost at least this much to enter; blocked ones stay blocked. */
    public void raiseCost(int x, int z, int cost) {
        if (cost < 1 || cost > MAX_COST) {
            throw new IllegalArgumentException("cost must be in 1.." + MAX_COST);
        }
        int i = index(x, z);
        int now = cost(cells[i]);
        if (now != 0 && now < cost) {
            cells[i] = cells[i] & ~0xFF | cost;
        }
    }

    /** Marks a walkable column as a destination. */
    public void addGoal(int x, int z) {
        int i = index(x, z);
        if (cost(cells[i]) == 0) {
            throw new IllegalArgumentException("goal is blocked");
        }
        cells[i] |= GOAL;
    }

    public void clearGoals() {
        for (int i = 0; i < cells.length; i++) {
            cells[i] &= ~GOAL;
        }
    }

    public boolean isWalkable(int x, int z) {
        return cost(cells[index(x, z)]) != 0;
    }

    /** The floor height given to {@link #setWalkable}; 0 for blocked columns. */
    public int height(int x, int z) {
        return cells[index(x, z)] >> 8 & 0xFFFF;
    }

    /** What it costs to enter a column; 0 for blocked ones. */
    public int cost(int x, int z) {
        return cost(cells[index(x, z)]);
    }

    int index(int x, int z) {
        if (x < 0 || z < 0 || x >= width || z >= depth) {
            throw new IndexOutOfBoundsException("(" + x + ", " + z + ")");
        }
        return z * width + x;
    }

    static int cost(int cell) {
        return cell & 0xFF;
    }

    /** A step may climb one block and drop up to three. */
    static boolean canStep(int from, int to) {
        int rise = ((to >> 8) & 0xFFFF) - ((from >> 8) & 0xFFFF);
        return (from & 0xFF) != 0 && (to & 0xFF) != 0 && rise <= 1 && rise >= -3;
    }
}
