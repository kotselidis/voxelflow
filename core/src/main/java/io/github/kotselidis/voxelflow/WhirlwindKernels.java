package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * GPU kernel that paints a whirlwind. Every pixel follows one line of sight through a column of dust, which is
 * worked out on the way from noise alone. Lengths are in blocks, and places are relative to the foot of the whirlwind.
 */
final class WhirlwindKernels {
    /** What the view holds: the eye's place, the time in seconds, the strength and the lightning, both from 0 to 1. */
    static final int VIEW = 6;
    private static final float TALL = 82;
    private static final float RADIUS = 29;
    private static final int STEPS = 40;

    private WhirlwindKernels() {
    }

    /** Row 0 is at the foot. Pixels are ABGR, the order in which their bytes go to a texture. */
    static void paint(KernelContext ctx, FloatArray view, IntArray pixels, int width, int height) {
        int x = ctx.globalIdx;
        int y = ctx.globalIdy;
        if (x < width && y < height) {
            float side = ((x + 0.5f) / width * 2 - 1) * WhirlwindPainter.HALF_WIDTH;
            float up = (y + 0.5f) / height * WhirlwindPainter.HEIGHT;
            pixels.set(y * width + x, look(view.get(0), view.get(1), view.get(2), view.get(3), view.get(4),
                    view.get(5), side, up, hash(x, y, 1)));
        }
    }

    /**
     * What is seen from the eye through one point of an upright rectangle that stands at the foot and faces the eye.
     *
     * @param side   how far right of the foot the point is
     * @param jitter where in the first step to start, which hides the steps
     */
    static int look(float eyeX, float eyeY, float eyeZ, float time, float strength, float flash, float side, float up, float jitter) {
        float away = TornadoMath.max(0.01f, TornadoMath.sqrt(eyeX * eyeX + eyeZ * eyeZ));
        float wayX = -eyeX + eyeZ / away * side;
        float wayY = up - eyeY;
        float wayZ = -eyeZ - eyeX / away * side;
        float length = TornadoMath.sqrt(wayX * wayX + wayY * wayY + wayZ * wayZ);
        wayX = wayX / length;
        wayY = wayY / length;
        wayZ = wayZ / length;

        // Where the way goes through an upright cylinder.
        float a = TornadoMath.max(wayX * wayX + wayZ * wayZ, 0.00001f);
        float b = eyeX * wayX + eyeZ * wayZ;
        float inside = b * b - a * (eyeX * eyeX + eyeZ * eyeZ - RADIUS * RADIUS);
        float root = TornadoMath.sqrt(TornadoMath.max(inside, 0f));
        float rise = TornadoMath.abs(wayY) < 0.00001f ? 0.00001f : wayY;
        float y0 = -eyeY / rise;
        float y1 = (TALL - eyeY) / rise;
        float from = TornadoMath.max(TornadoMath.max(0f, (-b - root) / a), TornadoMath.min(y0, y1));
        float to = TornadoMath.min((-b + root) / a, TornadoMath.max(y0, y1));

        // The funnel is much narrower than that at most heights, so look only around the part that the way goes past.
        float low = eyeY + wayY * (wayY > 0 ? from : to);
        float top = eyeY + wayY * (wayY > 0 ? to : from);
        float lowX = middleX(low, time);
        float lowZ = middleZ(low, time);
        float topX = middleX(top, time);
        float topZ = middleZ(top, time);
        float apart = TornadoMath.sqrt((topX - lowX) * (topX - lowX) + (topZ - lowZ) * (topZ - lowZ));
        float around = TornadoMath.max(funnel(top) + 4, low < 14 ? 22f : 0f) + apart * 0.5f + 1.5f;
        float offX = eyeX - (lowX + topX) * 0.5f;
        float offZ = eyeZ - (lowZ + topZ) * 0.5f;
        b = offX * wayX + offZ * wayZ;
        inside = b * b - a * (offX * offX + offZ * offZ - around * around);
        root = TornadoMath.sqrt(TornadoMath.max(inside, 0f));
        from = TornadoMath.max(from, (-b - root) / a);
        to = TornadoMath.min(to, (-b + root) / a);

        float size = inside <= 0 ? 0 : TornadoMath.max(to - from, 0f) / STEPS;
        float seen = 1;
        float red = 0;
        float green = 0;
        float blue = 0;
        float grown = TALL * (1 - strength) * 0.9f;
        for (int i = 0; i < STEPS; i++) {
            float t = from + (i + jitter) * size;
            float py = eyeY + wayY * t;
            if (size > 0 && seen > 0.02f && py >= grown) {
                float dx = eyeX + wayX * t - middleX(py, time);
                float dz = eyeZ + wayZ * t - middleZ(py, time);
                float r = TornadoMath.sqrt(dx * dx + dz * dz);
                float high = TornadoMath.clamp(py / TALL, 0f, 1f);
                float wall = funnel(py);
                if (r < wall + 4 || r < 22 && py < 14) {
                    float turn = TornadoMath.atan2(dz, dx) + time * (5 - 3 * high) - r * 0.12f;
                    float wide = 1.8f + r * 0.16f;
                    float ax = TornadoMath.cos(turn) * wide;
                    float az = TornadoMath.sin(turn) * wide;
                    float ay = py * 0.16f - time * 1.4f;
                    // Big billows with smaller ones on them.
                    float n = noise(ax, az, ay) * 0.56f + noise(ax * 2.7f + 5, az * 2.7f, ay * 2.3f) * 0.29f
                            + noise(ax * 6.5f, az * 6.5f + 9, ay * 3.4f) * 0.15f;
                    // They make the outside ragged.
                    float edge = r + (n - 0.5f) * 6;
                    float body = smooth(wall + 2, wall - 1.5f, edge) * (0.5f + 0.5f * smooth(wall - 7, wall, r))
                            * smooth(0.28f, 0.56f, n);
                    // Whatever it picks up from the ground.
                    float skirt = smooth(21, 5, r) * smooth(11, 0, py + (n - 0.5f) * 14) * smooth(0.36f, 0.62f, n);
                    float dust = (body * 0.9f + skirt * 0.34f) * smooth(TALL, TALL - 12, py);
                    float hidden = 1 - TornadoMath.exp(-dust * size);

                    // Light from high in the west has to come through the dust that lies in its way.
                    float toLight = (0.8f * dx - 0.6f * dz);
                    float reach = TornadoMath.max(wall * wall - (r * r - toLight * toLight), 0f);
                    float through = TornadoMath.max(toLight + TornadoMath.sqrt(reach), 0f);
                    float lit = TornadoMath.exp(-through * 0.17f) * (0.30f + 1.7f * (n - 0.2f));
                    float shade = 0.24f + 1.05f * lit;
                    float ground = smooth(26, 2, py);
                    // A little light climbs through its heart, and lightning in the cloud shines down into it.
                    float heart = smooth(wall, 0, r) * n;
                    float climb = 0.5f + 0.5f * TornadoMath.sin(time * 4 - py * 0.28f);
                    float glow = heart * (0.05f + 0.45f * climb * climb * climb);
                    float bolt = flash * (0.15f + 0.95f * high * high) * (0.5f + n);
                    float share = seen * hidden;
                    red += share * (mix(0.45f, 0.44f, ground) * shade + 0.06f * glow + 0.75f * bolt);
                    green += share * (mix(0.49f, 0.37f, ground) * shade + 0.60f * glow + 0.85f * bolt);
                    blue += share * (mix(0.55f, 0.30f, ground) * shade + 0.85f * glow + bolt);
                    seen = seen * (1 - hidden);
                }
            }
        }
        float full = 1 - seen;
        if (full < 0.004f) {
            // The colour of dust all the same, for the pixels beside it are blended with this one.
            return 0x00B0A8A0;
        }
        int alpha = level(full * smooth(0, 0.15f, strength));
        return alpha << 24 | level(blue / full) << 16 | level(green / full) << 8 | level(red / full);
    }

    /** The middle of the funnel bends as it goes up. */
    private static float middleX(float y, float time) {
        return TornadoMath.sin(y * 0.055f + time * 0.8f) * y * 0.075f;
    }

    private static float middleZ(float y, float time) {
        return TornadoMath.cos(y * 0.047f + time * 0.63f) * y * 0.075f;
    }

    /** How wide it is. */
    private static float funnel(float y) {
        float high = TornadoMath.clamp(y / TALL, 0f, 1f);
        return 2.6f + 16 * high * TornadoMath.sqrt(high);
    }

    private static int level(float share) {
        return (int) (TornadoMath.clamp(share, 0f, 1f) * 255 + 0.5f);
    }

    /** From 0 at {@code from} to 1 at {@code to}, which may be the lower one. */
    private static float smooth(float from, float to, float value) {
        float t = TornadoMath.clamp((value - from) / (to - from), 0f, 1f);
        return t * t * (3 - 2 * t);
    }

    private static float fract(float value) {
        return value - TornadoMath.floor(value);
    }

    static float hash(float x, float y, float z) {
        float a = fract(x * 0.1031f);
        float b = fract(y * 0.1031f);
        float c = fract(z * 0.1031f);
        float d = a * (c + 31.32f) + b * (b + 31.32f) + c * (a + 31.32f);
        return fract((a + d + b + d) * (c + d));
    }

    private static float mix(float a, float b, float share) {
        return a + (b - a) * share;
    }

    private static float noise(float x, float y, float z) {
        float ix = TornadoMath.floor(x);
        float iy = TornadoMath.floor(y);
        float iz = TornadoMath.floor(z);
        float fx = smooth(0, 1, x - ix);
        float fy = smooth(0, 1, y - iy);
        float fz = smooth(0, 1, z - iz);
        float low = mix(mix(hash(ix, iy, iz), hash(ix + 1, iy, iz), fx),
                mix(hash(ix, iy + 1, iz), hash(ix + 1, iy + 1, iz), fx), fy);
        float high = mix(mix(hash(ix, iy, iz + 1), hash(ix + 1, iy, iz + 1), fx),
                mix(hash(ix, iy + 1, iz + 1), hash(ix + 1, iy + 1, iz + 1), fx), fy);
        return mix(low, high, fz);
    }
}
