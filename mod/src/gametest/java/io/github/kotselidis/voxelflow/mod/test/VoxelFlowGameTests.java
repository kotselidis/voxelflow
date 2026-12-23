package io.github.kotselidis.voxelflow.mod.test;

import io.github.kotselidis.voxelflow.CpuFlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.FlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import io.github.kotselidis.voxelflow.Terrain;
import io.github.kotselidis.voxelflow.mod.Crowd;
import io.github.kotselidis.voxelflow.mod.VoxelFlowMod;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Blocks;

import java.util.Arrays;
import java.util.List;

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
            helper.assertTrue(FlowFieldSolvers.gpuAvailable() != solver instanceof CpuFlowFieldSolver,
                    "wrong solver for this machine");
            FlowField expected = new CpuFlowFieldSolver().solve(t);
            FlowField actual = solver.solve(t);
            helper.assertTrue(Arrays.equals(expected.distance(), actual.distance())
                    && Arrays.equals(expected.direction(), actual.direction()), "solvers disagree");
        }
        helper.succeed();
    }
}
