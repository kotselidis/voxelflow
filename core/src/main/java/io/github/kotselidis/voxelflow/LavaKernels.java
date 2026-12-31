package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * GPU kernels that move lava over the land; {@link CpuLava} does the same sums. All numbers are whole, so that both get
 * the same results: heights and depths are in 256ths of a block, and warmth goes from 0 to {@link Lava#HOT}.
 */
final class LavaKernels {
    private LavaKernels() {
    }

    /** Works out how much leaves every column to the west, east, north and south, and how much warmth goes with it. */
    static void pour(KernelContext ctx, IntArray ground, IntArray depth, IntArray warmth, IntArray leaving, int width, int count) {
        int id = ctx.globalIdx;
        if (id < count) {
            int x = id % width;
            int z = id / width;
            int own = depth.get(id);
            int top = ground.get(id) + own;
            int stiff = Lava.THIN + (Lava.HOT - warmth.get(id)) * Lava.STIFF / Lava.HOT;
            int west = x > 0 ? TornadoMath.max(0, top - ground.get(id - 1) - depth.get(id - 1) - stiff) : 0;
            int east = x < width - 1 ? TornadoMath.max(0, top - ground.get(id + 1) - depth.get(id + 1) - stiff) : 0;
            int north = z > 0 ? TornadoMath.max(0, top - ground.get(id - width) - depth.get(id - width) - stiff) : 0;
            int south = z < width - 1 ? TornadoMath.max(0, top - ground.get(id + width) - depth.get(id + width) - stiff) : 0;
            int most = TornadoMath.max(TornadoMath.max(west, east), TornadoMath.max(north, south));
            int all = west + east + north + south;
            // Some always stays behind.
            int moving = TornadoMath.min(TornadoMath.max(0, own - Lava.RESIDUE), most / 3);
            if (all == 0) {
                all = 1;
            }
            leaving.set(4 * id, moving * west / all);
            leaving.set(4 * id + 1, moving * east / all);
            leaving.set(4 * id + 2, moving * north / all);
            leaving.set(4 * id + 3, moving * south / all);
        }
    }

    /** Works out what every column has afterwards; the warmth is that of everything in it, mixed. */
    static void settle(KernelContext ctx, IntArray depth, IntArray warmth, IntArray leaving, IntArray vents, IntArray nextDepth,
                       IntArray nextWarmth, int width, int count) {
        int id = ctx.globalIdx;
        if (id < count) {
            int x = id % width;
            int z = id / width;
            int kept = depth.get(id) - leaving.get(4 * id) - leaving.get(4 * id + 1) - leaving.get(4 * id + 2) - leaving.get(4 * id + 3);
            int fromWest = x > 0 ? leaving.get(4 * (id - 1) + 1) : 0;
            int fromEast = x < width - 1 ? leaving.get(4 * (id + 1)) : 0;
            int fromNorth = z > 0 ? leaving.get(4 * (id - width) + 3) : 0;
            int fromSouth = z < width - 1 ? leaving.get(4 * (id + width) + 2) : 0;
            int fresh = TornadoMath.max(0, vents.get(id));
            int all = kept + fromWest + fromEast + fromNorth + fromSouth + fresh;
            int warm = kept * warmth.get(id) + fresh * Lava.HOT;
            if (fromWest > 0) {
                warm += fromWest * warmth.get(id - 1);
            }
            if (fromEast > 0) {
                warm += fromEast * warmth.get(id + 1);
            }
            if (fromNorth > 0) {
                warm += fromNorth * warmth.get(id - width);
            }
            if (fromSouth > 0) {
                warm += fromSouth * warmth.get(id + width);
            }
            int mixed = 0;
            if (all > 0) {
                // It cools at the surface, so that thin lava does so sooner. Water, a vent below 0, quenches it.
                int loss = Lava.LOSS / (all + Lava.THIN) + 1;
                if (vents.get(id) < 0) {
                    loss = Lava.HOT;
                }
                mixed = TornadoMath.max(0, warm / all - loss);
            }
            nextDepth.set(id, all);
            nextWarmth.set(id, mixed);
        }
    }

    /** Turns whatever has gone cold into ground. */
    static void harden(KernelContext ctx, IntArray ground, IntArray depth, IntArray warmth, IntArray nextDepth, IntArray nextWarmth, int count) {
        int id = ctx.globalIdx;
        if (id < count) {
            int deep = nextDepth.get(id);
            int warm = nextWarmth.get(id);
            if (deep > 0 && warm < Lava.COLD) {
                ground.set(id, ground.get(id) + deep);
                deep = 0;
                warm = 0;
            }
            depth.set(id, deep);
            warmth.set(id, warm);
        }
    }
}
