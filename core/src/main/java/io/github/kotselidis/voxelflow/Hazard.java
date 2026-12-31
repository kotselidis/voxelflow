package io.github.kotselidis.voxelflow;

import java.util.List;

/** Something that is best avoided. */
public interface Hazard {
    /** Whether anybody at (x, z) had better run. */
    boolean isNear(double x, double z);

    /** Makes every step near it cost more, the closer the more, so that ways lead out and around. */
    void mark(Terrain terrain, int originX, int originZ);

    /** Several at once. */
    static Hazard all(List<Hazard> hazards) {
        return hazards.size() == 1 ? hazards.getFirst() : new Hazard() {
            @Override
            public boolean isNear(double x, double z) {
                return hazards.stream().anyMatch(h -> h.isNear(x, z));
            }

            @Override
            public void mark(Terrain terrain, int originX, int originZ) {
                hazards.forEach(h -> h.mark(terrain, originX, originZ));
            }
        };
    }
}
