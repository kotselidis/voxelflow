package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.mod.Crowd;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Sends bigger and bigger crowds across a 1024x1024 map and logs how the game copes. */
public class CrowdLoadRun extends ClientScene {
    private static final int MAP = 1024;
    /** The map is centred on the goal, so this leaves room behind the starting point for the whole crowd. */
    private static final int GOAL = 400;
    private static final int[] SIZES = {1000, 2000, 4000, 6000};
    /** Half speed is hopeless, so larger crowds are not worth trying. */
    private static final double TOO_SLOW_MS = 100;
    private static final String[] PARTS = {
            "voxelflow.mod.Crowd.", "ai.goal.GoalSelector.", "ai.Brain.", "ai.sensing.", "LivingEntity.pushEntities",
            "LivingEntity.travel", "Entity.move", "server.level.ChunkMap.tick", "server.level.ServerEntity.sendChanges",
            "PathNavigation.", "NaturalSpawner."};

    public CrowdLoadRun() {
        super("crowd-load");
    }

    @Override
    void play() {
        openWorld(Difficulty.EASY, 32);
        BlockPos centre = mc.player.blockPosition();
        waitForChunks(centre);
        command("gamerule spawn_mobs false");
        camera(centre);
        sleep(3);
        measure("No mobs", 5);
        crowd("Villagers", EntityTypes.VILLAGER, centre);
        crowd("Husks", EntityTypes.HUSK, centre);
    }

    private void camera(BlockPos centre) {
        move(centre.getX() - 60, centre.getY() + 45, centre.getZ() + 0.5, -90, 40);
    }

    private void waitForChunks(BlockPos centre) {
        long start = System.nanoTime();
        int[] missing = {1};
        for (int i = 0; i < 120 && missing[0] > 0; i++) {
            sleep(1);
            missing[0] = onServer(server -> {
                int n = 0;
                for (int z = -32; z < 32; z++) {
                    for (int x = -32; x < 32; x++) {
                        if (server.overworld().getChunkSource().getChunkNow((centre.getX() >> 4) + x, (centre.getZ() >> 4) + z) == null) {
                            n++;
                        }
                    }
                }
                return n;
            });
        }
        LOGGER.info("Chunks still missing after {} s: {}", (System.nanoTime() - start) / 1_000_000_000, missing[0]);
    }

    private void crowd(String what, EntityType<? extends Mob> type, BlockPos centre) {
        for (int size : SIZES) {
            List<Mob> mobs = onServer(server -> spawn(server.overworld(), type, centre, size));
            BlockPos goal = centre.offset(GOAL, 0, 0);
            Crowd crowd = onServer(server -> VoxelFlowMod.crowds().gather(server.overworld(), goal, MAP, mobs));
            if (crowd == null) {
                throw new IllegalStateException("The goal is not walkable");
            }
            camera(centre);
            sleep(4);
            double before = averageX(mobs);
            Map<String, Integer> samples = sample(8);
            LOGGER.info("{} {}: {} alive, {} still walking, {} blocks further on in 8 s", size, what,
                    onServer(server -> mobs.stream().filter(Mob::isAlive).count()), onServer(server -> crowd.size()),
                    String.format("%.1f", averageX(mobs) - before));
            double tick = measure(size + " " + what, 5);
            LOGGER.info("  share of the server thread: {}", samples);
            if (size == 2000) {
                screenshot(what);
            }
            onServer(server -> {
                VoxelFlowMod.crowds().stop(server.overworld());
                mobs.forEach(Mob::discard);
                return null;
            });
            sleep(2);
            if (tick > TOO_SLOW_MS) {
                break;
            }
        }
    }

    private static List<Mob> spawn(ServerLevel level, EntityType<? extends Mob> type, BlockPos centre, int size) {
        List<Mob> mobs = new ArrayList<>();
        int side = (int) Math.ceil(Math.sqrt(size));
        for (int i = 0; i < size; i++) {
            Mob mob = type.create(level, EntitySpawnReason.COMMAND);
            // One mob for every four blocks.
            mob.snapTo(centre.getX() + (i % side - side / 2) * 2 + 0.5, centre.getY(), centre.getZ() + (i / side - side / 2) * 2 + 0.5, -90, 0);
            mob.setPersistenceRequired();
            level.addFreshEntity(mob);
            mobs.add(mob);
        }
        return mobs;
    }

    private double averageX(List<Mob> mobs) {
        return onServer(server -> mobs.stream().mapToDouble(Mob::getX).average().orElse(0));
    }

    /** Percentage of the busy server thread's stack samples in which each part of the game appears. */
    private Map<String, Integer> sample(int seconds) {
        Thread server = mc.getSingleplayerServer().getRunningThread();
        Map<String, Integer> found = new LinkedHashMap<>();
        int busy = 0;
        long end = System.nanoTime() + seconds * 1_000_000_000L;
        while (System.nanoTime() < end) {
            sleep(0.01);
            StringBuilder stack = new StringBuilder();
            for (StackTraceElement e : server.getStackTrace()) {
                stack.append(e.getClassName()).append('.').append(e.getMethodName()).append('\n');
            }
            if (stack.indexOf("tickServer") < 0) {
                continue;
            }
            busy++;
            for (String part : PARTS) {
                if (stack.indexOf(part) >= 0) {
                    found.merge(part, 1, Integer::sum);
                }
            }
        }
        int total = Math.max(1, busy);
        found.replaceAll((part, n) -> 100 * n / total);
        return found;
    }
}
