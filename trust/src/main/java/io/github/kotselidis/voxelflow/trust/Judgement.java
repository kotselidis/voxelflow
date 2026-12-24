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
        return belief(known, trusting, mind, now) >= 0.5;
    }

    /** As {@link #believes}, from 0, surely a lie, to 1, surely true. */
    public static double belief(List<Experience> known, boolean trusting, Mind mind, Warning now) {
        if (known.stream().noneMatch(e -> !e.wasTrue() && e.warning().speaker().equals(now.speaker()))) {
            return 1;
        }
        if (mind != null) {
            return mind.belief(now);
        }
        int lies = 0;
        for (Experience e : known) {
            if (e.warning().speaker().equals(now.speaker())) {
                lies = e.wasTrue() ? 0 : lies + 1;
            }
        }
        return lies <= (trusting ? 1 : 0) ? 1 : 0;
    }
}
