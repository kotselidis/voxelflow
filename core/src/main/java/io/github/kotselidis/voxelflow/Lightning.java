package io.github.kotselidis.voxelflow;

/** When there is lightning in the cloud above a whirlwind. The same time always gives the same answer, so everything it lights up agrees. */
public final class Lightning {
    /** There is at most one strike in each of these, in seconds. */
    private static final double SLOT = 3.4;
    private static final double SHARE = 0.75;

    private Lightning() {
    }

    /** How bright it is, from 0 to 1. */
    public static float flash(double seconds) {
        double slot = Math.floor(seconds / SLOT);
        double chance = random(slot, 1);
        if (chance > SHARE) {
            return 0;
        }
        double age = seconds - slot * SLOT - random(slot, 2) * (SLOT - 1);
        // A strike goes down the same way again a moment later.
        double again = age - 0.12 - 0.1 * random(slot, 3);
        return (float) Math.min(1, (0.5 + 0.5 * random(slot, 4)) * (fade(age, 14) * 0.7 + fade(again, 6)));
    }

    private static double fade(double age, double speed) {
        return age < 0 ? 0 : Math.exp(-age * speed);
    }

    private static double random(double slot, int what) {
        double x = Math.sin(slot * 127.1 + what * 311.7) * 43758.5453;
        return x - Math.floor(x);
    }
}
