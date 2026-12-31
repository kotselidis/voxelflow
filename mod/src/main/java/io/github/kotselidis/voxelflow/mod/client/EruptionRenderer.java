package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.mod.Eruption;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Draws what comes out of a volcano: a column of ash, worked out by a shader, and glowing rocks on their way through the air. */
public final class EruptionRenderer implements ClientModInitializer {
    /** The same as in the shader, for a crater of {@link #USUAL} blocks. */
    private static final float HEIGHT = 120;
    private static final float HALF_WIDTH = 52;
    private static final float USUAL = 9;
    private static final int ROCKS = 420;
    private static final float PULL = 19;
    private static final int ASH_RANGE = 110;

    // Only touched by the render thread.
    private static Eruption eruption;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Eruption.TYPE, (next, context) -> eruption = next.ticks() > 0 ? next : null);
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> eruption = null));
        ClientTickEvents.END_CLIENT_TICK.register(EruptionRenderer::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(EruptionRenderer::submit);
    }

    /** Where the column of ash of a violent eruption starts, or null when there is none. */
    static Vec3 foot() {
        Eruption e = eruption;
        Minecraft mc = Minecraft.getInstance();
        return e == null || !e.violent() || mc.level == null || e.strength(mc.level.getGameTime()) < 0.1 ? null : new Vec3(e.x(), e.y() - 1, e.z());
    }

    /** How much bigger than usual it is. */
    static float unit() {
        return eruption.width() / USUAL;
    }

    /** The place that everybody looks at, or null when nothing erupts. */
    static Vec3 crater(float partial) {
        Minecraft mc = Minecraft.getInstance();
        Eruption e = eruption;
        return e == null || !e.violent() || mc.level == null || e.strength(mc.level.getGameTime() + (double) partial) < 0.2 ? null
                : new Vec3(e.x(), e.y() + e.width(), e.z());
    }

    private static void tick(Minecraft mc) {
        Eruption e = eruption;
        if (e == null || mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        long time = mc.level.getGameTime();
        if (time - e.from() > e.ticks()) {
            eruption = null;
            return;
        }
        double strength = e.strength(time);
        if (!e.violent() || strength < 0.3) {
            return;
        }
        RandomSource random = mc.level.getRandom();
        for (int i = 0; i < 2; i++) {
            mc.level.addAlwaysVisibleParticle(ParticleTypes.LAVA, true, e.x() + (random.nextDouble() - 0.5) * e.width(), e.y() - 1,
                    e.z() + (random.nextDouble() - 0.5) * e.width(), 0, 0, 0);
        }
        // Ash comes down all around.
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        double share = strength * (1 - Math.hypot(eye.x - e.x(), eye.z - e.z()) / ASH_RANGE);
        for (int i = 0; i < 14 * share; i++) {
            mc.level.addParticle(random.nextInt(3) == 0 ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH, eye.x + (random.nextDouble() - 0.5) * 24,
                    eye.y + random.nextDouble() * 9 - 1, eye.z + (random.nextDouble() - 0.5) * 24, 0, 0, 0);
        }
    }

    private static void submit(LevelSubmitContext context) {
        Eruption e = eruption;
        if (e == null) {
            return;
        }
        double time = context.levelState().gameTime + (double) context.levelState().worldPartialTicks;
        float strength = (float) e.strength(time);
        if (strength <= 0) {
            return;
        }
        Vec3 eye = context.levelState().cameraRenderState.pos;
        Vec3 base = new Vec3(e.x(), e.y() - 1, e.z()).subtract(eye);
        float unit = e.width() / USUAL;
        double away = Math.max(0.01, base.horizontalDistance());
        float rightX = (float) (-base.z / away) * HALF_WIDTH * unit;
        float rightZ = (float) (base.x / away) * HALF_WIDTH * unit;
        float flash = e.violent() ? WhirlwindRenderer.flash(time * 1.3) : 0;
        int color = (int) (255 * strength) << 24 | (int) (255 * flash) << 16 | e.width() * 15 << 8 | (e.violent() ? 255 : 0);
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.PLUME, (pose, out) -> {
            for (int i = 0; i < 4; i++) {
                int side = i == 0 || i == 3 ? -1 : 1;
                float up = i < 2 ? 0 : HEIGHT;
                out.addVertex(pose, (float) base.x + side * rightX, (float) base.y + up * unit, (float) base.z + side * rightZ)
                        .setColor(color).setUv(side * HALF_WIDTH, up).setUv2(0, 0);
            }
        });
        if (e.violent()) {
            float seconds = (float) ((time - e.from()) / 20);
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.DEBRIS,
                    (pose, out) -> rocks(base, seconds, unit, strength, pose, out));
        }
    }

    /** Every rock flies again and again, each time somewhere else. */
    private static void rocks(Vec3 base, float seconds, float unit, float strength, PoseStack.Pose pose, VertexConsumer out) {
        float scale = Mth.sqrt(unit);
        for (int i = 0; i < ROCKS; i++) {
            boolean isBomb = i % 3 == 0;
            float life = isBomb ? 5.5f : 2.6f;
            float shifted = seconds + random(i, 0, 1) * life;
            int flight = Mth.floor(shifted / life);
            float t = shifted - flight * life;
            // None has left before it all began, and fewer do as it gets weaker.
            if (seconds < t || random(i, flight, 2) > strength) {
                continue;
            }
            // They come in bursts.
            float burst = 0.55f + 0.45f * Mth.sin((seconds - t) * 1.7f);
            float angle = random(i, flight, 3) * Mth.TWO_PI;
            float aside = (isBomb ? 3 + 11 * random(i, flight, 4) : 4.5f * random(i, flight, 4)) * scale;
            float up = (isBomb ? 20 + 17 * random(i, flight, 5) : 11 + 14 * random(i, flight, 5) * burst) * scale;
            float vx = Mth.cos(angle) * aside;
            float vz = Mth.sin(angle) * aside;
            float vy = up - PULL * t;
            Vector3f at = new Vector3f((float) base.x + vx * t, (float) base.y + up * t - PULL * t * t / 2, (float) base.z + vz * t);
            // Stretched along the way it goes, and always seen from the broad side.
            Vector3f along = new Vector3f(vx, vy, vz).mul(0.022f);
            float size = (isBomb ? 0.22f + 0.3f * random(i, flight, 6) : 0.12f + 0.16f * random(i, flight, 6)) * Math.max(0.7f, unit);
            Vector3f broad = new Vector3f(at).cross(along);
            if (broad.lengthSquared() < 1e-6f) {
                continue;
            }
            broad.normalize(size);
            along.add(new Vector3f(along).normalize(size));
            float cold = Math.min(1, t / life * 1.15f);
            int color = 0xFF000000 | (int) (255 - 95 * cold * cold) << 16 | (int) (205 * (1 - cold) * (1 - cold) + 22) << 8 | (int) (70 * (1 - cold) * (1 - cold) * (1 - cold));
            corner(out, pose, at, along, broad, -1, -1, color);
            corner(out, pose, at, along, broad, 1, -1, color);
            corner(out, pose, at, along, broad, 1, 1, color);
            corner(out, pose, at, along, broad, -1, 1, color);
        }
    }

    private static void corner(VertexConsumer out, PoseStack.Pose pose, Vector3f at, Vector3f along, Vector3f broad, int a, int b, int color) {
        out.addVertex(pose, at.x + a * along.x + b * broad.x, at.y + a * along.y + b * broad.y, at.z + a * along.z + b * broad.z)
                .setColor(color).setLight(LightCoordsUtil.FULL_BRIGHT);
    }

    /** From 0 to 1, always the same for the same numbers. */
    private static float random(int rock, int flight, int what) {
        int h = rock * 0x9E3779B1 + flight * 0x85EBCA77 + what * 0xC2B2AE3D;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        h = (h ^ h >>> 12) * 0x297A2D39;
        return ((h ^ h >>> 15) >>> 8) / (float) (1 << 24);
    }
}
