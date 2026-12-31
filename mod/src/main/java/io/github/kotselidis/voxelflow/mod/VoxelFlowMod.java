package io.github.kotselidis.voxelflow.mod;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.kotselidis.voxelflow.dialogue.ProperNames;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.dialogue.DialogueService;
import io.github.kotselidis.voxelflow.dialogue.Wish;
import io.github.kotselidis.voxelflow.dialogue.WishWords;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

public final class VoxelFlowMod implements ModInitializer {
    static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final int DEFAULT_CHUNKS = 16;

    private static CrowdManager crowds;
    private static SpeechBubbles bubbles;
    private static Errands errands;
    private static Trust trust;
    private static VillagerDialogue dialogue;
    private static Rumours rumours;
    private static TrustMarkers markers;
    private static FlowView flow;
    private static Escape escape;
    private static Show show;
    private static Volcanoes volcanoes;
    private static final int FLIGHT_TICKS = 20 * 90;

    /** The running server's crowds. */
    public static CrowdManager crowds() {
        return crowds;
    }

    public static boolean isWalkingWithCrowd(Mob mob) {
        return crowds != null && crowds.isWalking(mob);
    }

    /** What the running server's villagers run from. */
    public static Escape escape() {
        return escape;
    }

    /** The show on the running server. */
    public static Show show() {
        return show;
    }

    /** What players have wished for on the running server. */
    public static Volcanoes volcanoes() {
        return volcanoes;
    }

    /** Whether lava there belongs to a volcano, which moves it itself. */
    public static boolean isVolcanic(ServerLevel level, BlockPos pos) {
        return volcanoes != null && volcanoes.owns(level, pos);
    }

    static FlowView flow() {
        return flow;
    }

    static SpeechBubbles bubbles() {
        return bubbles;
    }

    static Errands errands() {
        return errands;
    }

    /** Whom the running server's villagers believe. */
    public static Trust trust() {
        return trust;
    }

    /** Stories going round on the running server. */
    public static Rumours rumours() {
        return rumours;
    }

    /** The running server's villager dialogue, or null when it is off. */
    public static VillagerDialogue dialogue() {
        return dialogue;
    }

    @Override
    public void onInitialize() {
        Names.register();
        Trust.register();
        Speech.register();
        Mood.register();
        FlowView.register();
        Whirlwind.register();
        Eruption.register();
        Shaping.register();
        Flying.register();
        Show.register();
        ServerPlayNetworking.registerGlobalReceiver(Flying.Place.TYPE,
                (place, context) -> escape.steer(context.player(), place.x(), place.z()));
        ServerPlayNetworking.registerGlobalReceiver(Flying.Leave.TYPE, (leave, context) -> leave(context.player()));
        ServerPlayNetworking.registerGlobalReceiver(Shaping.Raise.TYPE, (raise, context) -> shape(context.player(),
                player -> volcanoes.raise(player, raise), "The ground is shaking. Make a fist to let it erupt, or use /undo"));
        ServerPlayNetworking.registerGlobalReceiver(Shaping.Erupt.TYPE, (erupt, context) -> shape(context.player(),
                player -> volcanoes.erupt(player.level()), "Run!"));
        LOGGER.info("GPU flow fields {}", GpuRuntime.isAvailable() ? "available" : "unavailable, using the CPU");
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            crowds = new CrowdManager();
            bubbles = new SpeechBubbles();
            trust = new Trust();
            errands = new Errands(crowds, bubbles, trust);
            dialogue = VillagerDialogue.start(server);
            rumours = new Rumours(errands, bubbles);
            markers = new TrustMarkers(trust);
            flow = new FlowView(crowds);
            escape = new Escape(crowds, errands, bubbles);
            show = new Show(crowds, escape, flow);
            volcanoes = new Volcanoes(crowds, escape);
        });
        ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
            escape.greet(listener.player);
            volcanoes.greet(listener.player);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            show.stop();
            volcanoes.close();
            crowds.close();
            bubbles.close();
            markers.close();
            Mood.clear();
            trust.close();
            if (dialogue != null) {
                dialogue.close();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            trust.tick();
            if (server.getTickCount() % 20 == 0) {
                crowds.solvers().count();
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(level -> {
            show.tick(level);
            escape.tick(level);
            volcanoes.tick(level);
            crowds.tick(level);
            errands.tick(level);
            rumours.tick(level);
            bubbles.tick(level);
            Mood.tick(level);
            markers.tick(level);
            flow.tick(level);
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            dispatcher.register(Commands.literal("talk")
                    .then(Commands.argument("message", StringArgument.greedyString())
                            .executes(c -> talk(c.getSource(), StringArgument.getString(c, "message")))));
            dispatcher.register(Commands.literal("gossip")
                    .then(Commands.argument("story", StringArgument.greedyString())
                            .executes(c -> gossip(c.getSource(), StringArgument.getString(c, "story")))));
            dispatcher.register(Commands.literal("create")
                    .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.argument("wish", StringArgument.greedyString())
                            .executes(c -> create(c.getSource(), StringArgument.getString(c, "wish")))));
            dispatcher.register(Commands.literal("undo")
                    .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                    .executes(c -> undo(c.getSource())));
            dispatcher.register(Commands.literal("voxelflow")
                        .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("gather")
                                .executes(c -> gather(c.getSource(), DEFAULT_CHUNKS))
                                .then(Commands.argument("chunks", IntegerArgument.integer(1, 64))
                                        .executes(c -> gather(c.getSource(),
                                                IntegerArgument.getInteger(c, "chunks")))))
                        .then(Commands.literal("demo").executes(c -> demo(c.getSource()))
                                .then(Commands.literal("storm").executes(c -> storm(c.getSource())))
                                .then(Commands.literal("tornado").executes(c -> tornado(c.getSource()))))
                        .then(Commands.literal("show").executes(c -> startShow(c.getSource())))
                        .then(Commands.literal("fly").executes(c -> fly(c.getSource())))
                        .then(Commands.literal("flow")
                                .then(Commands.literal("show").executes(c -> showFlow(c.getSource())))
                                .then(Commands.literal("hide").executes(c -> hideFlow(c.getSource()))))
                        .then(Commands.literal("solver")
                                .then(Commands.literal("gpu").executes(c -> solver(c.getSource(), true)))
                                .then(Commands.literal("cpu").executes(c -> solver(c.getSource(), false)))
                                .then(Commands.literal("switch").executes(c -> solver(c.getSource(), !crowds.solvers().times().onGpu())))
                                .then(Commands.literal("auto").executes(c -> bestSolver(c.getSource()))))
                        .then(Commands.literal("trust").executes(c -> trust(c.getSource()))
                                .then(Commands.literal("show").executes(c -> show(c.getSource())))
                                .then(Commands.literal("hide").executes(c -> hide(c.getSource()))))
                        .then(Commands.literal("stop").executes(c -> stop(c.getSource()))));
        });
    }

    /** Does what a player's hands ask for, if the player may. The action returns what is wrong, or null. */
    private static void shape(ServerPlayer player, Function<ServerPlayer, String> action, String success) {
        boolean mayCreate = Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)).test(player.createCommandSourceStack());
        String problem = mayCreate ? action.apply(player) : "You need operator permissions to create something";
        player.sendOverlayMessage(Component.literal(problem == null ? success : problem));
    }

    private static int gather(CommandSourceStack source, int chunks) {
        ServerLevel level = source.getLevel();
        BlockPos goal = BlockPos.containing(source.getPosition());
        int size = chunks * 16;
        List<? extends Villager> villagers = level.getEntities(EntityTypeTest.forClass(Villager.class),
                v -> v.isAlive() && Math.abs(v.getBlockX() - goal.getX()) < size / 2
                        && Math.abs(v.getBlockZ() - goal.getZ()) < size / 2);
        if (villagers.isEmpty()) {
            source.sendFailure(Component.literal("No villagers in range"));
            return 0;
        }
        crowds.stop(level);
        villagers.forEach(errands::cancel);
        if (crowds.gather(level, goal, size, villagers) == null) {
            source.sendFailure(Component.literal("Stand on open, dry ground"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Gathering " + villagers.size() + " villagers"), true);
        return villagers.size();
    }

    private static int talk(CommandSourceStack source, String message) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (dialogue == null) {
            source.sendFailure(Component.literal("Villagers have nothing to say on this server"));
            return 0;
        }
        if (message.length() > DialogueService.MAX_MESSAGE) {
            source.sendFailure(Component.literal("Keep it under " + DialogueService.MAX_MESSAGE + " characters"));
            return 0;
        }
        Villager villager = VillagerDialogue.listener(player);
        if (villager == null) {
            source.sendFailure(Component.literal("No villager is close enough to hear you"));
            return 0;
        }
        if (dialogue.talk(player, villager, message) == null) {
            source.sendFailure(Component.literal("The villager is still thinking"));
            return 0;
        }
        VillagerDialogue.say(player, "<" + player.getPlainTextName() + "> " + message);
        return 1;
    }

    private static int create(CommandSourceStack source, String message) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (message.length() > DialogueService.MAX_MESSAGE) {
            source.sendFailure(Component.literal("Keep it under " + DialogueService.MAX_MESSAGE + " characters"));
            return 0;
        }
        if (dialogue == null) {
            return grant(source, player, WishWords.read(message));
        }
        CompletableFuture<Wish> wish = dialogue.wish(message);
        if (wish == null) {
            source.sendFailure(Component.literal("Too much is going on, try again in a moment"));
            return 0;
        }
        wish.whenCompleteAsync((understood, error) -> {
            if (error != null) {
                LOGGER.error("Could not understand a wish", error);
            }
            if (!player.hasDisconnected()) {
                // The model may not have loaded.
                grant(source, player, error != null ? WishWords.read(message) : understood);
            }
        }, source.getServer());
        return 1;
    }

    private static int grant(CommandSourceStack source, ServerPlayer player, Wish wish) {
        LOGGER.info("Understood {}", wish);
        switch (wish.kind()) {
            case UNDO -> {
                return undo(source);
            }
            case NOTHING -> {
                source.sendFailure(Component.literal("I can only make volcanoes so far, and undo them"));
                return 0;
            }
            default -> {
                String problem = volcanoes.raise(player, wish);
                if (problem != null) {
                    source.sendFailure(Component.literal(problem));
                    return 0;
                }
                source.sendSuccess(() -> Component.literal("The ground is shaking: a " + wish.size().name().toLowerCase(Locale.ROOT)
                        + " volcano, " + wish.mood().name().toLowerCase(Locale.ROOT) + ". Use /undo to put the land back"), true);
                return 1;
            }
        }
    }

    private static int undo(CommandSourceStack source) {
        if (!volcanoes.undo(source.getLevel())) {
            source.sendFailure(Component.literal("There is nothing to undo"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Putting the land back"), true);
        return 1;
    }

    private static int gossip(CommandSourceStack source, String story) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Villager villager = VillagerDialogue.listener(player);
        if (dialogue == null || villager == null || story.length() > DialogueService.MAX_MESSAGE) {
            source.sendFailure(Component.literal(dialogue == null ? "Villagers have nothing to say on this server"
                    : villager == null ? "No villager is close enough to hear you"
                    : "Keep it under " + DialogueService.MAX_MESSAGE + " characters"));
            return 0;
        }
        VillagerDialogue.say(player, "<" + player.getPlainTextName() + "> " + story);
        rumours.start(dialogue, player, villager, ProperNames.restore(story));
        return 1;
    }

    private static int show(CommandSourceStack source) throws CommandSyntaxException {
        markers.show(source.getPlayerOrException());
        source.sendSuccess(() -> Component.literal("Showing who would believe you about storms and monsters"), false);
        return 1;
    }

    private static int hide(CommandSourceStack source) {
        markers.close();
        source.sendSuccess(() -> Component.literal("Hidden"), false);
        return 1;
    }

    private static int demo(CommandSourceStack source) {
        BlockPos centre = BlockPos.containing(source.getPosition());
        try {
            DemoVillage.build(source.getLevel(), centre);
        } catch (Site.Unsuitable e) {
            source.sendFailure(Component.literal("Cannot build the village: " + e.getMessage()
                    + ". It needs " + DemoVillage.WIDTH + " by " + DemoVillage.DEPTH + " blocks of dry, natural ground"));
            return 0;
        }
        source.getServer().setWeatherParameters(20 * 600, 0, false, false);
        source.sendSuccess(() -> Component.literal("The village is ready"), true);
        return 1;
    }

    private static int storm(CommandSourceStack source) {
        source.getServer().setWeatherParameters(0, 20 * 300, true, true);
        source.sendSuccess(() -> Component.literal("A storm is coming"), true);
        return 1;
    }

    private static int tornado(CommandSourceStack source) {
        storm(source);
        ServerLevel level = source.getLevel();
        escape.start(level, new Whirlwind(source.getPosition().x, source.getPosition().z, level.getGameTime(), Whirlwind.TICKS,
                level.getRandom().nextLong()));
        source.sendSuccess(() -> Component.literal("A TornadoVM is coming"), true);
        return 1;
    }

    private static int startShow(CommandSourceStack source) throws CommandSyntaxException {
        String problem = show.start(source.getPlayerOrException());
        if (problem != null) {
            source.sendFailure(Component.literal(problem));
            return 0;
        }
        return 1;
    }

    private static int fly(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        if (show.isOn()) {
            source.sendFailure(Component.literal("There is a show already"));
            return 0;
        }
        if (!escape.fly(player, FLIGHT_TICKS)) {
            source.sendFailure(Component.literal("Your game needs the mod to steer a TornadoVM"));
            return 0;
        }
        storm(source);
        return 1;
    }

    private static void leave(ServerPlayer player) {
        if (escape.isFlying(player)) {
            escape.stop(player.level());
        } else {
            show.leave(player);
        }
    }

    private static int showFlow(CommandSourceStack source) throws CommandSyntaxException {
        if (!flow.show(source.getPlayerOrException())) {
            source.sendFailure(Component.literal("Your game needs the mod to show flow fields"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Showing the way that crowds take"), false);
        return 1;
    }

    private static int hideFlow(CommandSourceStack source) throws CommandSyntaxException {
        flow.hide(source.getPlayerOrException());
        source.sendSuccess(() -> Component.literal("Hidden"), false);
        return 1;
    }

    private static int solver(CommandSourceStack source, boolean onGpu) {
        if (!crowds.solvers().use(onGpu)) {
            source.sendFailure(Component.literal("The GPU needs TornadoVM, which is not there"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Flow fields are now solved on the " + (onGpu ? "GPU" : "CPU")), true);
        return 1;
    }

    private static int bestSolver(CommandSourceStack source) {
        crowds.solvers().useBest();
        source.sendSuccess(() -> Component.literal("Flow fields are now solved wherever it is faster for their size"), true);
        return 1;
    }

    private static int trust(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        List<Villager> villagers = player.level().getEntitiesOfClass(Villager.class,
                player.getBoundingBox().inflate(Errands.VILLAGE_RADIUS), Villager::isAlive);
        long storm = villagers.stream().filter(v -> trust.believes(v, Trust.warning(player, Warning.Topic.STORM))).count();
        long monsters = villagers.stream().filter(v -> trust.believes(v, Trust.warning(player, Warning.Topic.MONSTER))).count();
        source.sendSuccess(() -> Component.literal("Of " + villagers.size() + " villagers, " + storm
                + " would believe you about a storm and " + monsters + " about monsters"), false);
        return villagers.size();
    }

    private static int stop(CommandSourceStack source) {
        show.stop();
        crowds.stop(source.getLevel());
        errands.stop(source.getLevel());
        rumours.stop(source.getLevel());
        escape.stop(source.getLevel());
        source.sendSuccess(() -> Component.literal("Stopped"), true);
        return 1;
    }
}
