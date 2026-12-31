package io.github.kotselidis.voxelflow.hands;

/**
 * One hand in a picture.
 *
 * @param points x and y of its 21 points in dots of the picture, and how near each one is. 0 is the wrist, then come
 *               four for each finger from the thumb on, the tip last
 * @param sure   0 to 1
 */
public record Hand(float[] points, float sure) {
    public static final int POINTS = 21;
    static final int WRIST = 0;
    public static final int THUMB_TIP = 4;
    public static final int INDEX_TIP = 8;
    /** Where the middle finger begins, which hardly moves when the fingers do. */
    static final int PALM = 9;
    /** Where the four fingers begin. The thumb does what it wants. */
    private static final int[] FINGERS = {5, 9, 13, 17};

    public double x(int point) {
        return points[3 * point];
    }

    public double y(int point) {
        return points[3 * point + 1];
    }

    /** From the wrist to the middle finger, in dots. The whole hand is about twice as long. */
    public double size() {
        return apart(WRIST, PALM);
    }

    double apart(int a, int b) {
        return Math.hypot(x(a) - x(b), y(a) - y(b));
    }

    /** The tip of a bent finger is nearer to the wrist than its middle. */
    private boolean isStretched(int finger) {
        return apart(WRIST, finger + 3) > 1.05 * apart(WRIST, finger + 1);
    }

    /** How many of the four fingers are stretched. */
    int stretched() {
        int n = 0;
        for (int finger : FINGERS) {
            n += isStretched(finger) ? 1 : 0;
        }
        return n;
    }

    boolean isPointing() {
        return isStretched(FINGERS[0]);
    }

    public boolean isFist() {
        return stretched() == 0;
    }

    /** Whether thumb and index finger touch, or nearly, while another is up, as they touch in a fist too. It takes less to go on than to begin. */
    public boolean isPinching(boolean already) {
        int up = 0;
        for (int i = 1; i < FINGERS.length; i++) {
            up += isStretched(FINGERS[i]) ? 1 : 0;
        }
        return up >= 1 && apart(THUMB_TIP, INDEX_TIP) < (already ? 0.55 : 0.36) * size();
    }
}
