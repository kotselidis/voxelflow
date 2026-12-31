package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.dialogue.DialogueModel;
import io.github.kotselidis.voxelflow.dialogue.DialogueService;
import io.github.kotselidis.voxelflow.dialogue.JitllmDialogueModel;
import io.github.kotselidis.voxelflow.dialogue.Outcome;
import io.github.kotselidis.voxelflow.dialogue.Persona;
import io.github.kotselidis.voxelflow.dialogue.ProperNames;
import io.github.kotselidis.voxelflow.dialogue.Wish;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

/** Connects villagers to the dialogue service. All methods run on the server thread. */
public final class VillagerDialogue {
    private static final double TALKING_DISTANCE = 6;
    private static final double HEARING_DISTANCE = 16;

    private final MinecraftServer server;
    private final DialogueService service;

    /** For a model other than the configured one. */
    public VillagerDialogue(MinecraftServer server, Callable<DialogueModel> loader) {
        this.server = server;
        this.service = new DialogueService(loader);
        service.ready().whenComplete((ok, error) -> {
            if (error == null) {
                VoxelFlowMod.LOGGER.info("Villagers can talk");
            } else {
                VoxelFlowMod.LOGGER.error("Could not load the dialogue model", error);
            }
        });
    }

    /** Returns null when no model is configured or there is no GPU to run it. */
    static VillagerDialogue start(MinecraftServer server) {
        String model = Settings.get("model");
        if (model == null) {
            VoxelFlowMod.LOGGER.info("No dialogue model set in config/voxelflow.properties");
            return null;
        }
        if (!GpuRuntime.isAvailable()) {
            VoxelFlowMod.LOGGER.warn("Villager dialogue needs a GPU with TornadoVM");
            return null;
        }
        return new VillagerDialogue(server, () -> new JitllmDialogueModel(Path.of(model)));
    }

    /** The closest villager who is awake and within talking distance, or null. */
    static Villager listener(ServerPlayer player) {
        return ((ServerLevel) player.level()).getEntitiesOfClass(Villager.class,
                        player.getBoundingBox().inflate(TALKING_DISTANCE),
                        v -> v.isAlive() && !v.isSleeping() && v.distanceToSqr(player) <= TALKING_DISTANCE * TALKING_DISTANCE)
                .stream().min(Comparator.comparingDouble(v -> v.distanceToSqr(player))).orElse(null);
    }

    /** Returns null when the villager or the queue is busy; otherwise the reply, once it has been spoken. */
    public CompletableFuture<String> talk(LivingEntity speaker, Villager villager, String typed) {
        String message = ProperNames.restore(typed);
        Persona persona = Persona.of(villager.getUUID(), Names.of(villager), trade(villager));
        CompletableFuture<String> reply = service.ask(villager.getUUID(), persona, surroundings(villager), message,
                action -> CompletableFuture.supplyAsync(
                        () -> VoxelFlowMod.errands().perform(action, villager, speaker, message, this::remark), server::execute),
                soFar -> server.execute(() -> VoxelFlowMod.bubbles().write(villager, soFar)));
        if (reply == null) {
            return null;
        }
        VoxelFlowMod.errands().listen(villager, speaker);
        Mood.feel(villager, Mood.HAPPY, 200);
        VoxelFlowMod.bubbles().think(villager);
        reply.whenComplete((text, error) -> {
            if (error != null) {
                VoxelFlowMod.LOGGER.error("No reply from {}", persona.name(), error);
                server.execute(() -> VoxelFlowMod.bubbles().hide(villager));
            }
        });
        return reply.thenApplyAsync(text -> {
            if (villager.isAlive() && !villager.isRemoved()) {
                VoxelFlowMod.bubbles().say(villager, text);
                say(villager, "<" + persona.name() + "> " + text);
            }
            return text;
        }, server::execute);
    }

    /** Has a villager react in its own words. Returns false when it cannot right now. */
    private boolean remark(Villager villager, Outcome outcome) {
        Persona persona = Persona.of(villager.getUUID(), Names.of(villager), trade(villager));
        CompletableFuture<String> remark = service.remark(villager.getUUID(), persona, surroundings(villager), outcome,
                soFar -> server.execute(() -> VoxelFlowMod.bubbles().write(villager, soFar)));
        if (remark == null) {
            return false;
        }
        VoxelFlowMod.bubbles().think(villager);
        remark.whenCompleteAsync((text, error) -> {
            if (error != null) {
                VoxelFlowMod.LOGGER.error("No remark from {}", persona.name(), error);
                VoxelFlowMod.bubbles().hide(villager);
            } else if (villager.isAlive() && !villager.isRemoved()) {
                VoxelFlowMod.bubbles().say(villager, text);
                say(villager, "<" + persona.name() + "> " + text);
            }
        }, server::execute);
        return true;
    }

    /** Has a villager make up its own version of a story. Returns null when it cannot right now. */
    CompletableFuture<String> retell(Villager villager, int step, String heard) {
        CompletableFuture<String> told = service.retell(villager.getUUID(), step, heard);
        return told == null ? null : told.thenApplyAsync(text -> text, server::execute);
    }

    /** What a player wants the world to have. Returns null when the queue is full. */
    CompletableFuture<Wish> wish(String message) {
        return service.wish(message);
    }

    static void say(LivingEntity source, String line) {
        for (ServerPlayer player : ((ServerLevel) source.level()).players()) {
            if (player.distanceToSqr(source) <= HEARING_DISTANCE * HEARING_DISTANCE) {
                player.sendSystemMessage(Component.literal(line));
            }
        }
    }

    private static String trade(Villager villager) {
        if (villager.isBaby()) {
            return "none, you are a child";
        }
        String name = villager.getVillagerData().profession().unwrapKey()
                .map(key -> key.identifier().getPath()).orElse("none");
        return switch (name) {
            case "none" -> "none yet, you are looking for work";
            case "nitwit" -> "none, and you like it that way";
            default -> name;
        };
    }

    private static String surroundings(Villager villager) {
        ServerLevel level = (ServerLevel) villager.level();
        String time = level.isDarkOutside() ? "It is dark" : "It is daytime";
        String weather = level.isThundering() ? " and there is a thunderstorm"
                : level.isRaining() ? " and it is raining" : "";
        return time + weather + (VoxelFlowMod.crowds().isWalking(villager)
                ? ". You are on your way to a village gathering." : ".");
    }

    void close() {
        service.close();
    }
}
