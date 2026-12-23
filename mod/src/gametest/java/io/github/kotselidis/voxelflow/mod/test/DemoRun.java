package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Plays the storm scene in a real client, logs frame and tick times, takes screenshots, then quits. */
public class DemoRun implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow-demo");
    private static final int GIVE_UP_SECONDS = 240;

    private final Minecraft mc = Minecraft.getInstance();
    private final long[] frames = new long[1 << 20];
    private volatile int frameCount;
    private volatile Thread script;
    private volatile boolean finished;
    private BlockPos centre;

    @Override
    public void onInitializeClient() {
        if (!Boolean.getBoolean("voxelflow.demo")) {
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
        });
        Thread.ofPlatform().daemon().start(() -> {
            sleep(GIVE_UP_SECONDS);
            if (!finished) {
                LOGGER.error("Gave up after {} seconds", GIVE_UP_SECONDS);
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

    private void play() {
        mc.execute(() -> {
            mc.options.pauseOnLostFocus = false;
            mc.options.enableVsync().set(false);
            mc.options.framerateLimit().set(260);
            // Otherwise the game drops to 30 fps when nobody touches the mouse.
            mc.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
            LevelSettings settings = new LevelSettings("Demo", GameType.CREATIVE,
                    new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true,
                    WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("demo-" + System.currentTimeMillis(), settings,
                    new WorldOptions(1, false, false),
                    registries -> registries.lookupOrThrow(Registries.WORLD_PRESET)
                            .getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.gui.screen());
        });
        while (mc.player == null || mc.getSingleplayerServer() == null || mc.gui.screen() != null) {
            sleep(0.2);
        }
        sleep(8);
        centre = mc.player.blockPosition();
        command("voxelflow demo");
        sleep(2);
        LOGGER.info("Villagers: {}", villagers().size());
        camera();
        sleep(6);
        measure("Idle, 50 villagers", 10);
        screenshot("village");

        ground();
        // The first answer also waits for the model to load.
        LOGGER.info("Reply: {}", ask("Hello, how are you?"));
        long from = System.nanoTime();
        int first = frameCount;
        for (String line : List.of("What do you do all day?", "Do you like this village?", "What do you eat?",
                "Who are your friends?", "Tell me a story", "Is it cold in winter?")) {
            LOGGER.info("Reply: {}", ask(line));
        }
        report("Villager talking, camera on the ground", first, System.nanoTime() - from);
        measure("Idle, camera on the ground", 6);
        CompletableFuture<String> speaking = say("Tell me about your work");
        face();
        sleep(0.3);
        screenshot("bubble-thinking");
        speaking.join();
        screenshot("bubble");

        // Typed like a player would; the reply arrives as a chat line.
        command("talk Everyone, come here!");
        sleep(2);
        int before = near(12);
        camera();
        first = frameCount;
        from = System.nanoTime();
        sleep(2);
        screenshot("call-spreading");
        sleep(18);
        report("Everyone walking to the square", first, System.nanoTime() - from);
        screenshot("gathered");
        LOGGER.info("Within 12 blocks of the caller: {} before, {} after; closest pair {} blocks apart",
                before, near(12), String.format("%.2f", closestPair()));

        ground();
        sleep(1);
        command("voxelflow demo storm");
        sleep(3);
        LOGGER.info("Reply: {}", ask("A terrible storm is coming! Everyone, get inside!"));
        camera();
        first = frameCount;
        from = System.nanoTime();
        sleep(2);
        screenshot("storm");
        for (int s = 0; s < 40; s += 5) {
            sleep(5);
            LOGGER.info("Home after {} s: {}", s + 7, home());
        }
        report("Everyone running home in the storm", first, System.nanoTime() - from);
        screenshot("empty-square");
    }

    private String ask(String line) {
        return say(line).join();
    }

    private CompletableFuture<String> say(String line) {
        return this.<CompletableFuture<String>>onServer(server -> {
            ServerPlayer player = player(server);
            Villager listener = villagers(server).stream()
                    .min(Comparator.comparingDouble(v -> v.distanceToSqr(player))).orElseThrow();
            CompletableFuture<String> reply = VoxelFlowMod.dialogue().talk(player, listener, line);
            return reply == null ? CompletableFuture.completedFuture("(busy)") : reply;
        });
    }

    private void command(String command) {
        mc.execute(() -> mc.player.connection.sendCommand(command));
    }

    private void camera() {
        move(centre.getX() + 0.5, centre.getY() + 13, centre.getZ() + 20.5, 180, 36);
    }

    private void ground() {
        move(centre.getX() + 0.5, centre.getY(), centre.getZ() + 3.5, 180, 10);
        sleep(1);
    }

    /** Turns the camera to the nearest villager from three blocks away. */
    private void face() {
        Villager v = onServer(server -> villagers(server).stream()
                .min(Comparator.comparingDouble(o -> o.distanceToSqr(player(server)))).orElseThrow());
        move(v.getX(), v.getY() + 0.5, v.getZ() + 3, 180, 5);
    }

    private void move(double x, double y, double z, float yaw, float pitch) {
        onServer(server -> {
            ServerPlayer player = player(server);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            return player.teleportTo((ServerLevel) player.level(), x, y, z, Set.of(), yaw, pitch, true);
        });
    }

    private void screenshot(String name) {
        LOGGER.info("Screenshot: {}", name);
        mc.execute(() -> Screenshot.grab(mc, false));
        sleep(1);
    }

    private void measure(String what, int seconds) {
        int first = frameCount;
        long from = System.nanoTime();
        sleep(seconds);
        report(what, first, System.nanoTime() - from);
    }

    private void report(String what, int first, long nanos) {
        int last = frameCount;
        double[] ms = new double[Math.max(0, last - first - 1)];
        for (int i = 0; i < ms.length; i++) {
            ms[i] = (frames[first + i + 1] - frames[first + i]) / 1e6;
        }
        Arrays.sort(ms);
        double[] ticks = onServer(server -> Arrays.stream(server.getTickTimesNanos()).mapToDouble(n -> n / 1e6).sorted().toArray());
        if (ms.length == 0) {
            LOGGER.info("{}: no frames", what);
            return;
        }
        LOGGER.info(String.format("%s: %.0f fps, frame ms p50 %.1f p99 %.1f max %.1f; frames over 16.7 ms: %d of %d;"
                        + " last 100 ticks ms p50 %.1f p99 %.1f max %.1f", what, ms.length / (nanos / 1e9),
                at(ms, 0.5), at(ms, 0.99), ms[ms.length - 1], Arrays.stream(ms).filter(m -> m > 16.7).count(), ms.length,
                at(ticks, 0.5), at(ticks, 0.99), ticks[ticks.length - 1]));
    }

    private static double at(double[] sorted, double quantile) {
        return sorted[(int) (quantile * (sorted.length - 1))];
    }

    private int near(double blocks) {
        return onServer(server -> (int) villagers(server).stream()
                .filter(v -> v.distanceToSqr(centre.getX() + 0.5, centre.getY(), centre.getZ() + 3.5) < blocks * blocks)
                .count());
    }

    private double closestPair() {
        return onServer(server -> {
            List<Villager> all = villagers(server);
            return all.stream().flatMapToDouble(a -> all.stream().filter(b -> b != a)
                    .mapToDouble(a::distanceTo)).min().orElse(0);
        });
    }

    private int home() {
        return onServer(server -> (int) villagers(server).stream()
                .filter(v -> v.getBrain().getMemory(MemoryModuleType.HOME)
                        .filter(h -> v.distanceToSqr(h.pos().getX() + 0.5, h.pos().getY(), h.pos().getZ() + 0.5) < 16)
                        .isPresent()).count());
    }

    private List<Villager> villagers() {
        return onServer(this::villagers);
    }

    private List<Villager> villagers(MinecraftServer server) {
        return server.overworld().getEntitiesOfClass(Villager.class, new AABB(centre).inflate(80));
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private <T> T onServer(Function<MinecraftServer, T> work) {
        MinecraftServer server = mc.getSingleplayerServer();
        return CompletableFuture.supplyAsync(() -> work.apply(server), server::execute).join();
    }

    private static void sleep(double seconds) {
        try {
            Thread.sleep((long) (seconds * 1000));
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
