package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.kotselidis.voxelflow.Debris;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Leaves, hay and bits of whatever else lies under a whirlwind, in the colours of the blocks there. The blocks
 * themselves stay where they are. TornadoVM moves the pieces on a thread of its own; between two steps they fly
 * straight on. All methods run on the render thread.
 */
final class DebrisCloud {
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final int COUNT = 32 * 1024;
    /** Wide enough for the circle that a whirlwind goes round. */
    private static final int SIDE = 192;
    private static final int ROWS_PER_TICK = 4;
    private static final double RANGE = 140;
    /** In seconds; anything longer would tear the cloud apart. */
    private static final double LONGEST_STEP = 0.05;

    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("VoxelFlow debris").factory());
    // Only touched by the worker.
    private Debris debris;

    private final float[] heights = new float[SIDE * SIDE];
    private final int[] colors = new int[SIDE * SIDE];
    private int row;
    private Whirlwind whirlwind;
    private WhirlwindPlace place;
    private boolean fresh;
    private Debris.State shown = new Debris.State(COUNT);
    private Debris.State next = new Debris.State(COUNT);
    private boolean ready;
    private CompletableFuture<Void> moving;
    /** Game times in seconds. */
    private double shownAt;
    private double nextAt = Double.NaN;
    private boolean broken;

    /** Starts over with this whirlwind, or without any if it is null. */
    void follow(Whirlwind whirlwind, WhirlwindPlace place) {
        this.whirlwind = whirlwind;
        this.place = place;
        fresh = whirlwind != null;
        ready = false;
        nextAt = Double.NaN;
    }

    /** Looks at the land, a bit at a time. */
    void tick(Level level) {
        if (whirlwind == null || broken) {
            return;
        }
        int rows = fresh ? SIDE : ROWS_PER_TICK;
        for (int i = 0; i < rows; i++) {
            look(level, row);
            row = (row + 1) % SIDE;
        }
        fresh = false;
    }

    private void look(Level level, int z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int fromX = Mth.floor(whirlwind.x()) - SIDE / 2;
        int fromZ = Mth.floor(whirlwind.z()) - SIDE / 2;
        for (int x = 0; x < SIDE; x++) {
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, fromX + x, fromZ + z);
            at.set(fromX + x, y - 1, fromZ + z);
            MapColor color = level.getBlockState(at).getMapColor(level, at);
            heights[z * SIDE + x] = y;
            colors[z * SIDE + x] = color == MapColor.NONE ? 0 : 0xFF000000 | color.col;
        }
    }

    /** @param ground how high the foot of the whirlwind is */
    void submit(LevelSubmitContext context, double ground) {
        if (whirlwind == null || fresh || broken) {
            return;
        }
        double time = context.levelState().gameTime + context.levelState().worldPartialTicks;
        advance(time, ground);
        if (!ready) {
            return;
        }
        Debris.State state = shown;
        float since = (float) Math.clamp(time / 20 - shownAt, 0, LONGEST_STEP);
        CameraRenderState camera = context.levelState().cameraRenderState;
        double x = Mth.floor(whirlwind.x());
        double z = Mth.floor(whirlwind.z());
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(), Shapes.DEBRIS,
                (pose, out) -> draw(state, since, camera, x, z, pose, out));
    }

    private void advance(double time, double ground) {
        if (moving != null) {
            if (!moving.isDone()) {
                return;
            }
            if (moving.isCompletedExceptionally()) {
                LOGGER.error("The debris cannot be moved", moving.exceptionNow());
                broken = true;
                return;
            }
            moving = null;
            // A new whirlwind may have come up since.
            if (!Double.isNaN(nextAt)) {
                Debris.State done = next;
                next = shown;
                shown = done;
                shownAt = nextAt;
                ready = true;
            }
        }
        double now = time / 20;
        double step = Double.isNaN(nextAt) ? 0 : Math.min(now - nextAt, LONGEST_STEP);
        if (step < 0 || step == 0 && ready) {
            // The game is paused.
            return;
        }
        nextAt = now;
        Vec3 foot = place.at(time);
        Vec3 speed = place.speed(time);
        float x = (float) (foot.x - Mth.floor(whirlwind.x()));
        float z = (float) (foot.z - Mth.floor(whirlwind.z()));
        float strength = (float) whirlwind.strength(time);
        // The same clock as the picture of the whirlwind goes by.
        float seconds = (float) (time % 24000 / 20);
        // The land may change while the worker is busy.
        float[] land = heights.clone();
        int[] cover = colors.clone();
        Debris.State to = next;
        moving = CompletableFuture.runAsync(() -> {
            if (debris == null) {
                debris = new Debris(COUNT, SIDE);
            }
            debris.setLand(land, cover);
            debris.step((float) step, seconds, x, (float) ground, z, (float) speed.x, (float) speed.z, strength, to);
        }, worker);
    }

    private static void draw(Debris.State state, float since, CameraRenderState camera, double originX, double originZ,
                             PoseStack.Pose pose, VertexConsumer out) {
        Vec3 eye = camera.pos;
        Vector3f right = camera.orientation.transform(new Vector3f(1, 0, 0));
        Vector3f up = camera.orientation.transform(new Vector3f(0, 1, 0));
        Vector3f ahead = camera.orientation.transform(new Vector3f(0, 0, -1));
        float offsetX = (float) (originX - eye.x);
        float offsetZ = (float) (originZ - eye.z);
        float[] places = state.places();
        float[] speeds = state.speeds();
        for (int i = 0; i < COUNT; i++) {
            float left = places[4 * i + 3];
            if (left <= 0) {
                continue;
            }
            float x = places[4 * i] + speeds[4 * i] * since + offsetX;
            float y = (float) (places[4 * i + 1] + speeds[4 * i + 1] * since - eye.y);
            float z = places[4 * i + 2] + speeds[4 * i + 2] * since + offsetZ;
            float deep = x * ahead.x + y * ahead.y + z * ahead.z;
            if (deep < 0.3f || x * x + y * y + z * z > RANGE * RANGE) {
                continue;
            }
            // It shrinks away at the end, and tumbles.
            float size = speeds[4 * i + 3] * Math.min(1, left * 2);
            float angle = i * 2.4f + (left - since) * (2 + i % 5);
            float cos = Mth.cos(angle) * size;
            float sin = Mth.sin(angle) * size;
            float ax = right.x * cos + up.x * sin;
            float ay = right.y * cos + up.y * sin;
            float az = right.z * cos + up.z * sin;
            float bx = up.x * cos - right.x * sin;
            float by = up.y * cos - right.y * sin;
            float bz = up.z * cos - right.z * sin;
            int color = shade(state.colors()[i], 150 + i * 37 % 90);
            vertex(out, pose, x - ax - bx, y - ay - by, z - az - bz, color);
            vertex(out, pose, x + ax - bx, y + ay - by, z + az - bz, color);
            vertex(out, pose, x + ax + bx, y + ay + by, z + az + bz, color);
            vertex(out, pose, x - ax + bx, y - ay + by, z - az + bz, color);
        }
    }

    private static int shade(int color, int share) {
        return 0xFF000000 | (color >> 16 & 255) * share / 255 << 16 | (color >> 8 & 255) * share / 255 << 8 | (color & 255) * share / 255;
    }

    private static void vertex(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z, int color) {
        out.addVertex(pose, x, y, z).setColor(color).setLight(LightCoordsUtil.FULL_SKY);
    }
}
