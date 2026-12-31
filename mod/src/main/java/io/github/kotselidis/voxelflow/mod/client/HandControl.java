package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.kotselidis.voxelflow.VolcanoShape;
import io.github.kotselidis.voxelflow.hands.Gestures;
import io.github.kotselidis.voxelflow.hands.Hand;
import io.github.kotselidis.voxelflow.hands.HandWatch;
import io.github.kotselidis.voxelflow.mod.Shaping;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Lets players pull a volcano out of the ground with their hands, which a camera sees. The server decides whether it may rise. */
public final class HandControl implements ClientModInitializer {
    /** Hands that were seen longer ago than this are gone. */
    private static final double FORGET_SECONDS = 0.8;
    private static final double FOLLOW = 22;
    /** Let go below this, in blocks, and nothing happens. */
    private static final double TOO_LOW = 5;
    /** How wide it is for its height, until a second hand says otherwise. */
    private static final double SLOPE = 0.95;
    /** A hand that is larger than this share of the picture soon loses its fingers at the edges. */
    private static final double TOO_NEAR = 0.3;
    private static final int HINT_TICKS = 4;
    /** How long the outline takes to go once the ground rises. */
    private static final double FADE_SECONDS = 2.5;
    private static final double LOOK_STEP = 0.5;
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");

    /** What a hand has taken hold of, or let go a moment ago. */
    static final class Held {
        final int x;
        final int z;
        final int floor;
        private final Level level;
        private final long seed;
        private final float towards;
        private final Long2ObjectOpenHashMap<Shaping.Ground> land = new Long2ObjectOpenHashMap<>();
        /** Where on that line the hand was when it took hold. */
        private double from = Double.NaN;
        private double pulled;
        private int height = Shaping.LEAST_HEIGHT;
        private int radius;
        private VolcanoShape shape;
        private String blocked;
        private double left = 1;

        Held(Level level, int x, int z, long seed) {
            this.level = level;
            this.x = x;
            this.z = z;
            this.seed = seed;
            floor = ground(x, z).y();
            towards = (float) Shaping.downhill(x, z, 30, (toX, toZ) -> ground(toX, toZ).y());
            resize(1);
        }

        Shaping.Ground ground(int atX, int atZ) {
            return land.computeIfAbsent((long) atX << 32 | atZ & 0xFFFFFFFFL, key -> Shaping.ground(level, atX, atZ));
        }

        private void resize(double spread) {
            int newHeight = Shaping.height(pulled);
            int newRadius = Shaping.radius(newHeight * SLOPE * spread, newHeight);
            if (shape != null && newHeight == height && newRadius == radius) {
                return;
            }
            if (newRadius != radius) {
                blocked = look(Shaping.half(newRadius));
            }
            height = newHeight;
            radius = newRadius;
            shape = new VolcanoShape(radius, height, Shaping.crater(radius), towards, seed);
        }

        private String look(int half) {
            for (int dz = -half; dz <= half; dz++) {
                for (int dx = -half; dx <= half; dx++) {
                    String problem = ground(x + dx, z + dz).problem();
                    if (problem != null) {
                        return problem;
                    }
                }
            }
            return null;
        }

        /** What is in its way, or null. */
        String problem(Vec3 player) {
            return Math.hypot(x + 0.5 - player.x, z + 0.5 - player.z) < Shaping.half(radius) + Shaping.GAP ? "it would be too close to you" : blocked;
        }

        VolcanoShape shape() {
            return shape;
        }

        /** Below 1 while it is still flat on the ground. */
        double risen() {
            return Math.clamp(pulled / Shaping.LEAST_HEIGHT, 0, 1);
        }

        double left() {
            return left;
        }
    }

    private static final Queue<Gestures.Event> events = new ConcurrentLinkedQueue<>();
    private static volatile HandWatch.View view = HandWatch.View.NOTHING;
    private static volatile String hint = "";

    // Only touched by the render thread.
    private static HandWatch watch;
    private static boolean toldReady;
    private static double x = 0.5;
    private static double y = 0.5;
    private static float[][] drawn = new float[0][];
    private static Held held;
    private static Held letGo;
    private static Vec3 target;
    private static long before;

    @Override
    public void onInitializeClient() {
        KeyMapping key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.voxelflow.hands", InputConstants.KEY_H, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) {
                if (mc.player == null) {
                    continue;
                }
                if (watch != null) {
                    stop();
                    show(mc, "The camera is off");
                } else {
                    URI page = start();
                    if (page != null) {
                        Blaze3D.openUri(page);
                    } else {
                        show(mc, "The page for your camera could not be opened");
                    }
                }
            }
            tick(mc);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(HandControl::stop));
        LevelRenderEvents.COLLECT_SUBMITS.register(HandControl::submit);
    }

    /** Starts to watch, and returns the page that shows the camera to the game, or null when that is not possible. */
    public static URI start() {
        stop();
        try {
            watch = new HandWatch(HandControl::saw);
            return watch.address();
        } catch (IOException e) {
            LOGGER.error("Could not open a page for the camera", e);
            return null;
        }
    }

    /** Lets go of the camera and of everything else. */
    public static void stop() {
        if (watch != null) {
            watch.close();
            watch = null;
        }
        toldReady = false;
        view = HandWatch.View.NOTHING;
        events.clear();
        held = null;
        letGo = null;
        target = null;
        drawn = new float[0][];
    }

    /** Takes what a picture showed. The result says what the hands are doing. */
    public static String saw(HandWatch.View next) {
        if (next.state().event() != Gestures.Event.NONE) {
            events.add(next.state().event());
        }
        view = next;
        return next.hands().isEmpty() ? "Hold a hand up, about an arm away" : hint;
    }

    /** How long the latest picture took to look at. */
    public static double millis() {
        return watch == null ? 0 : watch.millis();
    }

    private static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        if (watch != null && !toldReady && watch.problem() != null) {
            show(mc, watch.problem());
            stop();
            return;
        }
        if (watch != null && !toldReady && watch.isReady()) {
            toldReady = true;
            show(mc, "Allow the camera in the browser, then come back and hold up a hand");
        }
        if (mc.level.getGameTime() % HINT_TICKS != 0 || isGone()) {
            return;
        }
        if (held != null) {
            String problem = held.problem(mc.player.position());
            hint = held.pulled < TOO_LOW ? "Lift your hand"
                    : problem != null ? "It cannot rise there: " + problem
                    : held.height + " high, " + 2 * held.radius + " wide. Let go to build it";
            show(mc, hint);
        } else if (view.hands().stream().anyMatch(h -> h.size() > TOO_NEAR * view.height())) {
            hint = "Move your hand back a little";
            show(mc, hint);
        } else if (target != null) {
            hint = "Pinch to take hold of the ground";
            show(mc, hint);
        } else {
            hint = view.state().aims() ? "Point at the ground" : "";
        }
    }

    private static boolean isGone() {
        return (System.nanoTime() - view.nanos()) / 1e9 > FORGET_SECONDS || view == HandWatch.View.NOTHING;
    }

    private static void show(Minecraft mc, String text) {
        mc.gui.hud.setOverlayMessage(Component.literal(text), false);
    }

    /** Once for every frame, so that everything moves as smoothly as the game does. */
    private static void submit(LevelSubmitContext context) {
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double seconds = Math.min(0.1, (now - before) / 1e9);
        before = now;
        if (letGo != null) {
            letGo.left -= seconds / FADE_SECONDS;
            letGo = letGo.left <= 0 ? null : letGo;
        }
        if (mc.level == null || mc.player == null) {
            return;
        }
        CameraRenderState camera = context.levelState().cameraRenderState;
        HandWatch.View seen = view;
        if (isGone()) {
            held = null;
            target = null;
            drawn = new float[0][];
            events.clear();
        } else {
            double share = 1 - Math.exp(-FOLLOW * seconds);
            boolean isNew = target == null && held == null;
            x += (seen.state().x() - x) * (isNew ? 1 : share);
            y += (seen.state().y() - y) * (isNew ? 1 : share);
            move(seen, (float) share);
            Vector3f way = way(camera, x, y);
            if (held == null) {
                target = seen.state().aims() ? look(mc.level, camera.pos, way) : null;
            }
            for (Gestures.Event event = events.poll(); event != null; event = events.poll()) {
                react(mc, event);
            }
            if (held != null) {
                pull(held, camera.pos, way, seen.state().spread());
            }
        }
        HandRenderer.submit(context, held != null ? held : letGo, held != null && held.pulled >= TOO_LOW && held.problem(mc.player.position()) != null,
                held == null && letGo == null ? target : null, seen, drawn);
    }

    private static void react(Minecraft mc, Gestures.Event event) {
        switch (event) {
            case GRABBED -> {
                if (target != null) {
                    held = new Held(mc.level, Mth.floor(target.x), Mth.floor(target.z), mc.level.getRandom().nextLong());
                    letGo = null;
                }
            }
            case RELEASED -> {
                if (held != null && held.pulled >= TOO_LOW) {
                    String problem = held.problem(mc.player.position());
                    if (problem != null) {
                        show(mc, "It cannot rise there: " + problem);
                    } else if (ClientPlayNetworking.canSend(Shaping.Raise.TYPE)) {
                        ClientPlayNetworking.send(new Shaping.Raise(held.x, held.z, held.radius, held.height, held.towards, held.seed));
                        letGo = held;
                    } else {
                        show(mc, "This server cannot create volcanoes");
                    }
                }
                held = null;
            }
            case LOST -> held = null;
            case FIST -> {
                if (ClientPlayNetworking.canSend(Shaping.Erupt.TYPE)) {
                    ClientPlayNetworking.send(new Shaping.Erupt());
                }
            }
            default -> {
            }
        }
    }

    /** The rim follows the hand: it goes as high as the hand seems to be above the place that it took hold of. */
    private static void pull(Held held, Vec3 eye, Vector3f way, double spread) {
        double dx = held.x + 0.5 - eye.x;
        double dz = held.z + 0.5 - eye.z;
        double away = Math.hypot(dx, dz);
        double ahead = (way.x * dx + way.z * dz) / away;
        if (ahead < 0.05) {
            return;
        }
        double at = eye.y + way.y * away / ahead;
        if (Double.isNaN(held.from)) {
            held.from = at;
        }
        held.pulled = Math.clamp(at - held.from, 0, Shaping.MOST_HEIGHT);
        held.resize(spread);
    }

    /** The direction of a place on the screen, from 0 to 1. Not of length 1: it is 1 long straight ahead. */
    static Vector3f way(CameraRenderState camera, double x, double y) {
        return camera.orientation.transform(new Vector3f((float) ((2 * x - 1) / camera.projectionMatrix.m00()),
                (float) ((1 - 2 * y) / Math.abs(camera.projectionMatrix.m11())), -1));
    }

    /** Where that direction meets the ground, through trees, or null. */
    private static Vec3 look(Level level, Vec3 eye, Vector3f way) {
        double length = way.length();
        double flat = Math.hypot(way.x, way.z) / length;
        for (double along = 1; along * flat < Shaping.FARTHEST && along < 2 * Shaping.FARTHEST; along += LOOK_STEP) {
            double px = eye.x + way.x / length * along;
            double py = eye.y + way.y / length * along;
            double pz = eye.z + way.z / length * along;
            if (py < level.getMinY()) {
                return null;
            }
            // Most of the way is through the air.
            if (py > level.getHeight(Heightmap.Types.WORLD_SURFACE, Mth.floor(px), Mth.floor(pz))) {
                continue;
            }
            Shaping.Ground ground = Shaping.ground(level, Mth.floor(px), Mth.floor(pz));
            if (py <= ground.y() + 1) {
                return new Vec3(px, ground.y() + 1, pz);
            }
        }
        return null;
    }

    /** Lets the hands that are drawn follow those that were seen. */
    private static void move(HandWatch.View seen, float share) {
        List<Hand> hands = seen.hands();
        if (drawn.length != hands.size()) {
            drawn = new float[hands.size()][];
        }
        for (int i = 0; i < drawn.length; i++) {
            float[] to = hands.get(i).points();
            if (drawn[i] == null || Math.hypot(drawn[i][0] - to[0], drawn[i][1] - to[1]) > seen.width() * 0.2) {
                drawn[i] = to.clone();
            }
            for (int j = 0; j < to.length; j++) {
                drawn[i][j] += (to[j] - drawn[i][j]) * share;
            }
        }
    }
}
