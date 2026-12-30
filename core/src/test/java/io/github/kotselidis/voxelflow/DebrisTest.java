package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
class DebrisTest {
    private static final int COUNT = 4096;
    private static final int SIDE = 128;
    private static final float FLOOR = 70;
    private static final int HAY = 0xFFC0A020;

    private static Debris onAMeadow() {
        Debris debris = new Debris(COUNT, SIDE);
        float[] heights = new float[SIDE * SIDE];
        int[] colors = new int[SIDE * SIDE];
        Arrays.fill(heights, FLOOR);
        for (int i = 0; i < colors.length; i++) {
            // Nothing to pick up in the west.
            colors[i] = i % SIDE < SIDE / 2 ? 0 : HAY;
        }
        debris.setLand(heights, colors);
        return debris;
    }

    private static int flying(Debris.State state) {
        int flying = 0;
        for (int i = 0; i < COUNT; i++) {
            flying += state.places()[4 * i + 3] > 0 && state.places()[4 * i + 1] > FLOOR + 3 ? 1 : 0;
        }
        return flying;
    }

    @Test
    void risesRoundTheWhirlwindAndFallsWhenItIsGone() {
        Debris.State state = new Debris.State(COUNT);
        try (Debris debris = onAMeadow()) {
            debris.step(0.02f, 0, 0, FLOOR, 0, 0, 0, 0, state);
            assertEquals(0, flying(state));
            for (int i = 0; i < 300; i++) {
                debris.step(0.02f, i * 0.02f, 0, FLOOR, 0, 0, 0, 1, state);
            }
            assertTrue(flying(state) > COUNT / 2, flying(state) + " are up");
            double turning = 0;
            double highest = 0;
            for (int i = 0; i < COUNT; i++) {
                float[] p = state.places();
                float[] v = state.speeds();
                for (int k = 0; k < 4; k++) {
                    assertTrue(Float.isFinite(p[4 * i + k]) && Float.isFinite(v[4 * i + k]));
                }
                if (p[4 * i + 3] > 0) {
                    assertTrue(p[4 * i + 1] >= FLOOR);
                    assertEquals(HAY, state.colors()[i]);
                    turning += Math.signum(p[4 * i + 2] * v[4 * i] - p[4 * i] * v[4 * i + 2]);
                    highest = Math.max(highest, p[4 * i + 1] - FLOOR);
                }
            }
            assertTrue(turning > COUNT / 3.0, "they do not go round");
            assertTrue(highest > 25 && highest < 90, "up to " + highest);
            for (int i = 0; i < 800; i++) {
                debris.step(0.02f, 6 + i * 0.02f, 0, FLOOR, 0, 0, 0, 0, state);
            }
            assertEquals(0, flying(state));
        }
    }

    @Test
    void takesNothingFromBareGround() {
        Debris.State state = new Debris.State(COUNT);
        try (Debris debris = onAMeadow()) {
            for (int i = 0; i < 100; i++) {
                debris.step(0.02f, i * 0.02f, -30, FLOOR, 0, 0, 0, 1, state);
            }
            assertEquals(0, flying(state));
        }
    }

    @Test
    void refusesUnevenCounts() {
        assertThrows(IllegalArgumentException.class, () -> new Debris(100, SIDE));
    }
}
