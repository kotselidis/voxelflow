package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public class UpdraftGameTests {
    private static Villager villager(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(x, 0, z, Blocks.STONE);
            }
        }
        return helper.spawn(EntityTypes.VILLAGER, new BlockPos(4, 1, 4));
    }

    @GameTest(maxTicks = 500, skyAccess = true)
    public void caughtVillagersComeDownUnharmed(GameTestHelper helper) {
        Villager villager = villager(helper);
        Updraft updraft = new Updraft();
        Vec3 at = villager.position();
        updraft.lift(villager, at.x, at.z);
        double[] highest = {at.y};
        helper.onEachTick(() -> {
            updraft.tick(helper.getLevel().getGameTime(), at.x, at.z);
            highest[0] = Math.max(highest[0], villager.getY());
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(updraft.caught() == 1, "not caught");
            helper.assertTrue(highest[0] > at.y + 8, "only rose to " + (highest[0] - at.y));
            helper.assertTrue(!updraft.holds(villager), "still in the air");
            helper.assertTrue(villager.isAlive() && villager.getHealth() == villager.getMaxHealth(), "was hurt");
        });
    }

    @GameTest(skyAccess = true)
    public void onlyRealRoofsAreShelter(GameTestHelper helper) {
        Villager villager = villager(helper);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(Escape.isOutdoors(villager), "under the sky");
            cover(helper, Blocks.CHERRY_LEAVES);
            helper.assertTrue(Escape.isOutdoors(villager), "under a tree");
            cover(helper, Blocks.OAK_PLANKS);
            helper.assertTrue(!Escape.isOutdoors(villager), "under a roof");
            helper.succeed();
        });
    }

    private static void cover(GameTestHelper helper, Block block) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                helper.setBlock(x, 5, z, block);
            }
        }
    }
}
