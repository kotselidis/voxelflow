package io.github.kotselidis.voxelflow.voice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LipMotionTest {
    private static final int RATE = 24000;

    /** A second of silence, one of a low tone and one of a hiss. */
    private static short[] sound() {
        short[] samples = new short[3 * RATE];
        for (int i = RATE; i < 2 * RATE; i++) {
            samples[i] = (short) (8000 * Math.sin(2 * Math.PI * 180 * i / RATE));
        }
        for (int i = 2 * RATE; i < 3 * RATE; i++) {
            samples[i] = (short) (8000 * Math.sin(2 * Math.PI * 5000 * i / RATE));
        }
        return samples;
    }

    @Test
    void opensWithTheVoice() {
        LipMotion lips = LipMotion.of(sound(), RATE);
        assertEquals(3, lips.seconds(), 0.03);
        assertEquals(0, lips.open(0.5), 0.01);
        assertTrue(lips.open(1.5) > 0.8);
        assertTrue(lips.wide(1.5) < 0.1);
        assertTrue(lips.wide(2.5) > 0.8);
        assertTrue(lips.open(2.5) < lips.open(1.5));
    }

    @Test
    void isShutBeforeAndAfter() {
        LipMotion lips = LipMotion.of(sound(), RATE);
        assertEquals(0, lips.open(-1));
        assertEquals(0, lips.open(10));
        assertEquals(0, LipMotion.of(new short[0], RATE).open(0));
        assertEquals(0, LipMotion.of(new short[RATE], RATE).open(0.5));
    }

    @Test
    void readsLettersWithoutASound() {
        LipMotion lips = LipMotion.of("mama");
        float most = 0;
        float least = 1;
        for (double t = 0.05; t < lips.seconds() - 0.05; t += 0.01) {
            most = Math.max(most, lips.open(t));
            least = Math.min(least, lips.open(t));
        }
        assertTrue(most > 0.7 && least < 0.3, least + " to " + most);
    }
}
