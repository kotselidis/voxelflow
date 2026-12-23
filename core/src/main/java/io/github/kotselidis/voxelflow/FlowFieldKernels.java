package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.types.arrays.ByteArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * GPU kernels. Distances are integers that only ever decrease towards a unique fixed point,
 * so the result does not depend on scheduling, device or vendor.
 */
final class FlowFieldKernels {
    static final int TILE = Terrain.TILE;
    /** A tile plus a one-cell border. */
    static final int SIDE = TILE + 2;
    static final int AREA = SIDE * SIDE;
    static final int GROUP = TILE * TILE;
    static final int INNER_STEPS = 12;
    /** About how far the wavefront moves in one pass. */
    static final int ADVANCE = 100;
    static final int INF = FlowField.UNREACHABLE;

    private FlowFieldKernels() {
    }

    /**
     * Initialises the distances and works out once which steps each cell allows.
     * The map may be several separate maps of {@code mapDepth} rows, one below the other; no step leads
     * from one to the next, which keeps them apart in every later pass.
     * links holds the cell's cost in bits 0-7 and one bit per allowed neighbour from bit 8.
     */
    static void seed(KernelContext ctx, IntArray cells, IntArray dist, IntArray links, int width, int depth,
                     int mapDepth) {
        int x = ctx.globalIdx;
        int z = ctx.globalIdy;
        if (x < width && z < depth) {
            int i = z * width + x;
            int top = z - z % mapDepth;
            int from = cells.get(i);
            int link = from & 0xFF;
            for (int n = 0; n < 9; n++) {
                int nx = x + n % 3 - 1;
                int nz = z + n / 3 - 1;
                if (n != 4 && nx >= 0 && nz >= top && nx < width && nz < top + mapDepth) {
                    // For a straight step one of the side cells is the cell itself, which always passes.
                    if (Terrain.canStep(from, cells.get(nz * width + nx))
                            && Terrain.canStep(from, cells.get(z * width + nx))
                            && Terrain.canStep(from, cells.get(nz * width + x))) {
                        link = link | (256 << n);
                    }
                }
            }
            links.set(i, link);
            dist.set(i, (from & Terrain.GOAL) != 0 ? 0 : INF);
        }
    }

    /**
     * Relaxes the listed tiles that are due. A tile is pending while it or a neighbour has changed since
     * it was last relaxed, and due once such a change is not too far ahead of its map's wavefront:
     * distances found early are likely to be replaced, so spreading them is wasted work.
     *
     * stamps[tile] is the last pass that changed the tile, low[tile] one of the distances it wrote, and
     * seen[tile] the last pass that relaxed it. round holds the number of the first pass and how many
     * tiles are listed; limits holds how far each map may go in the first pass.
     */
    static void relax(KernelContext ctx, IntArray links, IntArray dist, IntArray stamps, IntArray low, IntArray seen,
                      IntArray list, IntArray round, IntArray limits, int width, int depth, int mapDepth, int task) {
        int id = ctx.groupIdx;
        int[] localLinks = ctx.allocateIntLocalArray(AREA);
        int[] localDist = ctx.allocateIntLocalArray(AREA);
        int[] flags = ctx.allocateIntLocalArray(1);
        // Each group takes one tile, so this bounds check holds for all of a group or none of it,
        // which the barriers below rely on.
        if (id < round.get(1)) {
            int lid = ctx.localIdx;
            int lx = lid % TILE;
            int lz = lid / TILE;
            int tilesX = width / TILE;
            int tilesZ = depth / TILE;
            int tile = list.get(id);
            int tx = tile % tilesX;
            int tz = tile / tilesX;
            int x = tx * TILE + lx;
            int z = tz * TILE + lz;
            int pass = round.get(0) + task;

            // One work-item decides for the whole group, since other groups update the stamps concurrently.
            if (lid == 0) {
                int last = seen.get(tile);
                int first = INF;
                for (int n = 0; n < 9; n++) {
                    int nx = tx + n % 3 - 1;
                    int nz = tz + n / 3 - 1;
                    if (nx >= 0 && nz >= 0 && nx < tilesX && nz < tilesZ) {
                        int from = nz * tilesX + nx;
                        if (stamps.get(from) >= last) {
                            first = Math.min(first, low.get(from));
                        }
                    }
                }
                int due = first <= limits.get(tz * TILE / mapDepth) + task * ADVANCE ? 1 : 0;
                if (due == 1) {
                    seen.set(tile, pass);
                }
                flags[0] = due;
            }
            ctx.localBarrier();

            if (flags[0] == 1) {
                for (int i = lid; i < AREA; i += GROUP) {
                    int gx = tx * TILE + i % SIDE - 1;
                    int gz = tz * TILE + i / SIDE - 1;
                    int link = 0;
                    int d = INF;
                    if (gx >= 0 && gz >= 0 && gx < width && gz < depth) {
                        link = links.get(gz * width + gx);
                        d = dist.get(gz * width + gx);
                    }
                    localLinks[i] = link;
                    localDist[i] = d;
                }
                ctx.localBarrier();

                int me = (lz + 1) * SIDE + lx + 1;
                int link = localLinks[me];
                int before = localDist[me];
                for (int step = 0; step < INNER_STEPS; step++) {
                    int best = localDist[me];
                    for (int n = 0; n < 9; n++) {
                        if ((link >> (8 + n) & 1) != 0) {
                            int to = me + (n / 3 - 1) * SIDE + n % 3 - 1;
                            best = Math.min(best, localDist[to] + (14 - 4 * (n & 1)) * (localLinks[to] & 0xFF));
                        }
                    }
                    ctx.localBarrier();
                    localDist[me] = best;
                    ctx.localBarrier();
                }
                int after = localDist[me];
                if (after < before) {
                    dist.set(z * width + x, after);
                    low.set(tile, after);
                    stamps.set(tile, pass);
                }
            }
        }
    }

    static void directions(KernelContext ctx, IntArray links, IntArray dist, ByteArray out, int width, int depth) {
        int x = ctx.globalIdx;
        int z = ctx.globalIdy;
        if (x < width && z < depth) {
            int i = z * width + x;
            int link = links.get(i);
            int best = INF;
            int dir = FlowField.STAY;
            if (dist.get(i) != 0) {
                for (int n = 0; n < 9; n++) {
                    if ((link >> (8 + n) & 1) != 0) {
                        int to = i + (n / 3 - 1) * width + n % 3 - 1;
                        int d = dist.get(to) + (14 - 4 * (n & 1)) * (links.get(to) & 0xFF);
                        if (d < best) {
                            best = d;
                            dir = n;
                        }
                    }
                }
            }
            out.set(i, (byte) dir);
        }
    }
}
