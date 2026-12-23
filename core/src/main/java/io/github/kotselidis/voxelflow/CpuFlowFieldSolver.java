package io.github.kotselidis.voxelflow;

import java.util.Arrays;
import java.util.stream.IntStream;

/** Dijkstra with a circular bucket queue, followed by a multi-threaded direction pass. */
public final class CpuFlowFieldSolver implements FlowFieldSolver {
    private static final int BUCKETS = 14 * Terrain.MAX_COST + 1;

    private final int[][] buckets = new int[BUCKETS][64];
    private final int[] sizes = new int[BUCKETS];

    @Override
    public FlowField solve(Terrain t) {
        int[] distance = distances(t);
        byte[] direction = new byte[distance.length];
        IntStream.range(0, t.depth).parallel().forEach(z -> directions(t, distance, direction, z));
        return new FlowField(t.width, t.depth, distance, direction);
    }

    private int[] distances(Terrain t) {
        int[] cells = t.cells;
        int[] dist = new int[cells.length];
        Arrays.fill(dist, FlowField.UNREACHABLE);
        Arrays.fill(sizes, 0);
        int pending = 0;
        for (int i = 0; i < cells.length; i++) {
            if ((cells[i] & Terrain.GOAL) != 0) {
                dist[i] = 0;
                push(0, i);
                pending++;
            }
        }
        for (int d = 0; pending > 0; d++) {
            int b = d % BUCKETS;
            for (int k = 0; k < sizes[b]; k++) {
                int to = buckets[b][k];
                pending--;
                if (dist[to] != d) {
                    continue;
                }
                int x = to % t.width;
                int z = to / t.width;
                int cost = Terrain.cost(cells[to]);
                for (int n = 0; n < 9; n++) {
                    int dx = n % 3 - 1;
                    int dz = n / 3 - 1;
                    int fx = x - dx;
                    int fz = z - dz;
                    if (n == 4 || fx < 0 || fz < 0 || fx >= t.width || fz >= t.depth) {
                        continue;
                    }
                    int from = fz * t.width + fx;
                    int next = d + (dx != 0 && dz != 0 ? 14 : 10) * cost;
                    if (next < dist[from] && allowed(cells, from, dx, dz * t.width)) {
                        dist[from] = next;
                        push(next % BUCKETS, from);
                        pending++;
                    }
                }
            }
            sizes[b] = 0;
        }
        return dist;
    }

    private static void directions(Terrain t, int[] dist, byte[] out, int z) {
        for (int x = 0; x < t.width; x++) {
            int i = z * t.width + x;
            int best = FlowField.UNREACHABLE;
            int dir = FlowField.STAY;
            if (dist[i] != 0) {
                for (int n = 0; n < 9; n++) {
                    int dx = n % 3 - 1;
                    int dz = n / 3 - 1;
                    if (n == 4 || x + dx < 0 || z + dz < 0 || x + dx >= t.width || z + dz >= t.depth) {
                        continue;
                    }
                    int to = i + dz * t.width + dx;
                    int d = dist[to] + (dx != 0 && dz != 0 ? 14 : 10) * Terrain.cost(t.cells[to]);
                    if (d < best && allowed(t.cells, i, dx, dz * t.width)) {
                        best = d;
                        dir = n;
                    }
                }
            }
            out[i] = (byte) dir;
        }
    }

    /** Diagonal steps must not cut corners. */
    private static boolean allowed(int[] cells, int from, int dx, int dzOffset) {
        int c = cells[from];
        return Terrain.canStep(c, cells[from + dzOffset + dx])
                && (dx == 0 || dzOffset == 0
                || Terrain.canStep(c, cells[from + dx]) && Terrain.canStep(c, cells[from + dzOffset]));
    }

    private void push(int b, int cell) {
        if (sizes[b] == buckets[b].length) {
            buckets[b] = Arrays.copyOf(buckets[b], sizes[b] * 2);
        }
        buckets[b][sizes[b]++] = cell;
    }
}
