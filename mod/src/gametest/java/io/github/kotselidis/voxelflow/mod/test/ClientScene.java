package io.github.kotselidis.voxelflow.mod.test;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Something played in a real client that logs what it measures, then quits. */
abstract class ClientScene implements ClientModInitializer {
    static final Logger LOGGER = LoggerFactory.getLogger("voxelflow-demo");
    private static final int GIVE_UP_SECONDS = 900;

    final Minecraft mc = Minecraft.getInstance();
    private final String name;
    private final long[] frames = new long[1 << 20];
    volatile int frameCount;
    private volatile Thread script;
    private volatile boolean finished;

    /** @param name runs only when {@code -Dvoxelflow.scene} is this */
    ClientScene(String name) {
        this.name = name;
    }

    abstract void play();

    int giveUpSeconds() {
        return GIVE_UP_SECONDS;
    }

    @Override
    public void onInitializeClient() {
        if (!name.equals(System.getProperty("voxelflow.scene"))) {
            return;
        }
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            if (frameCount < frames.length) {
                frames[frameCount++] = System.nanoTime();
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (script == null && client.gui.overlay() == null && client.gui.screen() != null) {
                script = Thread.ofPlatform().daemon().name("demo").start(this::run);
            }
            // A stray key press must not stop the clock.
            if (client.gui.screen() instanceof PauseScreen) {
                client.gui.setScreen(null);
                LOGGER.warn("Closed the pause menu");
            }
        });
        Thread.ofPlatform().daemon().start(() -> {
            sleep(giveUpSeconds());
            if (!finished) {
                LOGGER.error("Gave up after {} seconds", giveUpSeconds());
                mc.execute(mc::stop);
            }
        });
    }

    private void run() {
        try {
            play();
        } catch (Throwable e) {
            LOGGER.error("Demo failed", e);
        } finally {
            finished = true;
            mc.execute(mc::stop);
        }
    }

    void openWorld(Difficulty difficulty, int chunks) {
        openWorld(difficulty, chunks, WorldPresets.FLAT, 1);
    }

    void openWorld(Difficulty difficulty, int chunks, ResourceKey<WorldPreset> preset, long seed) {
        mc.execute(() -> {
            mc.options.pauseOnLostFocus = false;
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            // Otherwise the game drops to 30 fps when nobody touches the mouse.
            mc.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
            mc.options.renderDistance().set(chunks);
            mc.options.simulationDistance().set(chunks);
            LevelSettings settings = new LevelSettings("Demo", GameType.CREATIVE,
                    new LevelSettings.DifficultySettings(difficulty, false, false), true,
                    WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("demo-" + System.currentTimeMillis(), settings,
                    new WorldOptions(seed, false, false),
                    registries -> registries.lookupOrThrow(Registries.WORLD_PRESET)
                            .getOrThrow(preset).value().createWorldDimensions(), mc.gui.screen());
        });
        while (mc.player == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null) {
            sleep(0.2);
        }
        sleep(8);
    }

    void command(String command) {
        mc.execute(() -> mc.player.connection.sendCommand(command));
    }

    void move(double x, double y, double z, float yaw, float pitch) {
        onServer(server -> {
            ServerPlayer player = player(server);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            return player.teleportTo((ServerLevel) player.level(), x, y, z, Set.of(), yaw, pitch, true);
        });
    }

    void screenshot(String name) {
        LOGGER.info("Screenshot: {}", name);
        mc.execute(() -> Screenshot.grab(mc, false));
        sleep(1);
    }

    /** Returns the median tick time in milliseconds. */
    double measure(String what, int seconds) {
        int first = frameCount;
        long from = System.nanoTime();
        sleep(seconds);
        return report(what, first, System.nanoTime() - from);
    }

    static double at(double[] sorted, double quantile) {
        return sorted[(int) (quantile * (sorted.length - 1))];
    }

    static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    <T> T onServer(Function<MinecraftServer, T> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        return CompletableFuture.supplyAsync(() -> work.apply(server), server::execute).join();
    }

    static void sleep(double seconds) {
        try {
            Thread.sleep((long) (seconds * 1000));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    double report(String what, int first, long nanos) {
        int last = frameCount;
        double[] ms = new double[Math.max(0, last - first - 1)];
        for (int i = 0; i < ms.length; i++) {
            ms[i] = (frames[first + i + 1] - frames[first + i]) / 1e6;
        }
        Arrays.sort(ms);
        double[] ticks = onServer(server -> Arrays.stream(server.getTickTimesNanos()).mapToDouble(n -> n / 1e6).sorted().toArray());
        if (ms.length == 0) {
            LOGGER.info("{}: no frames", what);
            return at(ticks, 0.5);
        }
        LOGGER.info(String.format("%s: %.0f fps, frame ms p50 %.1f p99 %.1f max %.1f; frames over 16.7 ms: %d of %d;"
                        + " last 100 ticks ms p50 %.1f p99 %.1f max %.1f", what, ms.length / (nanos / 1e9),
                at(ms, 0.5), at(ms, 0.99), ms[ms.length - 1], Arrays.stream(ms).filter(m -> m > 16.7).count(), ms.length,
                at(ticks, 0.5), at(ticks, 0.99), ticks[ticks.length - 1]));
        return at(ticks, 0.5);
    }
}
