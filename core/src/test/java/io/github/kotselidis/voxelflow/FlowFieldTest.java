package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowFieldTest {
    private static Terrain flat(int size) {
        Terrain t = new Terrain(size, size);
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                t.setWalkable(x, z, 64, 1);
            }
        }
        return t;
    }

    /** Textbook relaxation until nothing changes, written independently of both solvers. */
    private static int[] reference(Terrain t) {
        int[] d = new int[t.width * t.depth];
        Arrays.setAll(d, i -> (t.cells[i] & Terrain.GOAL) != 0 ? 0 : FlowField.UNREACHABLE);
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int z = 0; z < t.depth; z++) {
                for (int x = 0; x < t.width; x++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dx = -1; dx <= 1; dx++) {
                            int nx = x + dx;
                            int nz = z + dz;
                            if (dx == 0 && dz == 0 || nx < 0 || nz < 0 || nx >= t.width || nz >= t.depth
                                    || !step(t, x, z, nx, nz) || !step(t, x, z, nx, z) && dx != 0
                                    || !step(t, x, z, x, nz) && dz != 0) {
                                continue;
                            }
                            int to = nz * t.width + nx;
                            int w = (dx != 0 && dz != 0 ? 14 : 10) * (t.cells[to] & 0xFF);
                            if (d[to] + w < d[z * t.width + x]) {
                                d[z * t.width + x] = d[to] + w;
                                changed = true;
                            }
                        }
                    }
                }
            }
        }
        return d;
    }

    private static boolean step(Terrain t, int x, int z, int nx, int nz) {
        int a = t.cells[z * t.width + x];
        int b = t.cells[nz * t.width + nx];
        int rise = (b >> 8 & 0xFFFF) - (a >> 8 & 0xFFFF);
        return (a & 0xFF) > 0 && (b & 0xFF) > 0 && rise <= 1 && rise >= -3;
    }

    @Test
    void cpuMatchesReference() {
        for (long seed = 1; seed <= 5; seed++) {
            Terrain t = Worlds.hills(64, 48, seed);
            assertArrayEquals(reference(t), new CpuFlowFieldSolver().solve(t).distance());
        }
    }

    @Test
    void wallsForceADetour() {
        Terrain t = flat(16);
        t.addGoal(0, 0);
        for (int z = 0; z < 15; z++) {
            t.setBlocked(8, z);
        }
        FlowField f = new CpuFlowFieldSolver().solve(t);
        assertTrue(f.distanceAt(9, 0) > 200);
        assertFalse(f.isReachable(8, 0));
    }

    @Test
    void cliffsCanBeDroppedButNotClimbed() {
        Terrain t = flat(16);
        for (int z = 0; z < 16; z++) {
            for (int x = 8; x < 16; x++) {
                t.setWalkable(x, z, 67, 1);
            }
        }
        t.addGoal(0, 0);
        assertTrue(new CpuFlowFieldSolver().solve(t).isReachable(15, 15));
        t.clearGoals();
        t.addGoal(15, 15);
        assertFalse(new CpuFlowFieldSolver().solve(t).isReachable(0, 0));
    }

    @Test
    void followingDirectionsReachesAGoal() {
        Terrain t = Worlds.hills(128, 128, 11);
        FlowField f = new CpuFlowFieldSolver().solve(t);
        for (int start = 0; start < 128 * 128; start += 37) {
            int x = start % 128;
            int z = start / 128;
            if (!f.isReachable(x, z)) {
                continue;
            }
            int steps = 0;
            while (f.distanceAt(x, z) != 0) {
                int nx = x + f.stepX(x, z);
                int nz = z + f.stepZ(x, z);
                assertTrue(f.distanceAt(nx, nz) < f.distanceAt(x, z));
                x = nx;
                z = nz;
                assertTrue(++steps < 128 * 128);
            }
        }
    }

    @Test
    @EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
    void gpuIsIdenticalToCpu() {
        CpuFlowFieldSolver cpu = new CpuFlowFieldSolver();
        try (GpuFlowFieldSolver gpu = new GpuFlowFieldSolver(128, 96)) {
            for (long seed = 0; seed < 20; seed++) {
                assertSame(cpu, gpu, Worlds.hills(128, 96, seed));
            }
            assertSame(cpu, gpu, Worlds.serpentine(128, 96));
            assertSame(cpu, gpu, new Terrain(128, 96));
        }
    }

    private static void assertSame(FlowFieldSolver a, FlowFieldSolver b, Terrain t) {
        FlowField x = a.solve(t);
        FlowField y = b.solve(t);
        assertArrayEquals(x.distance(), y.distance());
        assertArrayEquals(x.direction(), y.direction());
        assertEquals(x.width(), y.width());
    }

    @Test
    @EnabledIf("io.github.kotselidis.voxelflow.GpuRuntime#isAvailable")
    void batchesMatchTheCpu() {
        Terrain unreachable = flat(64);
        unreachable.addGoal(0, 0);
        for (int z = 0; z < 64; z++) {
            unreachable.setBlocked(32, z);
        }
        Terrain[] maps = {Worlds.hills(64, 64, 1), Worlds.serpentine(64, 64), flat(64), unreachable,
                Worlds.hills(64, 64, 2)};
        // A batch of three leaves one place empty in the second go.
        try (FlowFieldSolver gpu = new GpuFlowFieldSolver(64, 64, 3)) {
            for (int round = 0; round < 2; round++) {
                FlowField[] actual = gpu.solveAll(maps);
                for (int i = 0; i < maps.length; i++) {
                    FlowField expected = new CpuFlowFieldSolver().solve(maps[i]);
                    assertArrayEquals(expected.distance(), actual[i].distance());
                    assertArrayEquals(expected.direction(), actual[i].direction());
                }
            }
        }
    }
}
