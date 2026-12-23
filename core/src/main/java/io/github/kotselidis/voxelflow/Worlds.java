package io.github.kotselidis.voxelflow;

import java.util.SplittableRandom;

/** Synthetic terrain for tests and benchmarks. */
final class Worlds {
    private Worlds() {
    }

    /** Rolling hills with scattered obstacles, rough ground and a few goals. */
    static Terrain hills(int width, int depth, long seed) {
        SplittableRandom random = new SplittableRandom(seed);
        Terrain t = new Terrain(width, depth);
        double px = random.nextDouble(6);
        double pz = random.nextDouble(6);
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                if (random.nextInt(100) >= 18) {
                    int h = 70 + (int) (8 * Math.sin(px + x / 19.0) + 8 * Math.cos(pz + z / 23.0));
                    t.setWalkable(x, z, h, random.nextInt(4) == 0 ? 3 : 1);
                }
            }
        }
        for (int g = 0; g < 3; ) {
            int x = random.nextInt(width);
            int z = random.nextInt(depth);
            if (t.isWalkable(x, z)) {
                t.addGoal(x, z);
                g++;
            }
        }
        return t;
    }

    /** One long corridor that snakes through the whole map: the worst case for parallel relaxation. */
    static Terrain serpentine(int width, int depth) {
        Terrain t = new Terrain(width, depth);
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                boolean gap = x == (z / 2 % 2 == 0 ? 0 : width - 1);
                if (z % 2 == 0 || gap) {
                    t.setWalkable(x, z, 64, 1);
                }
            }
        }
        t.addGoal(width - 1, 0);
        return t;
    }
}
