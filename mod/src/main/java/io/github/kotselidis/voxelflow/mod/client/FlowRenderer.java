package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.mod.FlowView.Picture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Draws a flow field as light that runs over the ground, down every step, to where the crowd is going. */
public final class FlowRenderer implements ClientModInitializer {
    /** Farther away than this it would cost more than it shows. */
    private static final double RANGE = 76;
    /** How fast the light spreads out from a new goal, in blocks per second. */
    private static final double SPREAD = 34;
    private static final float ABOVE = 0.03f;

    // Only touched by the render thread.
    private Picture picture;
    private float[] corners;
    private long since;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Picture.TYPE, (next, context) -> take(next));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> picture = null));
        LevelRenderEvents.COLLECT_SUBMITS.register(this::submit);
    }

    private void take(Picture next) {
        if (next.width() == 0) {
            picture = null;
            return;
        }
        if (picture == null || picture.goalX() != next.goalX() || picture.goalZ() != next.goalZ()) {
            since = System.nanoTime();
        }
        picture = next;
        corners = corners(next);
    }

    /** The distance at every corner between columns, so that the light runs smoothly from one to the next. */
    private static float[] corners(Picture p) {
        int width = p.width() + 1;
        float[] all = new float[width * (p.depth() + 1)];
        for (int z = 0; z <= p.depth(); z++) {
            for (int x = 0; x <= p.width(); x++) {
                float sum = 0;
                int n = 0;
                for (int i = 0; i < 4; i++) {
                    int cx = x - i % 2;
                    int cz = z - i / 2;
                    if (cx >= 0 && cz >= 0 && cx < p.width() && cz < p.depth() && p.distance()[cz * p.width() + cx] >= 0) {
                        sum += p.distance()[cz * p.width() + cx];
                        n++;
                    }
                }
                all[z * width + x] = n == 0 ? 0 : sum / n;
            }
        }
        return all;
    }

    private void submit(LevelSubmitContext context) {
        Picture p = picture;
        if (p == null) {
            return;
        }
        float[] at = corners;
        int spread = (int) Math.min(Short.MAX_VALUE, (System.nanoTime() - since) / 1e9 * SPREAD * 10);
        CameraRenderState camera = context.levelState().cameraRenderState;
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.FLOW,
                (pose, out) -> draw(p, at, spread, camera, pose, out));
    }

    private static void draw(Picture p, float[] at, int spread, CameraRenderState camera, PoseStack.Pose pose, VertexConsumer out) {
        Vec3 eye = camera.pos;
        Vector3f ahead = camera.orientation.transform(new Vector3f(0, 0, -1));
        int fromX = (int) Math.max(0, eye.x - RANGE - p.originX());
        int toX = (int) Math.min(p.width(), eye.x + RANGE - p.originX());
        int fromZ = (int) Math.max(0, eye.z - RANGE - p.originZ());
        int toZ = (int) Math.min(p.depth(), eye.z + RANGE - p.originZ());
        for (int z = fromZ; z < toZ; z++) {
            for (int x = fromX; x < toX; x++) {
                int i = z * p.width() + x;
                if (p.distance()[i] < 0 || p.distance()[i] > spread + 14) {
                    continue;
                }
                float px = (float) (p.originX() + x - eye.x);
                float py = (float) (p.floor()[i] - eye.y) + ABOVE;
                float pz = (float) (p.originZ() + z - eye.z);
                float away = (float) Math.sqrt(px * px + py * py + pz * pz);
                if (away > RANGE || px * ahead.x + py * ahead.y + pz * ahead.z < -3) {
                    continue;
                }
                int alpha = (int) (255 * Math.clamp((RANGE - away) / 20, 0, 1));
                int dx = p.stepX(i);
                int dz = p.stepZ(i);
                int danger = (int) (255 * p.danger(i));
                int corner = z * (p.width() + 1) + x;
                float nw = at[corner];
                float ne = at[corner + 1];
                float sw = at[corner + p.width() + 1];
                float se = at[corner + p.width() + 2];
                vertex(out, pose, px, py, pz, -0.5f, -0.5f, dx, dz, nw, spread, alpha, danger);
                vertex(out, pose, px, py, pz + 1, -0.5f, 0.5f, dx, dz, sw, spread, alpha, danger);
                vertex(out, pose, px + 1, py, pz + 1, 0.5f, 0.5f, dx, dz, se, spread, alpha, danger);
                vertex(out, pose, px + 1, py, pz, 0.5f, -0.5f, dx, dz, ne, spread, alpha, danger);
                // The sides of steps that lead down from here.
                side(p, x, z, 0, -1, px + 1, pz - ABOVE, px, pz - ABOVE, py, ne, nw, spread, alpha, danger, out, pose);
                side(p, x, z, 0, 1, px, pz + 1 + ABOVE, px + 1, pz + 1 + ABOVE, py, sw, se, spread, alpha, danger, out, pose);
                side(p, x, z, -1, 0, px - ABOVE, pz, px - ABOVE, pz + 1, py, nw, sw, spread, alpha, danger, out, pose);
                side(p, x, z, 1, 0, px + 1 + ABOVE, pz + 1, px + 1 + ABOVE, pz, py, se, ne, spread, alpha, danger, out, pose);
            }
        }
    }

    private static void side(Picture p, int x, int z, int dx, int dz, float x0, float z0, float x1, float z1, float y,
                             float from, float to, int spread, int alpha, int danger, VertexConsumer out, PoseStack.Pose pose) {
        int nx = x + dx;
        int nz = z + dz;
        if (nx < 0 || nz < 0 || nx >= p.width() || nz >= p.depth()) {
            return;
        }
        int here = z * p.width() + x;
        int there = nz * p.width() + nx;
        int drop = p.floor()[here] - p.floor()[there];
        if (p.distance()[there] < 0 || drop < 1 || drop > 3) {
            return;
        }
        // Light runs down when that is the way to go, and up otherwise.
        int way = p.distance()[there] < p.distance()[here] ? 1 : -1;
        float low = y - drop;
        vertex(out, pose, x0, y, z0, -0.5f, -0.5f * way, 0, 1, from, spread, alpha, danger);
        vertex(out, pose, x0, low, z0, -0.5f, (drop - 0.5f) * way, 0, 1, from, spread, alpha, danger);
        vertex(out, pose, x1, low, z1, 0.5f, (drop - 0.5f) * way, 0, 1, to, spread, alpha, danger);
        vertex(out, pose, x1, y, z1, 0.5f, -0.5f * way, 0, 1, to, spread, alpha, danger);
    }

    /** {@code u} and {@code v} are turned so that v grows along the direction. */
    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, float u, float v,
                               int dx, int dz, float distance, int spread, int alpha, int danger) {
        float scale = dx != 0 && dz != 0 ? 0.70710678f : 1;
        out.addVertex(pose, x, y, z).setColor(danger, dx == 0 && dz == 0 ? 0 : 255, 255, alpha)
                .setUv((u * dz - v * dx) * scale, (u * dx + v * dz) * scale).setUv2((int) distance, spread);
    }
}
