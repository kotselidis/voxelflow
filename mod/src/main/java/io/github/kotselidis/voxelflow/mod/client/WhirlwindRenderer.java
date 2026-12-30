package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.Lightning;
import io.github.kotselidis.voxelflow.WhirlwindPainter;
import io.github.kotselidis.voxelflow.mod.Flying;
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
    private static final float CLOUD_BASE = 68;
    private static final float CLOUD_WIDTH = 118;
    private static final float HALF_WIDTH = WhirlwindPainter.HALF_WIDTH;

    // Only touched by the render thread.
    private static WhirlwindRenderer instance;
    /** Null when the shader does the work. */
    private WhirlwindPicture picture;
    /** The same. */
    private DebrisCloud debris;
    private Whirlwind whirlwind;
    private WhirlwindPlace place;
    /** Null unless this player steers. */
    private Flight flight;
    private double ground = Double.NaN;
    private double lastGround;

    @Override
    public void onInitializeClient() {
        instance = this;
        if ("tornadovm".equalsIgnoreCase(Settings.get("graphics"))) {
            if (GpuRuntime.isAvailable()) {
                picture = new WhirlwindPicture();
                debris = new DebrisCloud();
            } else {
                LOGGER.warn("graphics=tornadovm needs TornadoVM, so a shader draws the whirlwind");
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(Whirlwind.TYPE, (next, context) -> {
            clear(context.client());
            if (next.ticks() > 0) {
                whirlwind = next;
                place = new WhirlwindPlace(next);
                if (debris != null) {
                    debris.follow(next, place);
                }
                if (next.isSteered() && next.pilot() == context.player().getId()) {
                    flight = new Flight(context.client(), next, place);
                }
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(Flying.Place.TYPE, (next, context) -> {
            if (place != null) {
                place.tell(next.x(), next.z());
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> clear(mc)));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        LevelRenderEvents.COLLECT_SUBMITS.register(this::submit);
    }

    /** The steered whirlwind that is there, if this player steers it. */
    static Whirlwind steered() {
        return instance.flight == null ? null : instance.whirlwind;
    }

    /** Where the whirlwind touches the ground {@code partial} of a tick after the last one, or null when there is none. */
    static Vec3 foot(float partial) {
        WhirlwindRenderer r = instance;
        Minecraft mc = Minecraft.getInstance();
        if (r.whirlwind == null || Double.isNaN(r.ground) || mc.level == null) {
            return null;
        }
        return r.place.at(mc.level.getGameTime() + (double) partial).add(0, Mth.lerp(partial, r.lastGround, r.ground), 0);
    }

    /** 0 when there is none, 1 at full strength. */
    static float strength(float partial) {
        Minecraft mc = Minecraft.getInstance();
        return instance.whirlwind == null || mc.level == null ? 0 : (float) instance.whirlwind.strength(mc.level.getGameTime() + (double) partial);
    }

    /** How bright the lightning is, unless the player does not want any. */
    static float flash(double time) {
        return Minecraft.getInstance().options.hideLightningFlash().get() ? 0 : Lightning.flash(time % 24000 / 20);
    }

    private void clear(Minecraft mc) {
        whirlwind = null;
        place = null;
        ground = Double.NaN;
        if (flight != null) {
            flight.end(mc);
            flight = null;
        }
        if (picture != null) {
            picture.clear();
            debris.follow(null, null);
        }
    }

    /** Follows the land, but without jumping up and down every step. */
    private void tick(Minecraft mc) {
        if (whirlwind == null || mc.level == null || mc.player == null || mc.isPaused()) {
            return;
        }
        long time = mc.level.getGameTime();
        if (time > whirlwind.from() + whirlwind.ticks()) {
            clear(mc);
            return;
        }
        if (flight != null) {
            flight.tick(mc);
        } else if (whirlwind.isSteered()) {
            place.follow(time);
        }
        Vec3 at = place.at(time + 1.0);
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
        Vec3 base = place.at(time).add(0, Mth.lerp(partial, lastGround, ground) - 2, 0).subtract(eye);
        float flash = flash(time);
        cloud(context, base, strength, flash);
        // Wrapped, since the kernel's numbers lose their precision after a long time.
        if (picture != null && !picture.update(base.reverse(), (float) (time % 24000 / 20), strength, flash)) {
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
            corner(out, pose, x - rightX, y, z - rightZ, 0, 0, strength, flash);
            corner(out, pose, x + rightX, y, z + rightZ, 1, 0, strength, flash);
            corner(out, pose, x + rightX, y + HEIGHT, z + rightZ, 1, 1, strength, flash);
            corner(out, pose, x - rightX, y + HEIGHT, z - rightZ, 0, 1, strength, flash);
        });
    }

    /** The cloud that it hangs from, by its underside. It cannot be seen from above. */
    private static void cloud(LevelSubmitContext context, Vec3 base, float strength, float flash) {
        float y = (float) base.y + CLOUD_BASE;
        if (y <= 1) {
            return;
        }
        int color = (int) (255 * strength) << 24 | (int) (255 * flash) << 16 | 0xFFFF;
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.STORM, (pose, out) -> {
            for (int i = 0; i < 4; i++) {
                float x = (i == 0 || i == 3 ? -1 : 1) * CLOUD_WIDTH;
                float z = (i < 2 ? -1 : 1) * CLOUD_WIDTH;
                out.addVertex(pose, (float) base.x + x, y, (float) base.z + z).setColor(color).setUv(x, z).setUv2(0, 0);
            }
        });
    }

    private void corner(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int u, int v, float strength, float flash) {
        VertexConsumer vertex = out.addVertex(pose, x, y, z);
        if (picture != null) {
            vertex.setColor(0xFFFFFFFF).setUv(u, v).setLight(LightCoordsUtil.FULL_BRIGHT);
        } else {
            // The shader wants to know the place on the rectangle in blocks.
            vertex.setColor((int) (255 * flash), 255, 255, (int) (255 * strength)).setUv((2 * u - 1) * HALF_WIDTH, v * HEIGHT).setUv2(0, 0);
        }
    }
}
