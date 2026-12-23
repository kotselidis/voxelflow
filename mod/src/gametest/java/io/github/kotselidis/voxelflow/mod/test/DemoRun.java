package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Plays the storm scene in a real client, logs frame and tick times, takes screenshots, then quits. */
public class DemoRun extends ClientScene {
    private BlockPos centre;

    public DemoRun() {
        super("storm");
    }

    @Override
    void play() {
        openWorld(Difficulty.PEACEFUL, 12);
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

}
