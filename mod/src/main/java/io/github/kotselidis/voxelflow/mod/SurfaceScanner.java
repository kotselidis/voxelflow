package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.Terrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Reads the open-air surface of loaded chunks. Interiors, caves and bridges' undersides are not covered. */
final class SurfaceScanner {
    private SurfaceScanner() {
    }

    /** {@code originX} and {@code originZ} must be chunk-aligned. Unloaded chunks and water are blocked. */
    static Terrain scan(ServerLevel level, int originX, int originZ, int size) {
        Terrain terrain = new Terrain(size, size);
        int minY = level.getMinY();
        for (int cz = 0; cz < size / 16; cz++) {
            for (int cx = 0; cx < size / 16; cx++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow((originX >> 4) + cx, (originZ >> 4) + cz);
                if (chunk == null) {
                    continue;
                }
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                        int solid = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z);
                        if (top >= minY && solid >= top) {
                            terrain.setWalkable(cx * 16 + x, cz * 16 + z, top + 1 - minY, 1);
                        }
                    }
                }
            }
        }
        return terrain;
    }
}
