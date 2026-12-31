package io.github.kotselidis.voxelflow;

/** Does the same sums as {@link LavaKernels}, one column after the other. */
public final class CpuLava implements Lava {
    private final int side;
    private final int[] ground;
    private int[] depth;
    private int[] warmth;
    private int[] nextDepth;
    private int[] nextWarmth;
    private final int[] leaving;

    public CpuLava(int[] ground, int side) {
        if (ground.length != side * side) {
            throw new IllegalArgumentException("expected " + side * side + " columns");
        }
        this.side = side;
        this.ground = ground.clone();
        depth = new int[ground.length];
        warmth = new int[ground.length];
        nextDepth = new int[ground.length];
        nextWarmth = new int[ground.length];
        leaving = new int[4 * ground.length];
    }

    @Override
    public void flow(int[] vents, int steps, State out) {
        for (int i = 0; i < steps; i++) {
            pour();
            settle(vents);
            harden();
        }
        System.arraycopy(ground, 0, out.ground(), 0, ground.length);
        System.arraycopy(depth, 0, out.depth(), 0, depth.length);
        System.arraycopy(warmth, 0, out.warmth(), 0, warmth.length);
    }

    private void pour() {
        for (int i = 0; i < ground.length; i++) {
            int x = i % side;
            int z = i / side;
            int top = ground[i] + depth[i];
            int stiff = THIN + (HOT - warmth[i]) * STIFF / HOT;
            int west = x > 0 ? fall(top, i - 1, stiff) : 0;
            int east = x < side - 1 ? fall(top, i + 1, stiff) : 0;
            int north = z > 0 ? fall(top, i - side, stiff) : 0;
            int south = z < side - 1 ? fall(top, i + side, stiff) : 0;
            int most = Math.max(Math.max(west, east), Math.max(north, south));
            int all = Math.max(1, west + east + north + south);
            int moving = Math.min(Math.max(0, depth[i] - RESIDUE), most / 3);
            leaving[4 * i] = moving * west / all;
            leaving[4 * i + 1] = moving * east / all;
            leaving[4 * i + 2] = moving * north / all;
            leaving[4 * i + 3] = moving * south / all;
        }
    }

    private int fall(int top, int to, int stiff) {
        return Math.max(0, top - ground[to] - depth[to] - stiff);
    }

    private void settle(int[] vents) {
        for (int i = 0; i < ground.length; i++) {
            int x = i % side;
            int z = i / side;
            int kept = depth[i] - leaving[4 * i] - leaving[4 * i + 1] - leaving[4 * i + 2] - leaving[4 * i + 3];
            int fresh = Math.max(0, vents[i]);
            int all = kept + fresh;
            int warm = kept * warmth[i] + fresh * HOT;
            if (x > 0) {
                all += leaving[4 * (i - 1) + 1];
                warm += leaving[4 * (i - 1) + 1] * warmth[i - 1];
            }
            if (x < side - 1) {
                all += leaving[4 * (i + 1)];
                warm += leaving[4 * (i + 1)] * warmth[i + 1];
            }
            if (z > 0) {
                all += leaving[4 * (i - side) + 3];
                warm += leaving[4 * (i - side) + 3] * warmth[i - side];
            }
            if (z < side - 1) {
                all += leaving[4 * (i + side) + 2];
                warm += leaving[4 * (i + side) + 2] * warmth[i + side];
            }
            int loss = vents[i] < 0 ? HOT : LOSS / (all + THIN) + 1;
            nextDepth[i] = all;
            nextWarmth[i] = all == 0 ? 0 : Math.max(0, warm / all - loss);
        }
    }

    private void harden() {
        for (int i = 0; i < ground.length; i++) {
            if (nextDepth[i] > 0 && nextWarmth[i] < COLD) {
                ground[i] += nextDepth[i];
                nextDepth[i] = 0;
                nextWarmth[i] = 0;
            }
        }
        int[] d = depth;
        depth = nextDepth;
        nextDepth = d;
        int[] w = warmth;
        warmth = nextWarmth;
        nextWarmth = w;
    }

    @Override
    public void close() {
    }
}
