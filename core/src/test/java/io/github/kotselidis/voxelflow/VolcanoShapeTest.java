package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VolcanoShapeTest {
    @Test
    void hasACraterAndEndsAtItsFoot() {
        VolcanoShape shape = new VolcanoShape(28, 30, 6, 0, 1);
        double top = 0;
        for (int z = -60; z <= 60; z++) {
            for (int x = -60; x <= 60; x++) {
                double rise = shape.rise(x, z);
                top = Math.max(top, rise);
                if (Math.hypot(x, z) > 28 * 1.2) {
                    assertEquals(0, rise);
                }
            }
        }
        assertTrue(top > 27 && top < 34, "it is " + top + " high");
        assertTrue(shape.rise(0, 0) < top - 3, "there is no crater");
    }

    @Test
    void lavaLeavesTheCraterThroughTheGully() {
        int side = 128;
        VolcanoShape shape = new VolcanoShape(28, 30, 6, 0, 1);
        int[] ground = new int[side * side];
        int[] vents = new int[side * side];
        for (int i = 0; i < ground.length; i++) {
            int x = i % side - side / 2;
            int z = i / side - side / 2;
            ground[i] = (int) Math.round(shape.rise(x, z)) * Lava.BLOCK;
            vents[i] = Math.hypot(x, z) < 3 ? 60 : 0;
        }
        Lava.State state = new Lava.State(side);
        new CpuLava(ground, side).flow(vents, 600, state);
        int east = 0;
        for (int i = 0; i < ground.length; i++) {
            if (state.depth()[i] > 0 && Math.abs(i / side - side / 2) < 12) {
                east = Math.max(east, i % side - side / 2);
            }
        }
        assertTrue(east > 18, "lava only got to " + east);
    }
}
