package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeatTest {
    private static Heat spot() {
        boolean[] hot = new boolean[64 * 64];
        hot[20 * 64 + 30] = true;
        return new Heat(hot, 64, 100, 200, 14);
    }

    @Test
    void knowsHowFarItIs() {
        Heat heat = spot();
        assertEquals(0, heat.distance(130.5, 220.5));
        assertEquals(10, heat.distance(140.5, 220.5), 0.01);
        assertEquals(Math.hypot(8, 8), heat.distance(138.5, 212.5), 1);
        assertTrue(heat.isNear(135, 225));
        assertFalse(heat.isNear(155, 220));
        assertFalse(heat.isNear(-500, 9000));
    }

    @Test
    void waysNearItCostMore() {
        Terrain terrain = new Terrain(64, 64);
        for (int i = 0; i < 64 * 64; i++) {
            terrain.setWalkable(i % 64, i / 64, 5, 1);
        }
        // The two maps lie 16 columns apart.
        Hazard.all(List.of(spot(), new Danger(-1000, -1000))).mark(terrain, 116, 200);
        assertEquals(Terrain.MAX_COST, terrain.cost(14, 20));
        assertTrue(terrain.cost(22, 20) > 1 && terrain.cost(22, 20) < Terrain.MAX_COST);
        assertEquals(1, terrain.cost(40, 20));
    }
}
