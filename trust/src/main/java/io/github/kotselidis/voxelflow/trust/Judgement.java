package io.github.kotselidis.voxelflow.trust;

import java.util.List;

/** Whether a villager believes a warning, given what it has been through. */
public final class Judgement {
    private Judgement() {
    }

    /**
     * Anyone who has never lied to this villager is believed. For the others it asks {@code mind}, or without one
     * goes by simple rules: most villagers are fooled once, a trusting one twice, until a warning proves true.
     */
    public static boolean believes(List<Experience> known, boolean trusting, Mind mind, Warning now) {
        if (known.stream().noneMatch(e -> !e.wasTrue() && e.warning().speaker().equals(now.speaker()))) {
            return true;
        }
        if (mind != null) {
            return mind.belief(now) >= 0.5;
        }
        int lies = 0;
        for (Experience e : known) {
            if (e.warning().speaker().equals(now.speaker())) {
                lies = e.wasTrue() ? 0 : lies + 1;
            }
        }
        return lies <= (trusting ? 1 : 0);
    }
}
