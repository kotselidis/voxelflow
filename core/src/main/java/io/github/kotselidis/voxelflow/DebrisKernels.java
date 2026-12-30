package io.github.kotselidis.voxelflow;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * GPU kernel that moves whatever a whirlwind picks up. Every piece keeps its place, speed and colour from one step to
 * the next. Lengths are in blocks and times in seconds.
 */
final class DebrisKernels {
    /** What the scene holds; see {@link Debris#step}. */
    static final int SCENE = 9;
    private static final float TALL = 82;
    private static final float GRAVITY = 9;

    private DebrisKernels() {
    }

    /**
     * Places hold x, y, z and the seconds left, which are 0 while a piece waits on the ground. Speeds hold x, y, z and
     * the size. The land is a square around the origin, {@code side} columns wide, with a colour of 0 where there is
     * nothing to pick up.
     */
    static void step(KernelContext ctx, FloatArray scene, FloatArray land, IntArray cover, FloatArray places,
                     FloatArray speeds, IntArray colors, int count, int side) {
        int id = ctx.globalIdx;
        if (id < count) {
            float seconds = scene.get(0);
            float time = scene.get(1);
            float footX = scene.get(2);
            float footY = scene.get(3);
            float footZ = scene.get(4);
            float strength = scene.get(7);
            float turn = scene.get(8);
            float low = id % 256;
            float high = id / 256;
            float left = places.get(4 * id + 3);
            float half = side * 0.5f;

            if (left <= 0) {
                // Not all of them at once.
                if (WhirlwindKernels.hash(low, high, turn) < seconds * 0.7f * strength) {
                    float angle = WhirlwindKernels.hash(low, high, turn + 17) * 6.2831853f;
                    float away = 1 + 13 * TornadoMath.sqrt(WhirlwindKernels.hash(low, high, turn + 31));
                    float x = footX + TornadoMath.cos(angle) * away;
                    float z = footZ + TornadoMath.sin(angle) * away;
                    int column = column(x, z, half, side);
                    int color = column < 0 ? 0 : cover.get(column);
                    if (color != 0) {
                        float bulk = WhirlwindKernels.hash(low, high, 5);
                        places.set(4 * id, x);
                        places.set(4 * id + 1, land.get(column) + 0.1f);
                        places.set(4 * id + 2, z);
                        places.set(4 * id + 3, 5 + 9 * WhirlwindKernels.hash(low, high, turn + 47));
                        speeds.set(4 * id, 0);
                        speeds.set(4 * id + 1, 1);
                        speeds.set(4 * id + 2, 0);
                        // Many small pieces and a few large ones.
                        speeds.set(4 * id + 3, 0.05f + 0.22f * bulk * bulk * bulk);
                        colors.set(id, color);
                    }
                }
            } else {
                float x = places.get(4 * id);
                float y = places.get(4 * id + 1);
                float z = places.get(4 * id + 2);
                float up = TornadoMath.clamp(y - footY, 0, TALL);
                // The same bends as the funnel has.
                float dx = x - footX - TornadoMath.sin(up * 0.055f + time * 0.8f) * up * 0.075f;
                float dz = z - footZ - TornadoMath.cos(up * 0.047f + time * 0.63f) * up * 0.075f;
                float r = TornadoMath.max(0.1f, TornadoMath.sqrt(dx * dx + dz * dz));
                float share = up / TALL;
                float wall = 2.6f + 16 * share * TornadoMath.sqrt(share);
                float own = WhirlwindKernels.hash(low, high, 3);
                float ring = wall * (0.9f + 0.7f * own) + 1.5f * own;
                float top = 12 + 62 * WhirlwindKernels.hash(low, high, 9);

                float hold = strength * TornadoMath.exp(-TornadoMath.max(0f, r - wall - 3) * 0.16f);
                float spin = 9 + 9 * own;
                float pull = TornadoMath.clamp((ring - r) * 1.6f, -9f, 9f);
                float lift = 11 * (1 - up / top);
                // Round the funnel, towards its wall and up; or down again once it has let go.
                float wantX = hold * (dz / r * spin + dx / r * pull + scene.get(5));
                float wantY = hold * lift - (1 - hold) * GRAVITY;
                float wantZ = hold * (-dx / r * spin + dz / r * pull + scene.get(6));
                float follow = TornadoMath.min(1f, seconds * (1.6f + 2.6f * WhirlwindKernels.hash(low, high, 13)));
                float vx = speeds.get(4 * id) + (wantX - speeds.get(4 * id)) * follow;
                float vy = speeds.get(4 * id + 1) + (wantY - speeds.get(4 * id + 1)) * follow;
                float vz = speeds.get(4 * id + 2) + (wantZ - speeds.get(4 * id + 2)) * follow;
                x += vx * seconds;
                y += vy * seconds;
                z += vz * seconds;
                left -= seconds;

                int column = column(x, z, half, side);
                if (column < 0) {
                    left = 0;
                } else if (y < land.get(column) + 0.05f) {
                    // Lies there for a moment before it is gone.
                    y = land.get(column) + 0.05f;
                    vx = 0;
                    vy = TornadoMath.max(vy, 0f);
                    vz = 0;
                    left -= 3 * seconds;
                }
                places.set(4 * id, x);
                places.set(4 * id + 1, y);
                places.set(4 * id + 2, z);
                places.set(4 * id + 3, TornadoMath.max(left, 0f));
                speeds.set(4 * id, vx);
                speeds.set(4 * id + 1, vy);
                speeds.set(4 * id + 2, vz);
            }
        }
    }

    /** Where in the land a place is, or -1 outside. */
    private static int column(float x, float z, float half, int side) {
        int cx = (int) TornadoMath.floor(x + half);
        int cz = (int) TornadoMath.floor(z + half);
        return cx < 0 || cz < 0 || cx >= side || cz >= side ? -1 : cz * side + cx;
    }
}
