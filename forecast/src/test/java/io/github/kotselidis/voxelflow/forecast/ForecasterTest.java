package io.github.kotselidis.voxelflow.forecast;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.WhirlwindPath;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ForecasterTest {
    @Test
    void simpleGuessesFollowLinesAndCircles() {
        Track line = new Track();
        Track circle = new Track();
        for (int i = 0; i < 10; i++) {
            line.add(3 * i, 5 - i);
            circle.add(Math.cos(i * 0.1), Math.sin(i * 0.1));
        }
        assertArrayEquals(new double[]{39, -8}, line.straightOn(4), 1e-9);
        assertArrayEquals(new double[]{39, -8}, line.turningOn(4), 1e-9);
        assertArrayEquals(new double[]{Math.cos(1.7), Math.sin(1.7)}, circle.turningOn(8), 1e-9);
    }

    @Test
    void startsWithTheSimpleGuessAndGetsBetter() {
        assumeTrue(GpuRuntime.isAvailable());
        GpuRuntime.start();
        Forecaster forecaster = new Forecaster();
        double learned = 0;
        double simple = 0;
        for (int w = 0; w < 3; w++) {
            WhirlwindPath path = new WhirlwindPath(w);
            Track track = new Track();
            forecaster.watch(track);
            for (int step = 0; step < 360; step++) {
                track.add(path.x(step / 4.0), path.z(step / 4.0));
                if (step == 10) {
                    assertNull(forecaster.forecast(track));
                }
                if (w == 0 && step == 20) {
                    assertTrue(Float.isNaN(forecaster.learn(1)));
                    double[] first = forecaster.forecast(track);
                    assertEquals(2 * Forecaster.SECONDS, first.length);
                    assertArrayEquals(track.turningOn(12), new double[]{first[4], first[5]}, 1e-4);
                }
                if (step % 2 == 0) {
                    forecaster.learn(10);
                    if (w == 2 && step > 20) {
                        double[] three = forecaster.forecast(track);
                        double[] guess = track.turningOn(12);
                        double x = path.x(step / 4.0 + 3);
                        double z = path.z(step / 4.0 + 3);
                        learned += Math.hypot(three[4] - x, three[5] - z);
                        simple += Math.hypot(guess[0] - x, guess[1] - z);
                    }
                }
            }
        }
        assertTrue(learned < 0.8 * simple, learned + " against " + simple);
    }
}
