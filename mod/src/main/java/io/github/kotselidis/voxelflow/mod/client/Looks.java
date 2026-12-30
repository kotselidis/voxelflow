package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.kotselidis.voxelflow.mod.Settings;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** A cinematic look for the whole picture: sun rays, glow, mist in the valleys and the shadows of clouds. */
public final class Looks implements ClientModInitializer {
    public static final Identifier CINEMATIC = Identifier.fromNamespaceAndPath("voxelflow", "cinematic");
    /** The uniform block that tells the shaders about the camera and the sky. */
    private static final String VIEW = "View";
    private static final int VIEW_SIZE = 4 * 16 + 4 * 16;
    private static final int SAMPLES = 9;
    private static final int SPACING = 20;

    private static volatile boolean on;
    // Only touched by the render thread.
    private static MappableRingBuffer view;
    private static double valley = Double.NaN;

    public static boolean isOn() {
        return on;
    }

    public static void set(boolean on) {
        Looks.on = on;
    }

    @Override
    public void onInitializeClient() {
        on = "cinematic".equals(Settings.get("look"));
        KeyMapping key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.voxelflow.look", InputConstants.KEY_K, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) {
                on = !on;
                if (mc.player != null) {
                    mc.player.sendOverlayMessage(Component.literal(on ? "Cinematic look on" : "Cinematic look off"));
                }
            }
            if (mc.level == null || mc.getCameraEntity() == null) {
                valley = Double.NaN;
            } else if (on) {
                double low = low(mc.level, mc.getCameraEntity().getX(), mc.getCameraEntity().getZ());
                valley = Double.isNaN(valley) || Math.abs(low - valley) > 40 ? low : Mth.lerp(0.03, valley, low);
            }
        });
    }

    /** How high the low land around here is. Mist gathers there. */
    private static double low(Level level, double x, double z) {
        int[] heights = new int[SAMPLES * SAMPLES];
        for (int i = 0; i < heights.length; i++) {
            heights[i] = level.getHeight(Heightmap.Types.WORLD_SURFACE,
                    Mth.floor(x) + (i % SAMPLES - SAMPLES / 2) * SPACING, Mth.floor(z) + (i / SAMPLES - SAMPLES / 2) * SPACING);
        }
        Arrays.sort(heights);
        return heights[heights.length / 5];
    }

    /** Called just before the effect is drawn. {@code uniforms} are those of each of its passes. */
    public static void prepare(List<Map<String, GpuBuffer>> uniforms) {
        if (view == null || view.currentBuffer().isClosed()) {
            // Reloading the resources closes the effect and all its buffers.
            view = new MappableRingBuffer(() -> "VoxelFlow view", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, VIEW_SIZE);
        } else {
            view.rotate();
        }
        GpuBuffer buffer = view.currentBuffer();
        try (GpuBufferSlice.MappedView mapped = buffer.map(false, true)) {
            write(Std140Builder.intoBuffer(mapped.data()));
        }
        for (Map<String, GpuBuffer> pass : uniforms) {
            pass.computeIfPresent(VIEW, (name, old) -> buffer);
        }
    }

    private static void write(Std140Builder out) {
        LevelRenderState level = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState;
        CameraRenderState camera = level.cameraRenderState;
        Matrix4f project = new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix);
        Matrix4f unproject = new Matrix4f(project).invert();
        if (!RenderSystem.getDevice().getDeviceInfo().isZZeroToOne()) {
            unproject.translate(0, 0, -1).scale(1, 1, 2);
        }
        float angle = level.skyRenderState.sunAngle;
        float sunX = -Mth.sin(angle);
        float sunY = Mth.cos(angle);
        float rain = 1 - level.skyRenderState.rainBrightness;
        Vector4f onScreen = project.transform(new Vector4f(sunX, sunY, 0, 0));
        float day = Math.clamp((sunY + 0.12f) / 0.24f, 0f, 1f);
        float ahead = onScreen.w > 0 ? 1 : 0;
        float w = onScreen.w == 0 ? 1 : onScreen.w;
        float time = (level.gameTime % 72000 + level.worldPartialTicks) / 20;
        out.putMat4f(unproject);
        out.putVec4(onScreen.x / w * 0.5f + 0.5f, onScreen.y / w * 0.5f + 0.5f, ahead * day * (1 - rain), day);
        out.putVec4(sunX, sunY, 0, time);
        // Wrapped, since a shader's numbers lose their precision far away from the origin.
        out.putVec4((float) Mth.positiveModulo(camera.pos.x, 8192), (float) camera.pos.y,
                (float) Mth.positiveModulo(camera.pos.z, 8192), rain);
        out.putVec4((float) (Double.isNaN(valley) ? camera.pos.y - 200 : valley), 0, 0, 0);
    }
}
