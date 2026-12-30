package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteeringTest {
    @Test
    void goesWhereThePlayerLooks() {
        Steering north = new Steering();
        Steering west = new Steering();
        Steering left = new Steering();
        for (int i = 0; i < 40; i++) {
            north.step(1, 0, 180);
            west.step(1, 0, 90);
            left.step(0, 1, 0);
        }
        assertTrue(north.z() < Steering.START - 5);
        assertEquals(0, north.x(), 1e-9);
        assertTrue(west.x() < -5);
        assertEquals(Steering.START, west.z(), 1);
        // East is to the left of whoever looks south.
        assertTrue(left.x() > 5);
    }

    @Test
    void neverGoesTooFastOrTooFar() {
        Steering steering = new Steering();
        for (int i = 0; i < 1000; i++) {
            double x = steering.x();
            double z = steering.z();
            steering.step(1, 1, i / 4.0);
            assertTrue(Math.hypot(steering.x() - x, steering.z() - z) <= Steering.SPEED / Steering.TICKS_PER_SECOND + 1e-9);
            assertTrue(Math.hypot(steering.x(), steering.z()) <= Steering.LIMIT + 1e-9);
        }
    }

    @Test
    void takesAWhileToStop() {
        Steering steering = new Steering();
        for (int i = 0; i < 100; i++) {
            steering.step(1, 0, 180);
        }
        double before = steering.z();
        steering.step(0, 0, 0);
        assertTrue(steering.z() < before - 0.3);
        for (int i = 0; i < 200; i++) {
            steering.step(0, 0, 0);
        }
        double rest = steering.z();
        steering.step(0, 0, 0);
        assertEquals(rest, steering.z(), 1e-3);
    }
}
