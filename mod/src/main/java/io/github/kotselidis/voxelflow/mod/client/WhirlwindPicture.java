package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import io.github.kotselidis.voxelflow.WhirlwindPainter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The texture with the whirlwind. TornadoVM paints it on a thread of its own, so that no frame ever waits for it;
 * until the next picture is there, the last one stays. All methods run on the render thread.
 */
final class WhirlwindPicture {
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("voxelflow", "whirlwind");
    private static final int WIDTH = 480;
    private static final int HEIGHT = 672;
    /** Sixty pictures a second are plenty. */
    private static final long PAUSE_NANOS = 16_000_000;
    private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("VoxelFlow whirlwind").factory());
    private final int[] pixels = new int[WIDTH * HEIGHT];
    // Only touched by the worker.
    private WhirlwindPainter painter;

    private CompletableFuture<Void> painting;
    private long started;
    private NativeImage image;
    private TextureResources texture;
    private boolean ready;
    /** Whether the picture being painted is no longer wanted. */
    private boolean stale;
    private boolean broken;

    /** Forgets the last picture, which may show another whirlwind. */
    void clear() {
        ready = false;
        if (painting != null) {
            stale = true;
        }
    }

    /**
     * Takes over the picture that is finished, if any, and has the next one started.
     *
     * @param eye relative to the foot of the whirlwind
     * @return whether there is a picture to show
     */
    boolean update(Vec3 eye, float seconds, float strength, float flash) {
        if (broken) {
            return false;
        }
        if (painting != null && painting.isDone()) {
            if (painting.isCompletedExceptionally()) {
                LOGGER.error("The whirlwind cannot be painted", painting.exceptionNow());
                broken = true;
                return false;
            }
            painting = null;
            if (!stale) {
                upload();
            }
            stale = false;
        }
        long now = System.nanoTime();
        if (painting == null && now - started >= PAUSE_NANOS) {
            started = now;
            painting = CompletableFuture.runAsync(() -> {
                if (painter == null) {
                    painter = new WhirlwindPainter(WIDTH, HEIGHT);
                }
                painter.paint((float) eye.x, (float) eye.y, (float) eye.z, seconds, strength, flash, pixels);
            }, worker);
        }
        return ready;
    }

    private void upload() {
        GpuDevice device = RenderSystem.getDevice();
        if (texture == null) {
            GpuTexture made = device.createTexture(() -> "VoxelFlow whirlwind", USAGE, GpuFormat.RGBA8_UNORM, WIDTH, HEIGHT, 1, 1);
            texture = new TextureResources(made, device.createTextureView(made),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            Minecraft.getInstance().getTextureManager().registerProvider(TEXTURE, new ExternalTextureProvider(texture));
            image = new NativeImage(WIDTH, HEIGHT, false);
        }
        image.getPixelBytes().order(ByteOrder.nativeOrder()).asIntBuffer().put(pixels);
        image.writeToGpuTexture(device.createCommandEncoder(), texture.texture());
        ready = true;
    }
}
