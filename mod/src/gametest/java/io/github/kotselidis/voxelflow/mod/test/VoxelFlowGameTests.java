package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.CpuFlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.FlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import io.github.kotselidis.voxelflow.GpuRuntime;
import io.github.kotselidis.voxelflow.Terrain;
import io.github.kotselidis.voxelflow.mod.Crowd;
import io.github.kotselidis.voxelflow.mod.VillagerDialogue;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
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
