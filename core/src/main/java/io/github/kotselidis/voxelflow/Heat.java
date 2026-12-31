package io.github.kotselidis.voxelflow;

/** Hot ground of any shape on a square map, such as a stream of lava. */
public final class Heat implements Hazard {
    /** Closer than this, in blocks, a step costs the most. */
    private static final int CORE = 3;
    /** One step straight ahead; one across a corner counts 4. */
    private static final int STEP = 3;
    private static final int FAR = 1 << 20;

    private final int originX;
    private final int originZ;
    private final int side;
    private final int reach;
    private final int[] distance;

    /**
     * @param hot   row by row
     * @param reach whoever is closer than this, in blocks, runs
     */
    public Heat(boolean[] hot, int side, int originX, int originZ, int reach) {
        this.reach = reach;
        this.side = side;
        this.originX = originX;
        this.originZ = originZ;
        distance = new int[side * side];
        for (int i = 0; i < distance.length; i++) {
            distance[i] = hot[i] ? 0 : FAR;
        }
        for (int z = 0; z < side; z++) {
            for (int x = 0; x < side; x++) {
                int i = z * side + x;
                distance[i] = Math.min(distance[i], Math.min(Math.min(at(x - 1, z) + STEP, at(x, z - 1) + STEP),
                        Math.min(at(x - 1, z - 1), at(x + 1, z - 1)) + STEP + 1));
            }
        }
        for (int z = side - 1; z >= 0; z--) {
            for (int x = side - 1; x >= 0; x--) {
                int i = z * side + x;
                distance[i] = Math.min(distance[i], Math.min(Math.min(at(x + 1, z) + STEP, at(x, z + 1) + STEP),
                        Math.min(at(x + 1, z + 1), at(x - 1, z + 1)) + STEP + 1));
            }
        }
    }

    private int at(int x, int z) {
        return x < 0 || z < 0 || x >= side || z >= side ? FAR : distance[z * side + x];
    }

    /** About how many blocks it is from the closest hot place on the map. */
    public double distance(double x, double z) {
        return at((int) Math.floor(x) - originX, (int) Math.floor(z) - originZ) / (double) STEP;
    }

    @Override
    public boolean isNear(double x, double z) {
        return distance(x, z) < reach;
    }

    @Override
    public void mark(Terrain terrain, int originX, int originZ) {
        int shiftX = this.originX - originX;
        int shiftZ = this.originZ - originZ;
        for (int z = Math.max(0, -shiftZ); z < Math.min(side, terrain.depth() - shiftZ); z++) {
            for (int x = Math.max(0, -shiftX); x < Math.min(side, terrain.width() - shiftX); x++) {
                double share = (reach - at(x, z) / (double) STEP) / (reach - CORE);
                if (share > 0) {
                    terrain.raiseCost(x + shiftX, z + shiftZ, 1 + (int) Math.round((Terrain.MAX_COST - 1) * Math.min(1, share)));
                }
            }
        }
    }
}
