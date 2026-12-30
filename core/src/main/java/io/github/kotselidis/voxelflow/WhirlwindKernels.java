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
    /** What the view holds: the eye's place, the time in seconds and the strength from 0 to 1. */
    static final int VIEW = 5;
    private static final float TALL = 82;
    private static final float RADIUS = 29;
    private static final float BLOCK = 1.5f;
    private static final int STEPS = 72;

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
                    side, up, hash(x, y, 1)));
        }
    }

    /**
     * What is seen from the eye through one point of an upright rectangle that stands at the foot and faces the eye.
     *
     * @param side   how far right of the foot the point is
     * @param jitter where in the first step to start, which hides the steps
     */
    static int look(float eyeX, float eyeY, float eyeZ, float time, float strength, float side, float up, float jitter) {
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

        float size = TornadoMath.max(to - from, 0f) / STEPS;
        float seen = 1;
        float red = 0;
        float green = 0;
        float blue = 0;
        float flash = hash(TornadoMath.floor(time * 9), 4, 2) >= 0.93f ? 1 : 0;
        float grown = TALL * (1 - strength) * 0.9f;
        for (int i = 0; i < STEPS; i++) {
            float t = from + (i + jitter) * size;
            float py = eyeY + wayY * t;
            float cellY = TornadoMath.floor(py / BLOCK);
            // Dust comes in blocks here.
            float qy = (cellY + 0.5f) * BLOCK;
            if (size > 0 && seen > 0.03f && qy >= grown) {
                float px = eyeX + wayX * t;
                float pz = eyeZ + wayZ * t;
                float cellX = TornadoMath.floor(px / BLOCK);
                float cellZ = TornadoMath.floor(pz / BLOCK);
                // The middle of the funnel bends as it goes up.
                float middleX = TornadoMath.sin(qy * 0.055f + time * 0.8f) * qy * 0.075f;
                float middleZ = TornadoMath.cos(qy * 0.047f + time * 0.63f) * qy * 0.075f;
                float dx = (cellX + 0.5f) * BLOCK - middleX;
                float dz = (cellZ + 0.5f) * BLOCK - middleZ;
                float r = TornadoMath.sqrt(dx * dx + dz * dz);
                float high = TornadoMath.clamp(qy / TALL, 0f, 1f);
                float wall = 2.6f + 16 * high * TornadoMath.sqrt(high);
                if (r < wall + 9 || r < 13) {
                    float turn = TornadoMath.atan2(dz, dx) + time * (5 - 3 * high) - r * 0.12f;
                    float wide = 1.8f + r * 0.16f;
                    float n = noise(TornadoMath.cos(turn) * wide, TornadoMath.sin(turn) * wide, qy * 0.16f - time * 1.4f);
                    float body = smooth(wall + 1.5f, wall - 1, r) * (0.35f + 0.65f * smooth(wall - 5, wall, r))
                            * smooth(0.30f, 0.68f, n + 0.12f);
                    // Whatever it picks up from the ground.
                    float skirt = n >= 0.56f ? smooth(13, 3, r) * smooth(9, 0, qy) : 0;
                    float loose = hash(TornadoMath.floor(turn * 5), TornadoMath.floor(qy * 0.5f - time * 2),
                            TornadoMath.floor(r * 0.4f)) >= 0.985f ? smooth(wall + 9, wall + 2, r) * smooth(70, 40, qy) : 0;
                    float dust = (body * 0.8f + skirt * 0.6f + loose * 2) * smooth(TALL, TALL - 16, qy);
                    float heart = smooth(wall, 0, r) * n;
                    float hidden = 1 - TornadoMath.exp(-dust * size * 0.9f);

                    // Lit from the west, so that the funnel looks round.
                    float outX = px - middleX;
                    float outZ = pz - middleZ;
                    float out = TornadoMath.max(0.001f, TornadoMath.sqrt(outX * outX + outZ * outZ));
                    float shade = (0.62f + 0.38f * hash(cellX, cellY, cellZ)) * (0.72f + 0.28f * (0.6f * outZ - 0.8f * outX) / out);
                    // Light climbs through its heart, and now and then lightning fills it.
                    float climb = 0.5f + 0.5f * TornadoMath.sin(time * 4 - py * 0.28f);
                    float glow = heart * (0.25f + 1.3f * climb * climb * climb);
                    float bolt = flash * (0.3f + heart);
                    float share = seen * hidden;
                    red += share * ((0.52f + 0.22f * high) * shade + 0.10f * glow + 0.7f * bolt);
                    green += share * ((0.45f + 0.32f * high) * shade + 0.75f * glow + 0.8f * bolt);
                    blue += share * ((0.38f + 0.46f * high) * shade + glow + bolt);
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
