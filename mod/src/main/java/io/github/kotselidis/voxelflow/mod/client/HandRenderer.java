package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.VolcanoShape;
import io.github.kotselidis.voxelflow.hands.Gestures;
import io.github.kotselidis.voxelflow.hands.Hand;
import io.github.kotselidis.voxelflow.hands.HandWatch;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Draws the outline of what hands are shaping, and the hands themselves as light in front of the player. */
final class HandRenderer {
    // What the shader makes of a square: a slope with lines of equal height, a line, or a dot.
    private static final int SLOPE = 0;
    private static final int LINE = 1;
    private static final int DOT = 2;

    private static final int ROUND = 72;
    private static final int RINGS = 20;
    private static final float ABOVE = 0.15f;
    /** The share of its distance that the mark on the ground is wide, so that it can be seen from far away. */
    private static final float AIM_SHARE = 0.055f;
    private static final float AIM_LEAST = 2;
    private static final int[][] BONES = {{0, 1, 2, 3, 4}, {0, 5, 6, 7, 8}, {5, 9, 10, 11, 12}, {9, 13, 14, 15, 16}, {13, 17, 18, 19, 20}, {0, 17}};
    /** How far in front of the eye the hands are. */
    private static final float NEAR = 0.6f;
    private static final float THICK = 0.003f;
    /** From the wrist to the middle finger, as a share of the screen's height: hands near the camera would hide everything. */
    private static final double LARGEST = 0.1;

    private static final int CYAN = 0x35C8FF;
    private static final int GOLD = 0xFFB040;
    private static final int RED = 0xFF3820;
    private static final int PINK = 0xFF50B0;

    private HandRenderer() {
    }

    /**
     * @param held    what to draw the outline of, or null
     * @param blocked whether it cannot rise there
     * @param target  where a finger points, or null
     * @param hands   21 points for each, in dots of the picture
     */
    static void submit(LevelSubmitContext context, HandControl.Held held, boolean blocked, Vec3 target, HandWatch.View seen, float[][] hands) {
        if (held == null && target == null && hands.length == 0) {
            return;
        }
        CameraRenderState camera = context.levelState().cameraRenderState;
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.OUTLINE, (pose, out) -> {
            if (held != null) {
                outline(held, camera.pos, blocked ? RED : GOLD, pose, out);
            }
            if (target != null) {
                aim(target.subtract(camera.pos), pose, out);
            }
            for (int i = 0; i < hands.length; i++) {
                hand(hands[i], isPinching(seen, i), color(seen, i), camera, seen.width(), seen.height(), pose, out);
            }
        });
    }

    private static boolean isPinching(HandWatch.View seen, int hand) {
        return hand < seen.hands().size() && seen.hands().get(hand).isPinching(seen.state().holds());
    }

    private static int color(HandWatch.View seen, int hand) {
        if (hand >= seen.hands().size()) {
            return CYAN;
        }
        Hand one = seen.hands().get(hand);
        return isPinching(seen, hand) ? GOLD : one.isFist() ? PINK : CYAN;
    }

    /** Just the shape that the server will build, on the ground as it is. */
    private static void outline(HandControl.Held held, Vec3 eye, int color, PoseStack.Pose pose, VertexConsumer out) {
        VolcanoShape shape = held.shape();
        float reach = shape.radius() * 1.15f;
        float[][] at = new float[(RINGS + 1) * ROUND][];
        for (int ring = 0; ring <= RINGS; ring++) {
            float r = reach * ring / RINGS;
            for (int i = 0; i < ROUND; i++) {
                float angle = i * Mth.TWO_PI / ROUND;
                float dx = r * Mth.cos(angle);
                float dz = r * Mth.sin(angle);
                float rise = (float) (shape.rise(dx, dz) * held.risen());
                int ground = held.ground(held.x + Mth.floor(dx + 0.5f), held.z + Mth.floor(dz + 0.5f)).y();
                at[ring * ROUND + i] = new float[]{(float) (held.x + 0.5 + dx - eye.x), (float) (ground + 1 + rise - eye.y) + ABOVE,
                        (float) (held.z + 0.5 + dz - eye.z), rise};
            }
        }
        int alpha = (int) (255 * Math.min(1, held.left()));
        for (int ring = 0; ring < RINGS; ring++) {
            for (int i = 0; i < ROUND; i++) {
                int next = (i + 1) % ROUND;
                float[] a = at[ring * ROUND + i];
                float[] b = at[ring * ROUND + next];
                float[] c = at[(ring + 1) * ROUND + next];
                float[] d = at[(ring + 1) * ROUND + i];
                if (a[3] + b[3] + c[3] + d[3] <= 0) {
                    continue;
                }
                slope(out, pose, a, i, color, alpha);
                slope(out, pose, b, i + 1, color, alpha);
                slope(out, pose, c, i + 1, color, alpha);
                slope(out, pose, d, i, color, alpha);
            }
        }
    }

    private static void slope(VertexConsumer out, PoseStack.Pose pose, float[] at, int side, int color, int alpha) {
        // Where it meets the ground it fades out.
        int here = (int) (alpha * Math.min(1, at[3]));
        out.addVertex(pose, at[0], at[1], at[2]).setColor(here << 24 | color).setUv(side, at[3]).setUv2(SLOPE, 0);
    }

    private static void aim(Vec3 at, PoseStack.Pose pose, VertexConsumer out) {
        float y = (float) at.y + ABOVE;
        float size = Math.max(AIM_LEAST, (float) at.length() * AIM_SHARE);
        float thick = size * 0.2f;
        flat(out, pose, (float) at.x, y, (float) at.z, size * 0.3f, GOLD);
        // And a beam above it, as the ground may be seen from the side.
        double away = Math.max(0.01, at.horizontalDistance());
        for (int i = 0; i < 4; i++) {
            int side = i == 0 || i == 3 ? -1 : 1;
            out.addVertex(pose, (float) (at.x - at.z / away * side * thick), y + (i < 2 ? 0 : size * 2.5f), (float) (at.z + at.x / away * side * thick))
                    .setColor((i < 2 ? 0xFF000000 : 0) | GOLD).setUv(side, 0).setUv2(LINE, 0);
        }
        for (int i = 0; i < ROUND; i++) {
            float a = i * Mth.TWO_PI / ROUND;
            float b = (i + 1) * Mth.TWO_PI / ROUND;
            for (int side = 0; side < 4; side++) {
                float angle = side == 0 || side == 3 ? a : b;
                float r = size + (side < 2 ? -thick : thick);
                out.addVertex(pose, (float) at.x + r * Mth.cos(angle), y, (float) at.z + r * Mth.sin(angle))
                        .setColor(0xFF000000 | GOLD).setUv(side < 2 ? -1 : 1, 0).setUv2(LINE, 0);
            }
        }
    }

    private static void flat(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float size, int color) {
        for (int i = 0; i < 4; i++) {
            int a = i == 0 || i == 3 ? -1 : 1;
            int b = i < 2 ? -1 : 1;
            out.addVertex(pose, x + a * size, y, z + b * size).setColor(0xFF000000 | color).setUv(a, b).setUv2(DOT, 0);
        }
    }

    /** The finger tips stay where they point, and the rest of the hand shrinks towards them. */
    private static void hand(float[] points, boolean isPinching, int color, CameraRenderState camera, int width, int height, PoseStack.Pose pose, VertexConsumer out) {
        Vector3f[] at = new Vector3f[Hand.POINTS];
        Hand hand = new Hand(points, 1);
        int other = isPinching ? Hand.THUMB_TIP : Hand.INDEX_TIP;
        double tipX = (hand.x(Hand.INDEX_TIP) + hand.x(other)) / 2;
        double tipY = (hand.y(Hand.INDEX_TIP) + hand.y(other)) / 2;
        double scale = Math.min(1 / (Gestures.REACH * height), LARGEST / Math.max(1, hand.size()));
        double aspect = Math.abs(camera.projectionMatrix.m11() / camera.projectionMatrix.m00());
        for (int p = 0; p < at.length; p++) {
            at[p] = HandControl.way(camera, Gestures.onScreen(tipX, width) + (hand.x(p) - tipX) * scale / aspect,
                    Gestures.onScreen(tipY, height) + (hand.y(p) - tipY) * scale).mul(NEAR);
        }
        Vector3f right = camera.orientation.transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.orientation.transform(new Vector3f(0, 1, 0));
        for (int[] bone : BONES) {
            for (int b = 1; b < bone.length; b++) {
                Vector3f from = at[bone[b - 1]];
                Vector3f to = at[bone[b]];
                Vector3f side = new Vector3f(to).sub(from).cross(from);
                if (side.lengthSquared() < 1e-10f) {
                    continue;
                }
                side.normalize(THICK);
                corner(out, pose, from, side, -1, color);
                corner(out, pose, from, side, 1, color);
                corner(out, pose, to, side, 1, color);
                corner(out, pose, to, side, -1, color);
            }
        }
        for (int p = 0; p < at.length; p++) {
            float size = THICK * (p > 0 && p % 4 == 0 ? 3.4f : 2);
            for (int i = 0; i < 4; i++) {
                int a = i == 0 || i == 3 ? -1 : 1;
                int b = i < 2 ? -1 : 1;
                Vector3f corner = new Vector3f(at[p]).add(right.x * a * size + up.x * b * size, right.y * a * size + up.y * b * size, right.z * a * size + up.z * b * size);
                out.addVertex(pose, corner.x, corner.y, corner.z).setColor(0xFF000000 | color).setUv(a, b).setUv2(DOT, 0);
            }
        }
    }

    private static void corner(VertexConsumer out, PoseStack.Pose pose, Vector3f at, Vector3f side, int sign, int color) {
        out.addVertex(pose, at.x + sign * side.x, at.y + sign * side.y, at.z + sign * side.z)
                .setColor(0xFF000000 | color).setUv(sign, 0).setUv2(LINE, 0);
    }
}
