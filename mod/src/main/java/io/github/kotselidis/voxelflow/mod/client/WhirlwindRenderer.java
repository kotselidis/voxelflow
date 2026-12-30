package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.WhirlwindPainter;
import io.github.kotselidis.voxelflow.mod.Settings;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws a whirlwind on one upright rectangle that always faces the camera. A shader finds the dust inside, or
 * TornadoVM does if the player has asked for that.
 */
public final class WhirlwindRenderer implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final float HEIGHT = WhirlwindPainter.HEIGHT;
    private static final float HALF_WIDTH = WhirlwindPainter.HALF_WIDTH;

    // Only touched by the render thread.
    /** Null when the shader does the work. */
    private WhirlwindPicture picture;
    /** The same. */
    private DebrisCloud debris;
    private Whirlwind whirlwind;
    private double ground = Double.NaN;
    private double lastGround;

    @Override
    public void onInitializeClient() {
        if ("tornadovm".equalsIgnoreCase(Settings.get("graphics"))) {
            if (GpuRuntime.isAvailable()) {
                picture = new WhirlwindPicture();
                debris = new DebrisCloud();
            } else {
                LOGGER.warn("graphics=tornadovm needs TornadoVM, so a shader draws the whirlwind");
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(Whirlwind.TYPE, (next, context) -> {
            whirlwind = next.ticks() > 0 ? next : null;
            ground = Double.NaN;
            if (picture != null) {
                picture.clear();
                debris.follow(whirlwind);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> {
            whirlwind = null;
            if (debris != null) {
                debris.follow(null);
            }
        }));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(this::submit);
    }

    /** Follows the land, but without jumping up and down every step. */
    private void tick(Minecraft mc) {
        if (whirlwind == null || mc.level == null) {
            return;
        }
        long time = mc.level.getGameTime();
        if (time > whirlwind.from() + whirlwind.ticks()) {
            whirlwind = null;
            if (debris != null) {
                debris.follow(null);
            }
            return;
        }
        Vec3 at = whirlwind.place(time);
        double y = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(at.x), Mth.floor(at.z));
        lastGround = Double.isNaN(ground) ? y : ground;
        ground = Double.isNaN(ground) ? y : Mth.lerp(0.08, ground, y);
        if (debris != null) {
            debris.tick(mc.level);
        }
    }

    private void submit(LevelSubmitContext context) {
        if (whirlwind == null || Double.isNaN(ground)) {
            return;
        }
        float partial = context.levelState().worldPartialTicks;
        double time = context.levelState().gameTime + partial;
        if (debris != null) {
            debris.submit(context, Mth.lerp(partial, lastGround, ground));
        }
        float strength = (float) whirlwind.strength(time);
        if (strength <= 0) {
            return;
        }
        Vec3 eye = context.levelState().cameraRenderState.pos;
        Vec3 base = whirlwind.place(time).add(0, Mth.lerp(partial, lastGround, ground) - 2, 0).subtract(eye);
        // Wrapped, since the kernel's numbers lose their precision after a long time.
        if (picture != null && !picture.update(base.reverse(), (float) (time % 24000 / 20), strength)) {
            return;
        }
        double away = Math.max(0.01, base.horizontalDistance());
        // To the right of the way there, as seen from above; both the shader and the kernel rely on this.
        float rightX = (float) (-base.z / away) * HALF_WIDTH;
        float rightZ = (float) (base.x / away) * HALF_WIDTH;
        RenderType type = picture != null ? Shapes.PICTURE : Shapes.WHIRLWIND;
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), type, (pose, out) -> {
            float x = (float) base.x;
            float y = (float) base.y;
            float z = (float) base.z;
            corner(out, pose, x - rightX, y, z - rightZ, 0, 0, strength);
            corner(out, pose, x + rightX, y, z + rightZ, 1, 0, strength);
            corner(out, pose, x + rightX, y + HEIGHT, z + rightZ, 1, 1, strength);
            corner(out, pose, x - rightX, y + HEIGHT, z - rightZ, 0, 1, strength);
        });
    }

    private void corner(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int u, int v, float strength) {
        VertexConsumer vertex = out.addVertex(pose, x, y, z);
        if (picture != null) {
            vertex.setColor(0xFFFFFFFF).setUv(u, v).setLight(LightCoordsUtil.FULL_BRIGHT);
        } else {
            // The shader wants to know the place on the rectangle in blocks.
            vertex.setColor(255, 255, 255, (int) (255 * strength)).setUv((2 * u - 1) * HALF_WIDTH, v * HEIGHT).setUv2(0, 0);
        }
    }
}
