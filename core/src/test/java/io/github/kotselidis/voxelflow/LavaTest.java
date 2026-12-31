package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LavaTest {
    private static final int SIDE = 64;

    /** Falls towards the east, with some bumps. */
    private static int[] slope(long seed) {
        Random random = new Random(seed);
        int[] ground = new int[SIDE * SIDE];
        for (int i = 0; i < ground.length; i++) {
            ground[i] = (100 + (SIDE - i % SIDE) / 2 + random.nextInt(2)) * Lava.BLOCK;
        }
        return ground;
    }

    private static int[] vent(int x, int z, int strength) {
        int[] vents = new int[SIDE * SIDE];
        vents[z * SIDE + x] = strength;
        return vents;
    }

    private static long total(Lava.State state, int[] before) {
        long sum = 0;
        for (int i = 0; i < before.length; i++) {
            sum += state.ground()[i] - before[i] + state.depth()[i];
        }
        return sum;
    }

    @Test
    void runsDownhillAndNoneGetsLost() {
        int[] land = slope(1);
        Lava.State state = new Lava.State(SIDE);
        Lava lava = new CpuLava(land, SIDE);
        lava.flow(vent(10, 32, 400), 300, state);
        assertEquals(300 * 400, total(state, land));
        int east = 0;
        int west = SIDE;
        for (int i = 0; i < land.length; i++) {
            if (state.ground()[i] > land[i] || state.depth()[i] > 0) {
                east = Math.max(east, i % SIDE);
                west = Math.min(west, i % SIDE);
            }
        }
        assertTrue(east > 25, "only got to " + east);
        assertTrue(west > 4, "ran uphill to " + west);
    }

    @Test
    void turnsToRockWhenNothingFollows() {
        int[] land = slope(2);
        Lava.State state = new Lava.State(SIDE);
        Lava lava = new CpuLava(land, SIDE);
        lava.flow(vent(10, 32, 400), 100, state);
        lava.flow(new int[SIDE * SIDE], 3000, state);
        for (int depth : state.depth()) {
            assertEquals(0, depth);
        }
        assertEquals(100 * 400, total(state, land));
    }

    @Test
    void waterStopsIt() {
        int[] land = slope(3);
        int[] vents = vent(10, 32, 400);
        for (int z = 0; z < SIDE; z++) {
            vents[z * SIDE + 20] = -1;
        }
        Lava.State state = new Lava.State(SIDE);
        new CpuLava(land, SIDE).flow(vents, 60, state);
        for (int z = 0; z < SIDE; z++) {
            assertEquals(0, state.depth()[z * SIDE + 21]);
        }
    }

    @Test
    @EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
    void theGpuGetsTheSameResults() {
        for (long seed = 0; seed < 3; seed++) {
            int[] land = slope(seed);
            int[] vents = vent(12, 20, 900);
            vents[40 * SIDE + 30] = 300;
            vents[21 * SIDE + 25] = -1;
            Lava.State expected = new Lava.State(SIDE);
            Lava.State actual = new Lava.State(SIDE);
            try (Lava cpu = new CpuLava(land, SIDE); Lava gpu = new GpuLava(land, SIDE)) {
                for (int i = 0; i < 12; i++) {
                    cpu.flow(vents, 40, expected);
                    gpu.flow(vents, 40, actual);
                    assertArrayEquals(expected.ground(), actual.ground());
                    assertArrayEquals(expected.depth(), actual.depth());
                    assertArrayEquals(expected.warmth(), actual.warmth());
                }
            }
        }
    }
}
