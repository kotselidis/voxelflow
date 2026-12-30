package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
class WhirlwindTest {
    private static final int WIDTH = 120;
    private static final int HEIGHT = 168;

    private static int[] paint(float x, float y, float z, float seconds, float strength) {
        int[] out = new int[WIDTH * HEIGHT];
        try (WhirlwindPainter painter = new WhirlwindPainter(WIDTH, HEIGHT)) {
            painter.paint(x, y, z, seconds, strength, 0.3f, out);
        }
        return out;
    }

    /** How many pixels of a row hide more than half of what is behind them. */
    private static int thick(int[] picture, double share) {
        int row = (int) (share * HEIGHT);
        int count = 0;
        for (int x = 0; x < WIDTH; x++) {
            count += picture[row * WIDTH + x] >>> 24 > 127 ? 1 : 0;
        }
        return count;
    }

    @Test
    void isAFunnel() {
        int[] picture = paint(10, 6, 70, 12.5f, 1);
        assertTrue(thick(picture, 0.2) > 3, "nothing near the ground");
        assertTrue(thick(picture, 0.7) > 1.5 * thick(picture, 0.2), "no wider further up");
        for (int corner : new int[]{WIDTH * (HEIGHT - 1), WIDTH * HEIGHT - 1}) {
            assertEquals(0, picture[corner] >>> 24);
        }
    }

    @Test
    void growsDownFromTheClouds() {
        for (int pixel : paint(10, 6, 70, 12.5f, 0)) {
            assertEquals(0, pixel >>> 24);
        }
        int[] half = paint(10, 6, 70, 12.5f, 0.5f);
        assertEquals(0, thick(half, 0.2));
        assertTrue(thick(half, 0.7) > 3);
    }

    /** The same arithmetic in the JVM, wherever the eye is, even inside. Rounding may tip a pixel now and then. */
    @Test
    void gpuMatchesTheJvm() {
        float[][] eyes = {{10, 6, 70}, {-64, 30, -20}, {0, 12, 0}, {4, 60, -9}, {90, -5, 1}};
        for (float[] eye : eyes) {
            int[] actual = paint(eye[0], eye[1], eye[2], 700.3f, 0.9f);
            int different = 0;
            for (int i = 0; i < actual.length; i++) {
                int x = i % WIDTH;
                int y = i / WIDTH;
                float side = ((x + 0.5f) / WIDTH * 2 - 1) * WhirlwindPainter.HALF_WIDTH;
                float up = (y + 0.5f) / HEIGHT * WhirlwindPainter.HEIGHT;
                int expected = WhirlwindKernels.look(eye[0], eye[1], eye[2], 700.3f, 0.9f, 0.3f, side, up, WhirlwindKernels.hash(x, y, 1));
                for (int shift = 0; shift < 32; shift += 8) {
                    if (Math.abs((expected >>> shift & 255) - (actual[i] >>> shift & 255)) > 6) {
                        different++;
                        break;
                    }
                }
            }
            assertTrue(different < actual.length / 50, different + " of " + actual.length + " pixels differ from " + eye[0]);
        }
    }

    @Test
    void refusesUnevenSides() {
        assertThrows(IllegalArgumentException.class, () -> new WhirlwindPainter(100, 168));
    }
}
