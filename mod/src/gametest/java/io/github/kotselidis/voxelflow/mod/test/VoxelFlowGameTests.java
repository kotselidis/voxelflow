package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.CpuFlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.FlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.Terrain;
import io.github.kotselidis.voxelflow.dialogue.Action;
import io.github.kotselidis.voxelflow.dialogue.DialogueModel;
import io.github.kotselidis.voxelflow.dialogue.Gossip;
import io.github.kotselidis.voxelflow.mod.Crowd;
import io.github.kotselidis.voxelflow.mod.Names;
import io.github.kotselidis.voxelflow.mod.Rumours;
import io.github.kotselidis.voxelflow.mod.Trust;
import io.github.kotselidis.voxelflow.mod.VillagerDialogue;
import io.github.kotselidis.voxelflow.mod.Mood;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Display;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class VoxelFlowGameTests {
    @GameTest(skyAccess = true, maxTicks = 400)
    public void villagersWalkAroundAWall(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        for (int z = 0; z < 7; z++) {
            for (int y = 1; y < 4; y++) {
                helper.setBlock(4, y, z, Blocks.STONE);
            }
        }
        List<Villager> villagers = List.of(
                helper.spawn(EntityTypes.VILLAGER, 1, 1, 1),
                helper.spawn(EntityTypes.VILLAGER, 2, 1, 3));
        BlockPos goal = helper.absolutePos(new BlockPos(6, 1, 1));
        Crowd crowd = VoxelFlowMod.crowds().gather(helper.getLevel(), goal, 64, villagers);
        helper.assertTrue(crowd != null, "goal should be walkable");
        helper.succeedWhen(() -> {
            for (Villager v : villagers) {
                helper.assertTrue(v.distanceToSqr(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5) < 9, "villager has not arrived");
            }
        });
    }

    /** Every step up lies across a corner, with higher ground on both sides of it. */
    @GameTest(skyAccess = true, maxTicks = 400)
    public void villagersClimbAHillDiagonally(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                for (int y = 0; y <= Math.max(x, z) / 2; y++) {
                    helper.setBlock(x, y, z, Blocks.STONE);
                }
            }
        }
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 1, 1);
        // Right in the corner.
        villager.snapTo(villager.getX() + 0.2, villager.getY(), villager.getZ() + 0.2);
        BlockPos goal = helper.absolutePos(new BlockPos(7, 4, 7));
        helper.assertTrue(VoxelFlowMod.crowds().gather(helper.getLevel(), goal, 64, List.of(villager)) != null, "goal should be walkable");
        helper.succeedWhen(() -> helper.assertTrue(
                villager.distanceToSqr(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5) < 6, "villager has not arrived"));
    }

    @GameTest(skyAccess = true, maxTicks = 800)
    public void aCrowdNoticesANewWall(GameTestHelper helper) {
        floor(helper);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 1, 1);
        BlockPos goal = helper.absolutePos(new BlockPos(6, 1, 1));
        // Closed off entirely, so the villager can only arrive once the gap opens.
        for (int z = -1; z < 9; z++) {
            for (int y = 1; y < 4; y++) {
                helper.setBlock(4, y, z, Blocks.STONE);
            }
        }
        for (int x = 0; x < 8; x++) {
            helper.setBlock(x, 0, 8, Blocks.STONE);
        }
        helper.setBlock(4, 1, 6, Blocks.AIR);
        helper.setBlock(4, 2, 6, Blocks.AIR);
        helper.setBlock(4, 3, 6, Blocks.AIR);
        Crowd crowd = VoxelFlowMod.crowds().gather(helper.getLevel(), goal, 64, List.of(villager));
        helper.assertTrue(crowd != null, "goal should be walkable");
        helper.runAfterDelay(10, () -> {
            for (int y = 1; y < 4; y++) {
                helper.setBlock(4, y, 6, Blocks.STONE);
                helper.setBlock(4, y, 3, Blocks.AIR);
            }
        });
        helper.succeedWhen(() -> helper.assertTrue(
                villager.distanceToSqr(goal.getX() + 0.5, goal.getY(), goal.getZ() + 0.5) < 9, "villager has not arrived"));
    }

    @GameTest(maxTicks = 3000)
    public void aReplyAppearsAboveTheVillagerAndGoesAway(GameTestHelper helper) {
        floor(helper);
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        Villager speaker = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 4, 1, 2);
        CompletableFuture<String> reply = new VillagerDialogue(helper.getLevel().getServer(),
                () -> (instructions, turns) -> "Good day!").talk(speaker, villager, "Hello");
        helper.assertTrue(bubble(villager).equals("..."), "should be thinking");
        AtomicInteger seen = new AtomicInteger();
        helper.succeedWhen(() -> {
            pause();
            if (reply.isDone() && bubble(villager).equals("Good day!")) {
                seen.set(1);
            }
            helper.assertTrue(seen.get() == 1 && bubble(villager).isEmpty(), "bubble should show the reply, then go");
        });
    }

    // Long enough for an alarm from one of the tests next to it to pass as well.
    @GameTest(maxTicks = 900)
    public void feelingsPassAndFrightTurnsIntoRelief(GameTestHelper helper) {
        floor(helper);
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        helper.assertTrue(Mood.of(villager) == Mood.CALM, "should start calm");
        Mood.feel(villager, Mood.HAPPY, 20);
        helper.assertTrue(Mood.of(villager) == Mood.HAPPY, "should be happy");
        Mood.feel(villager, Mood.AFRAID, 20);
        Mood.feel(villager, Mood.HAPPY, 200);
        helper.assertTrue(Mood.of(villager) == Mood.AFRAID, "a friendly word does not take the fright away");
        AtomicInteger relieved = new AtomicInteger();
        helper.succeedWhen(() -> {
            if (Mood.of(villager) == Mood.RELIEVED) {
                relieved.set(1);
            }
            helper.assertTrue(relieved.get() == 1 && Mood.of(villager) == Mood.CALM, "should be relieved, then calm");
        });
    }

    @GameTest
    public void everyVillagerHasItsOwnNameAndKeepsIt(GameTestHelper helper) {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1 + i % 6, 1, 1 + i / 6 % 6);
            String name = Names.of(villager);
            helper.assertTrue(names.add(name), name + " is taken");
            helper.assertTrue(Names.of(villager).equals(name), "the name changed");
            TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
            villager.saveWithoutId(saved);
            helper.assertTrue(saved.buildResult().toString().contains('"' + name + '"'), "the name is not saved");
        }
        helper.succeed();
    }

    private static String bubble(Villager villager) {
        return villager.getPassengers().stream()
                .filter(Display.TextDisplay.class::isInstance)
                .map(e -> ((Display.TextDisplay) e).getText().getString()).findFirst().orElse("");
    }

    @GameTest(maxTicks = 2000)
    public void villagersAnswerWithoutBlockingTheServer(GameTestHelper helper) {
        VillagerDialogue dialogue = new VillagerDialogue(helper.getLevel().getServer(), () -> (instructions, turns) -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return "Heard " + turns.size();
        });
        answersThenRemembers(helper, dialogue, "Heard 1", "Heard 3");
    }

    @GameTest(maxTicks = 3000)
    public void askedToFollowAVillagerFollows(GameTestHelper helper) {
        floor(helper);
        obeys(helper, new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.FOLLOW)));
    }

    @GameTest(maxTicks = 3000, skyAccess = true)
    public void aWarningSendsEveryoneHome(GameTestHelper helper) {
        floor(helper);
        Villager told = helper.spawn(EntityTypes.VILLAGER, 1, 1, 1);
        Villager neighbour = helper.spawn(EntityTypes.VILLAGER, 1, 1, 3);
        BlockPos home = helper.absolutePos(new BlockPos(6, 1, 6));
        for (Villager v : List.of(told, neighbour)) {
            v.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(helper.getLevel().dimension(), home));
        }
        new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.SHELTER)).talk(neighbour, told, "Hide!");
        helper.succeedWhen(() -> {
            pause();
            for (Villager v : List.of(told, neighbour)) {
                helper.assertTrue(v.distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5) < 6, "not home yet");
            }
        });
    }

    /** Run on its own with -Ptests=voxelflow-gametest:*whole_village*, as it calls villagers from other tests too. */
    @GameTest(maxTicks = 3000, skyAccess = true)
    public void aCallBringsTheWholeVillage(GameTestHelper helper) {
        if (System.getProperty("fabric-api.gametest.filter") == null) {
            helper.succeed();
            return;
        }
        floor(helper);
        List<Villager> village = List.of(
                helper.spawn(EntityTypes.VILLAGER, 1, 1, 1),
                helper.spawn(EntityTypes.VILLAGER, 1, 1, 6),
                helper.spawn(EntityTypes.VILLAGER, 3, 1, 1));
        Villager caller = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 6, 1, 6);
        new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.GATHER))
                .talk(caller, village.getFirst(), "Everyone, come here!");
        helper.succeedWhen(() -> {
            pause();
            for (Villager v : village) {
                helper.assertTrue(v.distanceToSqr(caller) < 9, "not everyone is here");
            }
        });
    }

    /** Run on its own with -Ptests=voxelflow-gametest:*whirlwind*, as every villager around runs from it. */
    @GameTest(maxTicks = 900, skyAccess = true)
    public void villagersRunFromAWhirlwind(GameTestHelper helper) {
        if (System.getProperty("fabric-api.gametest.filter") == null) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        BlockPos middle = helper.absolutePos(new BlockPos(4, 0, 4));
        int half = 80;
        ChunkPos.rangeClosed(ChunkPos.containing(middle.offset(-half, 0, -half)), ChunkPos.containing(middle.offset(half, 0, half)))
                .forEach(c -> level.setChunkForced(c.x(), c.z(), true));
        for (int z = -half; z <= half; z++) {
            for (int x = -half; x <= half; x++) {
                level.setBlock(middle.offset(x, 0, z), Blocks.STONE.defaultBlockState(), 2);
            }
        }
        long start = level.getGameTime();
        Whirlwind whirlwind = new Whirlwind(middle.getX() + 0.5, middle.getZ() + 0.5, start, 800, 7);
        List<Villager> villagers = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            // Right on its way.
            Vec3 at = whirlwind.place(start + 150 + 10 * i);
            Villager v = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
            v.snapTo(at.x, middle.getY() + 1, at.z, 0, 0);
            level.addFreshEntity(v);
            villagers.add(v);
        }
        VoxelFlowMod.escape().start(level, whirlwind);
        AtomicReference<Double> closest = new AtomicReference<>(Double.MAX_VALUE);
        helper.onEachTick(() -> {
            pause();
            long now = level.getGameTime();
            if (whirlwind.strength(now) > 0.9) {
                Vec3 at = whirlwind.place(now);
                villagers.forEach(v -> closest.set(Math.min(closest.get(), Math.hypot(v.getX() - at.x, v.getZ() - at.z))));
            }
        });
        helper.runAfterDelay(640, () -> {
            LoggerFactory.getLogger("voxelflow-gametest").info("The whirlwind came as close as {} blocks", closest.get());
            VoxelFlowMod.escape().start(level, new Whirlwind(0, 0, start, 1, 0));
            villagers.forEach(Villager::discard);
            level.getForceLoadedChunks().forEach(c -> level.setChunkForced(ChunkPos.getX(c), ChunkPos.getZ(c), false));
            helper.assertTrue(closest.get() > 12, "a villager was only " + closest.get() + " blocks away");
            helper.succeed();
        });
    }

    /** Run on its own with -Ptests=voxelflow-gametest:*false_alarm*, as it changes the weather. */
    @GameTest(maxTicks = 6000, skyAccess = true)
    public void aFalseAlarmCostsTrustUntilTheDangerIsReal(GameTestHelper helper) {
        if (System.getProperty("fabric-api.gametest.filter") == null) {
            helper.succeed();
            return;
        }
        floor(helper);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 1, 1);
        Villager liar = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 2);
        // A real bed, as villagers forget a home that has none.
        BlockState bed = Blocks.BED.pick(DyeColor.RED).defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        helper.setBlock(new BlockPos(6, 1, 5), bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
        helper.setBlock(new BlockPos(6, 1, 6), bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        BlockPos home = helper.absolutePos(new BlockPos(6, 1, 6));
        villager.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(helper.getLevel().dimension(), home));
        VillagerDialogue dialogue = new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.SHELTER));
        AtomicInteger step = new AtomicInteger(-1);
        AtomicReference<CompletableFuture<String>> reply = new AtomicReference<>();
        // An earlier run may have left a storm behind.
        helper.getLevel().getServer().setWeatherParameters(6000, 0, false, false);
        helper.succeedWhen(() -> {
            pause();
            boolean atHome = villager.distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5) < 18;
            if (step.get() == -1 && !helper.getLevel().isRaining() && villager.tickCount > 20
                    && villager.getBrain().hasMemoryValue(MemoryModuleType.HOME)) {
                reply.set(dialogue.talk(liar, villager, "A storm!"));
                step.set(0);
            }
            if (step.get() == 0 && !reply.get().isDone()) {
                // It may forget its new home before it has heard the warning.
                villager.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(helper.getLevel().dimension(), home));
            }
            if (step.get() == 0 && atHome) {
                helper.assertTrue(Trust.falseAlarms(villager, liar) == 0, "too early to tell");
                step.set(1);
            }
            if (step.get() == 1 && Trust.falseAlarms(villager, liar) == 1) {
                step.set(2);
            }
            if (step.get() == 2 && bubble(villager).contains("The traveller lied to you")) {
                TagValueOutput saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
                villager.saveWithoutId(saved);
                helper.assertTrue(saved.buildResult().toString().contains(liar.getUUID().toString()), "the lie is not saved");
                step.set(3);
            }
            if (step.get() == 3 && villager.distanceToSqr(liar) < 40) {
                reply.set(dialogue.talk(liar, villager, "A storm, really!"));
                step.set(reply.get() == null ? 3 : 4);
            }
            if (step.get() == 4 && reply.get().isDone()) {
                boolean trusting = VoxelFlowMod.trust().believes(villager, Trust.warning(liar, Warning.Topic.STORM));
                helper.assertTrue(reply.get().join().contains("false warning") != trusting, "wrong answer: " + reply.get().join());
                helper.getLevel().getServer().setWeatherParameters(0, 6000, true, true);
                step.set(5);
            }
            helper.assertTrue(step.get() == 5 && Trust.falseAlarms(villager, liar) == 0 && atHome,
                    "stuck at " + step.get() + ", false alarms " + Trust.falseAlarms(villager, liar)
                            + ", last reply " + (reply.get() == null ? null : reply.get().getNow("none yet")));
            helper.getLevel().getServer().setWeatherParameters(6000, 0, false, false);
        });
    }

    /** Run on its own with -Ptests=voxelflow-gametest:*prove*, as the husk would frighten villagers in other tests. */
    @GameTest(maxTicks = 6000, skyAccess = true)
    public void monstersProveOnlyWarningsOfMonsters(GameTestHelper helper) {
        if (System.getProperty("fabric-api.gametest.filter") == null) {
            helper.succeed();
            return;
        }
        floor(helper);
        List<Villager> village = List.of(helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 1),
                helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 1, 1),
                helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 5, 1, 1));
        Villager speaker = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 3);
        village.getFirst().getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(helper.getLevel().dimension(),
                helper.absolutePos(new BlockPos(6, 1, 6))));
        helper.spawnWithNoFreeWill(EntityTypes.HUSK, 6, 1, 3);
        helper.getLevel().getServer().setWeatherParameters(6000, 0, false, false);
        VillagerDialogue dialogue = new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.SHELTER));
        AtomicInteger said = new AtomicInteger();
        helper.succeedWhen(() -> {
            pause();
            // Newer news replaces what is still going round, so the first gets time to reach everyone.
            if (said.get() < 2 && !helper.getLevel().isRaining() && helper.getTick() > 300 * said.get() + 100
                    && dialogue.talk(speaker, village.getFirst(), said.get() == 0 ? "A storm!" : "Zombies!") != null) {
                said.incrementAndGet();
            }
            for (Villager v : village) {
                List<String> known = Trust.experiences(v).stream().map(e -> e.warning().topic() + " " + e.wasTrue()).sorted().toList();
                helper.assertTrue(known.equals(List.of("MONSTER true", "STORM false")), "learned " + known);
            }
        });
    }

    /** Run on its own with -Ptests=voxelflow-gametest:*neighbour*, as others would hear the warning. */
    @GameTest(maxTicks = 6000, skyAccess = true)
    public void monstersNearANeighbourCount(GameTestHelper helper) {
        if (System.getProperty("fabric-api.gametest.filter") == null) {
            helper.succeed();
            return;
        }
        floor(helper);
        Villager told = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 1);
        Villager neighbour = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 9, 1, 1);
        Villager speaker = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 3);
        // Out of sight of the villager who was told, but not of its neighbour.
        helper.spawnWithNoFreeWill(EntityTypes.HUSK, 38, 1, 1);
        told.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(helper.getLevel().dimension(),
                helper.absolutePos(new BlockPos(6, 1, 6))));
        VillagerDialogue dialogue = new VillagerDialogue(helper.getLevel().getServer(), () -> always(Action.SHELTER));
        CompletableFuture<String> reply = dialogue.talk(speaker, told, "Zombies!");
        helper.succeedWhen(() -> {
            pause();
            helper.assertTrue(reply.isDone(), "no reply yet");
            for (Villager v : List.of(told, neighbour)) {
                List<Boolean> known = Trust.experiences(v).stream().map(e -> e.wasTrue()).toList();
                helper.assertTrue(known.equals(List.of(true)), "learned " + known);
            }
        });
    }

    @GameTest(maxTicks = 6000)
    public void villagersLearnWhatSomebodyLiesAbout(GameTestHelper helper) {
        if (!GpuRuntime.isAvailable()) {
            helper.succeed();
            return;
        }
        floor(helper);
        Villager villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 1);
        Villager liar = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 3);
        Villager stranger = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 1, 1);
        Trust trust = VoxelFlowMod.trust();
        for (int i = 0; i < 3; i++) {
            trust.remember(villager, Trust.warning(liar, Warning.Topic.STORM), false);
            trust.remember(villager, Trust.warning(liar, Warning.Topic.MONSTER), true);
        }
        helper.succeedWhen(() -> {
            pause();
            helper.assertTrue(trust.hasLearned(villager), "not trained yet");
            helper.assertTrue(!trust.believes(villager, Trust.warning(liar, Warning.Topic.STORM)), "believes the lie");
            helper.assertTrue(trust.believes(villager, Trust.warning(liar, Warning.Topic.MONSTER)), "doubts the truth");
            helper.assertTrue(trust.believes(villager, Trust.warning(stranger, Warning.Topic.STORM)), "doubts a stranger");
        });
    }

    /** Runs only with -Pmodel. */
    @GameTest(maxTicks = 10000)
    public void aRealModelUnderstandsFollowMe(GameTestHelper helper) {
        if (VoxelFlowMod.dialogue() == null) {
            helper.succeed();
            return;
        }
        floor(helper);
        obeys(helper, VoxelFlowMod.dialogue());
    }

    private static void obeys(GameTestHelper helper, VillagerDialogue dialogue) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 1, 1);
        Villager leader = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 6, 1, 6);
        CompletableFuture<String> reply = dialogue.talk(leader, villager, "Follow me");
        AtomicInteger near = new AtomicInteger();
        helper.succeedWhen(() -> {
            pause();
            helper.assertTrue(reply.isDone(), "no reply yet");
            boolean close = villager.distanceToSqr(leader) < 12;
            helper.assertTrue((close ? near.incrementAndGet() : near.getAndSet(0)) > 100, "not staying close");
            check(helper, reply.join(), null);
        });
    }

    private static void floor(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(x, 0, z, Blocks.STONE);
            }
        }
    }

    private static DialogueModel always(Action action) {
        return new DialogueModel() {
            @Override
            public String reply(String instructions, List<String> turns) {
                return turns.getLast();
            }

            @Override
            public Action decide(String message) {
                return action;
            }
        };
    }

    @GameTest(maxTicks = 6000, skyAccess = true)
    public void aStoryGrowsFromVillagerToVillagerAndComesBack(GameTestHelper helper) {
        floor(helper);
        Villager origin = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 1, 1);
        Villager first = helper.spawn(EntityTypes.VILLAGER, 2, 1, 1);
        for (int i = 0; i < 6; i++) {
            helper.spawn(EntityTypes.VILLAGER, 2 + i % 3 * 2, 1, 4 + i / 3 * 2);
        }
        VillagerDialogue dialogue = new VillagerDialogue(helper.getLevel().getServer(),
                () -> (instructions, turns) -> turns.getLast().replaceFirst("!*$", "") + "!".repeat(1 + (int) turns.getLast().chars().filter(c -> c == '!').count()));
        List<Rumours.Telling> told = new ArrayList<>();
        VoxelFlowMod.rumours().onTelling(told::add);
        VoxelFlowMod.rumours().start(dialogue, origin, first, "A frog");
        helper.succeedWhen(() -> {
            pause();
            helper.assertTrue(!told.isEmpty() && told.getLast().listener() == origin, "still going round: " + told.size());
            helper.assertTrue(told.getFirst().teller() == first, "started elsewhere");
            helper.assertTrue(told.getLast().text().equals("A frog" + "!".repeat(told.size())), told.getLast().text());
            helper.assertTrue(told.stream().map(Rumours.Telling::teller).distinct().count() == told.size(), "told twice");
            helper.assertTrue(told.size() == Gossip.RETELLINGS, "gave up after " + told.size());
        });
    }

    /** Runs only with -Pmodel, since it needs a GPU and a model file. */
    @GameTest(maxTicks = 10000)
    public void villagersTalkWithARealModel(GameTestHelper helper) {
        if (VoxelFlowMod.dialogue() == null) {
            helper.succeed();
            return;
        }
        answersThenRemembers(helper, VoxelFlowMod.dialogue(), null, null);
    }

    private static void answersThenRemembers(GameTestHelper helper, VillagerDialogue dialogue, String first, String second) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 2, 1, 2);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 4, 1, 2);
        CompletableFuture<String> reply = dialogue.talk(speaker, villager, "Hello, who are you?");
        helper.assertTrue(reply != null && !reply.isDone(), "talk should return at once");
        helper.assertTrue(dialogue.talk(speaker, villager, "And?") == null, "a thinking villager is busy");
        AtomicReference<CompletableFuture<String>> next = new AtomicReference<>();
        helper.succeedWhen(() -> {
            pause();
            helper.assertTrue(reply.isDone(), "no reply yet");
            if (next.get() == null) {
                check(helper, reply.join(), first);
                next.set(dialogue.talk(speaker, villager, "What is it like here?"));
            }
            helper.assertTrue(next.get() != null && next.get().isDone(), "no second reply yet");
            check(helper, next.get().join(), second);
        });
    }

    /** Test servers tick as fast as they can, but replies take real time. */
    private static void pause() {
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void check(GameTestHelper helper, String reply, String expected) {
        LoggerFactory.getLogger("voxelflow-test").info("Reply: {}", reply);
        helper.assertTrue(expected == null ? !reply.isBlank() : reply.equals(expected), "unexpected reply: " + reply);
    }

    /** Checks that the game's class loader does not get in the way of the GPU. */
    @GameTest
    public void largeMapsMatchTheCpu(GameTestHelper helper) {
        int size = 512;
        Terrain t = new Terrain(size, size);
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                if ((x * 31 + z * 17) % 7 != 0) {
                    t.setWalkable(x, z, 64 + (x / 5 + z / 9) % 2, 1 + (x + z) % 3);
                }
            }
        }
        t.addGoal(1, 0);
        try (FlowFieldSolver solver = FlowFieldSolvers.create(size, size)) {
            helper.assertTrue(GpuRuntime.isAvailable() != solver instanceof CpuFlowFieldSolver,
                    "wrong solver for this machine");
            FlowField expected = new CpuFlowFieldSolver().solve(t);
            FlowField actual = solver.solve(t);
            helper.assertTrue(Arrays.equals(expected.distance(), actual.distance())
                    && Arrays.equals(expected.direction(), actual.direction()), "solvers disagree");
        }
        helper.succeed();
    }
}
