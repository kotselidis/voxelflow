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
        for (int row = 0; row < size / 16; row++) {
            scanRow(level, originX, originZ, terrain, row);
        }
        return terrain;
    }

    /** Reads one row of chunks again. */
    static void scanRow(ServerLevel level, int originX, int originZ, Terrain terrain, int row) {
        int minY = level.getMinY();
        for (int cx = 0; cx < terrain.width() / 16; cx++) {
            LevelChunk chunk = level.getChunkSource().getChunkNow((originX >> 4) + cx, (originZ >> 4) + row);
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int top = chunk == null ? minY - 1 : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    if (top >= minY && chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) >= top) {
                        terrain.setWalkable(cx * 16 + x, row * 16 + z, top + 1 - minY, 1);
                    } else {
                        terrain.setBlocked(cx * 16 + x, row * 16 + z);
                    }
                }
            }
        }
    }
}
