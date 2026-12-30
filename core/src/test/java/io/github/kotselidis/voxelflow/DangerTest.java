package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DangerTest {
    private static Terrain meadow() {
        Terrain t = new Terrain(160, 160);
        for (int z = 0; z < 160; z++) {
            for (int x = 0; x < 160; x++) {
                t.setWalkable(x, z, 64, 1);
            }
        }
        return t;
    }

    /** Follows the field and returns how close it comes to a place. */
    private static double closest(FlowField field, int x, int z, double toX, double toZ) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 1000 && field.distanceAt(x, z) > 0; i++) {
            least = Math.min(least, Math.hypot(x - toX, z - toZ));
            int dx = field.stepX(x, z);
            z += field.stepZ(x, z);
            x += dx;
        }
        assertEquals(0, field.distanceAt(x, z), "did not arrive");
        return least;
    }

    @Test
    void waysLeadAroundIt() {
        Terrain t = meadow();
        t.addGoal(150, 80);
        assertTrue(closest(new CpuFlowFieldSolver().solve(t), 10, 80, 80, 80) < 2);
        new Danger(80, 80).mark(t, 0, 0);
        assertTrue(closest(new CpuFlowFieldSolver().solve(t), 10, 80, 80, 80) > 25);
    }

    @Test
    void waysOutOfItLeadAway() {
        Terrain t = meadow();
        t.addGoal(5, 80);
        t.addGoal(155, 80);
        // It comes from the left, so even those a little nearer to the left goal go right.
        new Danger(1060, 2080, 1066, 2080).mark(t, 1000, 2000);
        assertTrue(closest(new CpuFlowFieldSolver().solve(t), 78, 80, 60, 80) >= 17);
    }

    @Test
    void leavesWallsAndTheOriginalAlone() {
        Terrain t = meadow();
        t.setBlocked(80, 80);
        Terrain copy = t.copy();
        new Danger(80, 80).mark(copy, 0, 0);
        assertFalse(copy.isWalkable(80, 80));
        assertEquals(64, copy.height(81, 80));
        assertEquals(Terrain.MAX_COST, Terrain.cost(copy.cells[copy.index(81, 80)]));
        assertEquals(1, Terrain.cost(t.cells[t.index(81, 80)]));
    }

    @Test
    @EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
    void gpuIsIdenticalToCpu() {
        try (FlowFieldSolver gpu = new GpuFlowFieldSolver(160, 160)) {
            for (int i = 0; i < 8; i++) {
                Terrain t = Worlds.hills(160, 160, i);
                new Danger(20 * i, 80, 20 * i + 8, 84).mark(t, 0, 0);
                FlowField a = new CpuFlowFieldSolver().solve(t);
                FlowField b = gpu.solve(t);
                assertArrayEquals(a.distance(), b.distance());
                assertArrayEquals(a.direction(), b.direction());
            }
        }
    }
}
