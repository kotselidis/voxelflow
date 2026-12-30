package io.github.kotselidis.voxelflow;

/**
 * Moves a whirlwind the way a player wants. It is heavy, so it takes a while to speed up, to turn and to stop.
 * Places are in blocks from the middle of the ground it is kept on.
 */
public final class Steering {
    /** It gets no farther than this from the middle. */
    public static final double LIMIT = 84;
    /** Its highest speed, in blocks per second. */
    public static final double SPEED = 10;
    public static final int TICKS_PER_SECOND = 20;
    /** It starts this far south of the middle, so that nobody is caught before they see it. */
    public static final double START = 70;
    /** How much of the way to the wanted speed it gets in one tick. */
    private static final double GRIP = 0.07;

    private double x;
    private double z = START;
    private double moveX;
    private double moveZ;

    /**
     * One tick further.
     *
     * @param ahead 1 to go where the player looks, -1 to go back
     * @param left  1 to go left, -1 to go right
     * @param yaw   where the player looks, in the game's degrees: 0 is along z, 90 against x
     */
    public void step(double ahead, double left, double yaw) {
        double sin = Math.sin(Math.toRadians(yaw));
        double cos = Math.cos(Math.toRadians(yaw));
        double wantedX = left * cos - ahead * sin;
        double wantedZ = left * sin + ahead * cos;
        double scale = SPEED / TICKS_PER_SECOND / Math.max(1, Math.hypot(wantedX, wantedZ));
        moveX += (wantedX * scale - moveX) * GRIP;
        moveZ += (wantedZ * scale - moveZ) * GRIP;
        double nextX = x + moveX;
        double nextZ = z + moveZ;
        double away = Math.hypot(nextX, nextZ);
        if (away > LIMIT) {
            // It slides along the edge.
            nextX *= LIMIT / away;
            nextZ *= LIMIT / away;
        }
        moveX = nextX - x;
        moveZ = nextZ - z;
        x = nextX;
        z = nextZ;
    }

    public double x() {
        return x;
    }

    public double z() {
        return z;
    }
}
