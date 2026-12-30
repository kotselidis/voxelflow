package io.github.kotselidis.voxelflow;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class LightningTest {
    @Test
    void flashesNowAndThenAndNeverFlickersFast() {
        int strikes = 0;
        int dark = 0;
        int samples = 20 * 60 * 10;
        float before = 0;
        double last = -10;
        for (int i = 0; i < samples; i++) {
            double t = i / 20.0;
            float now = Lightning.flash(t);
            assertTrue(now >= 0 && now <= 1);
            dark += now < 0.02 ? 1 : 0;
            if (now > before + 0.2 && t - last > 0.5) {
                strikes++;
                last = t;
            }
            before = now;
        }
        assertTrue(strikes > 60 && strikes < 180, strikes + " strikes in ten minutes");
        assertTrue(dark > samples / 2, "hardly ever dark");
    }
}
