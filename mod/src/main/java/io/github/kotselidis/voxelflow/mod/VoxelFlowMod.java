package io.github.kotselidis.voxelflow.mod;

import net.minecraft.commands.arguments.IntegerArgument;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

public final class VoxelFlowMod implements ModInitializer {
    static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final int DEFAULT_CHUNKS = 16;

    private static CrowdManager crowds;

    /** The running server's crowds. */
    public static CrowdManager crowds() {
        return crowds;
    }

    @Override
    public void onInitialize() {
        LOGGER.info("GPU flow fields {}", FlowFieldSolvers.gpuAvailable() ? "available" : "unavailable, using the CPU");
        ServerLifecycleEvents.SERVER_STARTING.register(server -> crowds = new CrowdManager());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> crowds.close());
        ServerTickEvents.END_LEVEL_TICK.register(level -> crowds.tick(level));
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> dispatcher.register(
                Commands.literal("voxelflow")
                        .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                        .then(Commands.literal("gather")
                                .executes(c -> gather(c.getSource(), DEFAULT_CHUNKS))
                                .then(Commands.argument("chunks", IntegerArgument.integer(1, 64))
                                        .executes(c -> gather(c.getSource(),
                                                IntegerArgument.getInteger(c, "chunks")))))
                        .then(Commands.literal("stop").executes(c -> stop(c.getSource())))));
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
        if (crowds.gather(level, goal, size, villagers) == null) {
            source.sendFailure(Component.literal("Stand on open, dry ground"));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Gathering " + villagers.size() + " villagers"), true);
        return villagers.size();
    }

    private static int stop(CommandSourceStack source) {
        crowds.stop(source.getLevel());
        source.sendSuccess(() -> Component.literal("Stopped"), true);
        return 1;
    }
}
