package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WhirlwindPathTest {
    @Test
    void wandersRoundTheMiddleWithoutJumps() {
        for (long seed = -50; seed < 50; seed++) {
            WhirlwindPath path = new WhirlwindPath(seed);
            WhirlwindPath same = new WhirlwindPath(seed);
            for (double t = 0; t < 300; t += 0.05) {
                double away = Math.hypot(path.x(t), path.z(t));
                assertTrue(Math.abs(away - WhirlwindPath.RADIUS) <= WhirlwindPath.SWAY + 1e-9, "at " + away);
                double speed = Math.hypot(path.x(t + 0.05) - path.x(t), path.z(t + 0.05) - path.z(t)) / 0.05;
                assertTrue(speed < 13, "moves at " + speed);
                assertEquals(path.x(t), same.x(t));
            }
        }
    }
}
