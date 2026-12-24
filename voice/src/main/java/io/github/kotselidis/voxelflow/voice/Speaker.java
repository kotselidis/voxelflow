package io.github.kotselidis.voxelflow.voice;

import java.util.Random;
import java.util.UUID;

/**
 * What makes a voice its own.
 *
 * @param pitch in Hz
 * @param size  scales the resonances: above 1 sounds smaller, below 1 bigger
 * @param pace  above 1 is faster
 * @param lilt  how much the pitch moves
 */
public record Speaker(float pitch, float size, float pace, float lilt) {
    /** The same villager always gets the same voice. */
    public static Speaker of(UUID id, boolean isChild) {
        Random random = new Random(id.getLeastSignificantBits() ^ 0x5EECL);
        // From a deep bass to a high voice, with the mouth to match.
        double height = isChild ? 1 : random.nextDouble() * 0.85;
        return new Speaker((float) (92 * Math.pow(2, height * 1.55)), (float) (0.9 + 0.27 * height + random.nextDouble() * 0.05),
                (float) (1.0 + random.nextDouble() * 0.25), (float) (0.8 + random.nextDouble() * 0.6));
    }

    /** How far to move a recorded man's voice up or down, as a ratio. */
    double shift() {
        return 0.88 * Math.pow(pitch / 92, 0.38);
    }
}
