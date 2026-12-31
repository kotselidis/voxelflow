package io.github.kotselidis.voxelflow.hands;

/** Hands to test with, drawn as points: palm to the camera, fingers up. */
public final class Poses {
    private static final double[][] FINGERS = {{-0.30, -0.95}, {-0.10, -1.0}, {0.12, -0.95}, {0.32, -0.85}};
    private static final double[] JOINTS = {0, 0.45, 0.72, 1};

    private Poses() {
    }

    /** @param x and y of the tip of the index finger. @param size from the wrist to the middle of the hand, in dots */
    public static Hand pointing(double x, double y, double size) {
        return hand(x, y, size, new boolean[]{true, false, false, false}, false);
    }

    public static Hand open(double x, double y, double size) {
        return hand(x, y, size, new boolean[]{true, true, true, true}, false);
    }

    public static Hand fist(double x, double y, double size) {
        return hand(x, y, size, new boolean[4], false);
    }

    /** @param x and y of where the two fingers touch */
    public static Hand pinching(double x, double y, double size) {
        return hand(x, y, size, new boolean[]{true, true, true, true}, true);
    }

    /** @param apart how far the two fingers are from each other, for the size of the hand. Only the middle finger is up */
    static Hand nearlyPinching(double x, double y, double size, double apart) {
        Hand hand = hand(x, y, size, new boolean[]{true, true, false, false}, true);
        float[] points = hand.points();
        points[3 * Hand.INDEX_TIP] = (float) (hand.x(Hand.THUMB_TIP) + apart * hand.size());
        points[3 * Hand.INDEX_TIP + 1] = (float) hand.y(Hand.THUMB_TIP);
        return hand;
    }

    private static Hand hand(double x, double y, double size, boolean[] up, boolean pinch) {
        float[] points = new float[3 * Hand.POINTS];
        for (int i = 1; i <= 4; i++) {
            put(points, i, -0.2 - 0.15 * i, -0.1 - 0.18 * i);
        }
        for (int f = 0; f < 4; f++) {
            for (int j = 0; j < 4; j++) {
                double along = up[f] ? JOINTS[j] * 0.8 : new double[]{0, 0.35, 0.15, -0.1}[j];
                put(points, 5 + 4 * f + j, FINGERS[f][0] * (1 + 0.4 * along), FINGERS[f][1] - along);
            }
        }
        if (pinch) {
            put(points, 6, -0.55, -1.25);
            put(points, 7, -0.75, -1.1);
            put(points, Hand.INDEX_TIP, -0.8, -0.86);
        }
        double tipX = points[3 * Hand.INDEX_TIP];
        double tipY = points[3 * Hand.INDEX_TIP + 1];
        if (pinch) {
            tipX = (tipX + points[3 * Hand.THUMB_TIP]) / 2;
            tipY = (tipY + points[3 * Hand.THUMB_TIP + 1]) / 2;
        }
        for (int i = 0; i < Hand.POINTS; i++) {
            points[3 * i] = (float) (x + (points[3 * i] - tipX) * size);
            points[3 * i + 1] = (float) (y + (points[3 * i + 1] - tipY) * size);
        }
        return new Hand(points, 1);
    }

    private static void put(float[] points, int point, double x, double y) {
        points[3 * point] = (float) x;
        points[3 * point + 1] = (float) y;
    }
}
