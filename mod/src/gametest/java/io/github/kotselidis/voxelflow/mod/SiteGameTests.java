package io.github.kotselidis.voxelflow.mod;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;

public class SiteGameTests {
    private static final int HALF = 3;

    /** A cliff, too steep for anyone to walk up. */
    private static BlockPos cliff(GameTestHelper helper) {
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                for (int y = 0; y <= (x < 4 ? 1 : 6); y++) {
                    helper.setBlock(x, y, z, Blocks.DIRT);
                }
            }
        }
        return helper.absolutePos(new BlockPos(3, 0, 3));
    }

    @GameTest(skyAccess = true)
    public void groundAroundABuildingCanBeWalked(GameTestHelper helper) {
        BlockPos centre = cliff(helper);
        try {
            Site site = new Site(helper.getLevel(), centre, HALF, HALF);
            helper.assertTrue(site.height(-3, 0) == centre.getY() + 1 && site.height(3, 0) == centre.getY() + 6, "read wrongly");
            site.fix(-3, -3, 0, 3, centre.getY() + 2);
            site.shape();
            for (int z = -HALF; z <= HALF; z++) {
                for (int x = -HALF; x < HALF; x++) {
                    helper.assertTrue(Math.abs(site.height(x, z) - site.height(x + 1, z)) <= 1, "too steep at " + x + " " + z);
                    BlockPos p = new BlockPos(centre.getX() + x, site.height(x, z), centre.getZ() + z);
                    helper.assertTrue(helper.getLevel().getBlockState(p).is(Blocks.DIRT)
                            && helper.getLevel().getBlockState(p.above()).isAir(), "the world is not as planned at " + x + " " + z);
                }
            }
        } catch (Site.Unsuitable e) {
            throw helper.assertionException("refused: " + e.getMessage());
        }
        helper.succeed();
    }

    @GameTest(skyAccess = true)
    public void nothingIsBuiltOverSomeonesWork(GameTestHelper helper) {
        BlockPos centre = cliff(helper);
        helper.setBlock(1, 2, 1, Blocks.OAK_PLANKS);
        try {
            new Site(helper.getLevel(), centre, HALF, HALF);
        } catch (Site.Unsuitable e) {
            helper.assertTrue(e.getMessage().startsWith("Oak Planks"), e.getMessage());
            helper.succeed();
            return;
        }
        throw helper.assertionException("should have refused");
    }
}
