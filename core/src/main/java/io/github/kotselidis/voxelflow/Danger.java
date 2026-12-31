package io.github.kotselidis.voxelflow;

/**
 * Something that moves and is best avoided. It holds the places where it is now and will be soon, as x and z in turns.
 */
public record Danger(double... places) implements Hazard {
    /** Closer than this a step costs the most. */
    private static final double CORE = 12;
    /** Farther away than this it does not matter. */
    public static final double REACH = 34;

    /** Whoever is closer than this runs. */
    public static final double FEAR = REACH + 6;

    @Override
    public boolean isNear(double x, double z) {
        return distance(x, z) < FEAR;
    }

    /** How far (x, z) is from the closest of its places. */
    public double distance(double x, double z) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i < places.length; i += 2) {
            least = Math.min(least, Math.hypot(places[i] - x, places[i + 1] - z));
        }
        return least;
    }

    @Override
    public void mark(Terrain terrain, int originX, int originZ) {
        double lowX = Double.MAX_VALUE;
        double lowZ = Double.MAX_VALUE;
        double highX = -Double.MAX_VALUE;
        double highZ = -Double.MAX_VALUE;
        for (int i = 0; i < places.length; i += 2) {
            lowX = Math.min(lowX, places[i]);
            highX = Math.max(highX, places[i]);
            lowZ = Math.min(lowZ, places[i + 1]);
            highZ = Math.max(highZ, places[i + 1]);
        }
        int toX = (int) Math.min(terrain.width() - 1, highX + REACH - originX);
        int toZ = (int) Math.min(terrain.depth() - 1, highZ + REACH - originZ);
        for (int z = (int) Math.max(0, lowZ - REACH - originZ); z <= toZ; z++) {
            for (int x = (int) Math.max(0, lowX - REACH - originX); x <= toX; x++) {
                double share = (REACH - distance(originX + x + 0.5, originZ + z + 0.5)) / (REACH - CORE);
                if (share > 0) {
                    terrain.raiseCost(x, z, 1 + (int) Math.round((Terrain.MAX_COST - 1) * Math.min(1, share)));
                }
            }
        }
    }
}
