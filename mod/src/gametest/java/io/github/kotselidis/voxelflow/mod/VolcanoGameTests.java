package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.VolcanoShape;
import io.github.kotselidis.voxelflow.dialogue.Wish;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Each volcano rises far away from the other tests, as it is bigger than what they stand on. */
public class VolcanoGameTests {
    private static final int HALF = 21;
    /** Everything within this is compared. */
    private static final int AROUND = 60;
    private static final int DEEP = 4;
    private static final int TALL = 50;

    private static final class Place {
        private final ServerLevel level;
        private final BlockPos centre;
        private final BlockState[] before;
        private final Volcano volcano;
        private final ExecutorService executor = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory());

        Place(GameTestHelper helper, int far, Wish.Mood mood) {
            level = helper.getLevel();
            for (int z = -9; z <= 9; z++) {
                for (int x = -9; x <= 9; x++) {
                    level.setChunkForced((far >> 4) + x, (far >> 4) + z, true);
                    level.getChunk((far >> 4) + x, (far >> 4) + z);
                }
            }
            // Well above the ground of the test world.
            int y = 100;
            for (BlockPos p : BlockPos.betweenClosed(far - AROUND, y - DEEP, far - AROUND, far + AROUND, y, far + AROUND)) {
                level.setBlock(p, (p.getY() == y ? Blocks.GRASS_BLOCK : Blocks.DIRT).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            centre = new BlockPos(far, y, far);
            // The world of an earlier run may still be there.
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(-AROUND, 1, -AROUND), centre.offset(AROUND, TALL, AROUND))) {
                if (!level.getBlockState(p).isAir()) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
                }
            }
            // A tree with a nest where it rises, a flower, and a hut where the lava goes.
            for (int i = 1; i < 6; i++) {
                level.setBlock(centre.offset(5, i, 5), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(3, 5, 3), centre.offset(7, 6, 7))) {
                if (level.getBlockState(p).isAir()) {
                    level.setBlock(p, Blocks.OAK_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true), Block.UPDATE_CLIENTS);
                }
            }
            level.setBlock(centre.offset(6, 3, 5), Blocks.BEE_NEST.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(centre.offset(-3, 1, 2), Blocks.POPPY.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(24, 1, -2), centre.offset(28, 4, 2))) {
                level.setBlock(p, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            // Grass below solid blocks would dry up by itself.
            level.setBlock(centre.offset(5, 0, 5), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(24, 0, -2), centre.offset(28, 0, 2))) {
                level.setBlock(p, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            before = snapshot();
            try {
                volcano = new Volcano(level, centre, new Site(level, centre, HALF, HALF), HALF, new VolcanoShape(17, 16, 4, 0, 3), mood, 40, 3, executor);
                VoxelFlowMod.volcanoes().guard(volcano);
            } catch (Site.Unsuitable e) {
                throw helper.assertionException("refused: " + e.getMessage());
            }
        }

        private BlockState[] snapshot() {
            int side = 2 * AROUND + 1;
            BlockState[] all = new BlockState[side * side * (DEEP + TALL)];
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < all.length; i++) {
                all[i] = level.getBlockState(at(i, p));
            }
            return all;
        }

        private BlockPos at(int i, BlockPos.MutableBlockPos p) {
            int side = 2 * AROUND + 1;
            return p.set(centre.getX() - AROUND + i % side, centre.getY() - DEEP + i / (side * side), centre.getZ() - AROUND + i / side % side);
        }

        void checkRestored(GameTestHelper helper) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < before.length; i++) {
                BlockState now = level.getBlockState(at(i, p));
                // Leaves measure by themselves how far away the trunk is.
                boolean isSame = now == before[i] || now.is(Blocks.OAK_LEAVES) && before[i].is(Blocks.OAK_LEAVES);
                helper.assertTrue(isSame, now + " instead of " + before[i] + " at " + p.subtract(centre));
            }
            helper.assertTrue(level.getBlockEntity(centre.offset(6, 3, 5)) instanceof BeehiveBlockEntity, "the nest is empty");
        }

        void checkHut(GameTestHelper helper) {
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(24, 1, -2), centre.offset(28, 4, 2))) {
                helper.assertTrue(level.getBlockState(p).is(Blocks.OAK_PLANKS), "the hut is damaged");
            }
        }

        int lava(int from) {
            int n = 0;
            for (BlockPos p : BlockPos.betweenClosed(centre.offset(-AROUND, 1, -AROUND), centre.offset(AROUND, 25, AROUND))) {
                n += level.getBlockState(p).is(Blocks.LAVA) && Math.hypot(p.getX() - centre.getX(), p.getZ() - centre.getZ()) >= from ? 1 : 0;
            }
            return n;
        }

        void leave() {
            executor.shutdown();
            for (int z = -9; z <= 9; z++) {
                for (int x = -9; x <= 9; x++) {
                    level.setChunkForced((centre.getX() >> 4) + x, (centre.getZ() >> 4) + z, false);
                }
            }
        }
    }

    @GameTest(maxTicks = 1200)
    public void everythingIsAsBeforeOnceAVolcanoIsUndone(GameTestHelper helper) {
        Place place = new Place(helper, 4000, Wish.Mood.ERUPTING);
        helper.onEachTick(place.volcano::tick);
        helper.runAtTickTime(60, () -> {
            int top = place.level.getHeight(Heightmap.Types.WORLD_SURFACE, place.centre.getX() + 5, place.centre.getZ()) - place.centre.getY();
            helper.assertTrue(top > 10, "it is only " + top + " high");
        });
        // The lava takes its time, while a test server does not.
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(place.lava(18) > 60, "only " + place.lava(18) + " blocks of lava have come down"))
                .thenExecute(() -> {
                    place.checkHut(helper);
                    place.volcano.undo();
                })
                .thenWaitUntil(() -> helper.assertTrue(place.volcano.phase() == Volcano.Phase.GONE, "still there"))
                .thenExecute(() -> {
                    place.checkRestored(helper);
                    place.leave();
                })
                .thenSucceed();
    }

    @GameTest(maxTicks = 4000)
    public void lavaGoesColdExceptInTheCrater(GameTestHelper helper) {
        Place place = new Place(helper, 6000, Wish.Mood.ERUPTING);
        helper.onEachTick(place.volcano::tick);
        helper.succeedWhen(() -> {
            helper.assertTrue(place.volcano.phase() == Volcano.Phase.RESTING, "it still erupts");
            helper.assertTrue(place.lava(5) == 0, "there is lava outside the crater");
            helper.assertTrue(place.lava(0) > 0, "the crater is empty");
            place.checkHut(helper);
            place.volcano.close();
            helper.assertTrue(place.lava(0) == 0, "lava is left behind");
            place.leave();
        });
    }

    @GameTest(maxTicks = 200)
    public void aSleepingVolcanoHasNoLava(GameTestHelper helper) {
        Place place = new Place(helper, 8000, Wish.Mood.SLEEPING);
        helper.onEachTick(place.volcano::tick);
        helper.runAtTickTime(100, () -> {
            helper.assertTrue(place.volcano.phase() == Volcano.Phase.RESTING && place.lava(0) == 0 && place.volcano.hazard() == null, "it is awake");
            place.leave();
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 1200)
    public void aSmokingVolcanoCanBeWokenOnce(GameTestHelper helper) {
        Place place = new Place(helper, 10000, Wish.Mood.SMOKING);
        helper.onEachTick(place.volcano::tick);
        helper.startSequence().thenWaitUntil(() -> helper.assertTrue(place.volcano.phase() == Volcano.Phase.RESTING, "it still grows"))
                .thenExecute(() -> {
                    helper.assertTrue(place.lava(0) == 0, "there is lava already");
                    helper.assertTrue(place.volcano.awaken(), "it sleeps on");
                    helper.assertFalse(place.volcano.awaken(), "it erupts twice");
                })
                .thenWaitUntil(() -> helper.assertTrue(place.lava(18) > 60, "only " + place.lava(18) + " blocks of lava have come down"))
                .thenExecute(place.volcano::undo)
                .thenWaitUntil(() -> helper.assertTrue(place.volcano.phase() == Volcano.Phase.GONE, "still there"))
                .thenExecute(() -> {
                    place.checkRestored(helper);
                    place.leave();
                })
                .thenSucceed();
    }

    @GameTest
    public void noGameCanAskForMoreThanIsAllowed(GameTestHelper helper) {
        for (int height : new int[]{Integer.MIN_VALUE, -1, 0, 10, 23, 48, 5000, Integer.MAX_VALUE}) {
            int h = Shaping.height(height);
            helper.assertTrue(h >= Shaping.LEAST_HEIGHT && h <= Shaping.MOST_HEIGHT, "height " + h);
            for (int radius : new int[]{Integer.MIN_VALUE, 0, 12, 45, Integer.MAX_VALUE}) {
                int r = Shaping.radius(radius, h);
                helper.assertTrue(r >= Shaping.LEAST_RADIUS && r <= Shaping.MOST_RADIUS && Shaping.crater(r) < h, "radius " + r + " for a height of " + h);
            }
        }
        helper.succeed();
    }
}
