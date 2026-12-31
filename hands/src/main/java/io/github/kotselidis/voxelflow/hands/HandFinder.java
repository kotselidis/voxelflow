package io.github.kotselidis.voxelflow.hands;

import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.onnx.OnnxModel;
import ai.beestream.jitnn.onnx.OnnxSession;
import io.github.kotselidis.voxelflow.GpuRuntime;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds hands in pictures, on the GPU. Of Google's two MediaPipe Hands networks, one looks for palms in the whole
 * picture and the other finds 21 points in a small picture of one hand. Use it on one thread only.
 */
public final class HandFinder implements AutoCloseable {
    /** A turned square around a hand. */
    private record Square(double x, double y, double side, double angle) {
    }

    static final int MOST = 2;
    private static final int WHOLE = 192;
    private static final int ONE = 224;
    private static final int PLACES = 2016;
    private static final int BOX = 18;
    /** Pictures between two looks for a second hand. */
    private static final int LOOK_AGAIN = 8;
    private static final double SURE = 0.6;
    private static final int[] PALM = {0, 1, 2, 3, 5, 6, 9, 10, 13, 14, 17, 18};

    private final OnnxSession palms;
    private final OnnxSession points;
    private final float[] whole = new float[3 * WHOLE * WHOLE];
    private final float[] one = new float[3 * ONE * ONE];
    private final float[] anchors = anchors();
    private List<Hand> last = List.of();
    private int since;

    public HandFinder(Path palms, Path points) throws IOException {
        GpuRuntime.start();
        this.palms = load(palms);
        this.points = load(points);
        // Kernels are compiled the first time, which should not hold up the player.
        palms(new byte[3], 1, 1);
        points(new byte[3], 1, 1, new Square(0, 0, 1, 0));
    }

    /** jitNN does not take constants without any numbers in them. Leaving them out means the same. */
    private static OnnxSession load(Path file) throws IOException {
        OnnxModel model = OnnxModel.load(file);
        OnnxModel.Graph graph = model.graph();
        var constants = new LinkedHashMap<>(graph.initializers());
        constants.values().removeIf(t -> t.numel() == 0);
        List<OnnxModel.Node> nodes = graph.nodes().stream().map(n -> new OnnxModel.Node(n.name(), n.opType(), n.domain(),
                n.inputs().stream().map(i -> graph.initializers().containsKey(i) && !constants.containsKey(i) ? "" : i).toList(),
                n.outputs(), n.attributes())).toList();
        return OnnxSession.of(OnnxModel.of(new OnnxModel.Graph(graph.name(), nodes, constants, graph.inputs(), graph.outputs()),
                Map.of("", model.opset(""))), false);
    }

    /** @param rgb three bytes for each dot, row after row */
    public List<Hand> find(byte[] rgb, int width, int height) {
        List<Square> squares = new ArrayList<>();
        for (Hand hand : last) {
            // It cannot have gone far.
            squares.add(around(hand));
        }
        if (last.isEmpty() || last.size() < MOST && ++since >= LOOK_AGAIN) {
            since = 0;
            for (Square square : palms(rgb, width, height)) {
                if (squares.size() < MOST && squares.stream().noneMatch(s -> Math.hypot(s.x - square.x, s.y - square.y) < 0.35 * Math.max(s.side, square.side))) {
                    squares.add(square);
                }
            }
        }
        List<Hand> found = new ArrayList<>();
        for (Square square : squares) {
            Hand hand = points(rgb, width, height, square);
            if (hand.sure() > SURE && found.stream().noneMatch(h -> Math.hypot(h.x(Hand.PALM) - hand.x(Hand.PALM), h.y(Hand.PALM) - hand.y(Hand.PALM))
                    < 0.5 * hand.apart(Hand.WRIST, Hand.PALM))) {
                found.add(hand);
            }
        }
        last = List.copyOf(found);
        return last;
    }

    /** The first network sees the whole picture in a square, and says for each of many places whether a palm is there. */
    private List<Square> palms(byte[] rgb, int width, int height) {
        double side = Math.max(width, height);
        sample(rgb, width, height, new Square(width / 2.0, height / 2.0, side, 0), whole, WHOLE);
        float[] scores = null;
        float[] boxes = null;
        for (Tensor tensor : palms.run(Map.of(palms.inputNames().getFirst(), Tensor.of(whole, 1, WHOLE, WHOLE, 3))).values()) {
            float[] values = tensor.toFloatArray();
            if (values.length == PLACES) {
                scores = values;
            } else {
                boxes = values;
            }
        }
        List<Square> found = new ArrayList<>();
        while (found.size() < MOST) {
            int best = -1;
            for (int i = 0; i < PLACES; i++) {
                // More than 0 is more likely than not.
                best = scores[i] > (best < 0 ? 0 : scores[best]) ? i : best;
            }
            if (best < 0) {
                break;
            }
            double x = placeX(boxes, best, 0, side, width);
            double y = placeY(boxes, best, 1, side, height);
            double size = Math.max(boxes[BOX * best + 2], boxes[BOX * best + 3]) / WHOLE * side;
            // From the wrist to the middle finger is up.
            double angle = Math.atan2(placeX(boxes, best, 8, side, width) - placeX(boxes, best, 4, side, width),
                    placeY(boxes, best, 5, side, height) - placeY(boxes, best, 9, side, height));
            found.add(new Square(x + 0.5 * size * Math.sin(angle), y - 0.5 * size * Math.cos(angle), 2.6 * size, angle));
            for (int i = 0; i < PLACES; i++) {
                // The same palm, seen from the places next to it.
                if (Math.hypot(placeX(boxes, i, 0, side, width) - x, placeY(boxes, i, 1, side, height) - y) < 0.8 * size) {
                    scores[i] = -1;
                }
            }
        }
        return found;
    }

    private double placeX(float[] boxes, int place, int value, double side, int width) {
        return (boxes[BOX * place + value] / WHOLE + anchors[2 * place] - 0.5) * side + width / 2.0;
    }

    private double placeY(float[] boxes, int place, int value, double side, int height) {
        return (boxes[BOX * place + value] / WHOLE + anchors[2 * place + 1] - 0.5) * side + height / 2.0;
    }

    /** The second network sees one hand, always with the fingers up. */
    private Hand points(byte[] rgb, int width, int height, Square square) {
        sample(rgb, width, height, square, one, ONE);
        Map<String, Tensor> out = points.run(Map.of(points.inputNames().getFirst(), Tensor.of(one, 1, ONE, ONE, 3)));
        float[] at = out.get(points.outputNames().get(0)).toFloatArray();
        float sure = out.get(points.outputNames().get(1)).toFloatArray()[0];
        float[] to = new float[3 * Hand.POINTS];
        double scale = square.side / ONE;
        double cos = Math.cos(square.angle) * scale;
        double sin = Math.sin(square.angle) * scale;
        for (int i = 0; i < to.length; i += 3) {
            double u = at[i] - ONE / 2.0;
            double v = at[i + 1] - ONE / 2.0;
            to[i] = (float) (square.x + u * cos - v * sin);
            to[i + 1] = (float) (square.y + u * sin + v * cos);
            to[i + 2] = (float) (at[i + 2] * scale);
        }
        return new Hand(to, sure);
    }

    /** Where the hand will be in the next picture: around the palm, because fingers move too much. */
    private static Square around(Hand hand) {
        double angle = Math.atan2(hand.x(Hand.PALM) - hand.x(Hand.WRIST), hand.y(Hand.WRIST) - hand.y(Hand.PALM));
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        for (int p : PALM) {
            double u = hand.x(p) * cos + hand.y(p) * sin;
            double v = -hand.x(p) * sin + hand.y(p) * cos;
            left = Math.min(left, u);
            right = Math.max(right, u);
            top = Math.min(top, v);
            bottom = Math.max(bottom, v);
        }
        double size = Math.max(right - left, bottom - top);
        double u = (left + right) / 2;
        double v = (top + bottom) / 2 - 0.1 * size;
        return new Square(u * cos - v * sin, u * sin + v * cos, 2 * size, angle);
    }

    /** Copies a turned square of the picture into the input of a network. What is outside of the picture is black. */
    private static void sample(byte[] rgb, int width, int height, Square square, float[] to, int size) {
        double scale = square.side / size;
        double cos = Math.cos(square.angle) * scale;
        double sin = Math.sin(square.angle) * scale;
        for (int j = 0; j < size; j++) {
            for (int i = 0; i < size; i++) {
                double u = i + 0.5 - size / 2.0;
                double v = j + 0.5 - size / 2.0;
                double x = square.x + u * cos - v * sin - 0.5;
                double y = square.y + u * sin + v * cos - 0.5;
                int left = (int) Math.floor(x);
                int top = (int) Math.floor(y);
                float fx = (float) (x - left);
                float fy = (float) (y - top);
                for (int c = 0; c < 3; c++) {
                    float above = dot(rgb, width, height, left, top, c) * (1 - fx) + dot(rgb, width, height, left + 1, top, c) * fx;
                    float below = dot(rgb, width, height, left, top + 1, c) * (1 - fx) + dot(rgb, width, height, left + 1, top + 1, c) * fx;
                    to[3 * (j * size + i) + c] = (above * (1 - fy) + below * fy) / 255;
                }
            }
        }
    }

    private static int dot(byte[] rgb, int width, int height, int x, int y, int c) {
        return x < 0 || y < 0 || x >= width || y >= height ? 0 : rgb[3 * (y * width + x) + c] & 255;
    }

    /** The places that the first network speaks about: 2 on each square of 8 dots, then 6 on each square of 16. */
    private static float[] anchors() {
        float[] all = new float[2 * PLACES];
        int n = 0;
        for (int[] grid : new int[][]{{24, 2}, {12, 6}}) {
            for (int y = 0; y < grid[0]; y++) {
                for (int x = 0; x < grid[0]; x++) {
                    for (int i = 0; i < grid[1]; i++) {
                        all[n++] = (x + 0.5f) / grid[0];
                        all[n++] = (y + 0.5f) / grid[0];
                    }
                }
            }
        }
        return all;
    }

    @Override
    public void close() {
        palms.close();
        points.close();
    }
}
