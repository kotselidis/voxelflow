package io.github.kotselidis.voxelflow.mod.test;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Finds and prepares a place for the demo village in a natural landscape. */
final class Scenery {
    /** Half the size of the level ground the village needs. */
    private static final int HALF_WIDTH = 46;
    private static final int HALF_DEPTH = 38;
    /** How far the level ground takes to become natural again. */
    private static final int SLOPE = 26;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private Scenery() {
    }

    /** The surface block, below any tree or plant. */
    static BlockPos ground(ServerLevel level, int x, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x,
                level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), z);
        while (p.getY() > level.getMinY() && !isGround(level.getBlockState(p))) {
            p.move(0, -1, 0);
        }
        return p.immutable();
    }

    private static boolean isGround(BlockState s) {
        return s.isSolidRender() && !s.is(BlockTags.LOGS) && !s.is(BlockTags.LEAVES) || !s.getFluidState().isEmpty();
    }

    /** The most level dry place within {@code reach} blocks of {@code from} that has higher land around it. */
    static BlockPos findSite(ServerLevel level, BlockPos from, int reach) {
        BlockPos best = null;
        double least = Double.MAX_VALUE;
        for (int dz = -reach; dz <= reach; dz += 16) {
            for (int dx = -reach; dx <= reach; dx += 16) {
                double inside = 0;
                double outside = 0;
                double squares = 0;
                int n = 0;
                int around = 0;
                boolean dry = true;
                for (int z = -112; z <= 112 && dry; z += 14) {
                    for (int x = -112; x <= 112; x += 14) {
                        BlockPos p = ground(level, from.getX() + dx + x, from.getZ() + dz + z);
                        boolean near = Math.abs(x) <= HALF_WIDTH + 10 && Math.abs(z) <= HALF_DEPTH + 10;
                        if (near) {
                            dry &= level.getFluidState(p).isEmpty();
                            inside += p.getY();
                            squares += p.getY() * p.getY();
                            n++;
                        } else {
                            outside += p.getY();
                            around++;
                        }
                    }
                }
                if (!dry) {
                    continue;
                }
                double mean = inside / n;
                double rough = Math.sqrt(Math.max(0, squares / n - mean * mean));
                double score = rough - 0.35 * Math.min(20, outside / around - mean);
                if (score < least) {
                    least = score;
                    best = new BlockPos(from.getX() + dx, (int) Math.round(mean), from.getZ() + dz);
                }
            }
        }
        ClientScene.LOGGER.info("Village site: {} with score {}", best, least);
        return best;
    }

    /** Levels the ground around {@code site} and lets it run out gently into the landscape. */
    static void level(ServerLevel level, BlockPos site) {
        for (int z = -HALF_DEPTH - SLOPE; z <= HALF_DEPTH + SLOPE; z++) {
            for (int x = -HALF_WIDTH - SLOPE; x <= HALF_WIDTH + SLOPE; x++) {
                double outX = Math.max(0, Math.abs(x) - HALF_WIDTH);
                double outZ = Math.max(0, Math.abs(z) - HALF_DEPTH);
                double t = Math.min(1, Math.hypot(outX, outZ) / SLOPE);
                if (t >= 1) {
                    continue;
                }
                BlockPos natural = ground(level, site.getX() + x, site.getZ() + z);
                int target = (int) Math.round(site.getY() + (natural.getY() - site.getY()) * t * t * (3 - 2 * t));
                int top = Math.max(level.getHeight(Heightmap.Types.WORLD_SURFACE, natural.getX(), natural.getZ()), target);
                for (int y = top + 1; y > target; y--) {
                    level.setBlock(natural.atY(y), Blocks.AIR.defaultBlockState(), FLAGS);
                }
                level.setBlock(natural.atY(target), Blocks.GRASS_BLOCK.defaultBlockState(), FLAGS);
                for (int y = target - 1; y >= Math.min(natural.getY(), target - 3); y--) {
                    level.setBlock(natural.atY(y), Blocks.DIRT.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    /** Flowers, grass and smoking chimneys. */
    static void decorate(ServerLevel level, BlockPos site) {
        RandomSource random = RandomSource.create(7);
        Block[] flowers = {Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY, Blocks.AZURE_BLUET};
        for (int z = -HALF_DEPTH - SLOPE; z <= HALF_DEPTH + SLOPE; z++) {
            for (int x = -HALF_WIDTH - SLOPE; x <= HALF_WIDTH + SLOPE; x++) {
                BlockPos g = ground(level, site.getX() + x, site.getZ() + z);
                if (!level.getBlockState(g).is(Blocks.GRASS_BLOCK) || !level.getBlockState(g.above()).isAir()) {
                    continue;
                }
                double patch = Math.sin(x * 0.31) * Math.cos(z * 0.27);
                if (random.nextFloat() < (patch > 0.45 ? 0.22 : 0.02)) {
                    Block flower = flowers[Math.floorMod(x / 9 + z / 7, flowers.length)];
                    level.setBlock(g.above(), flower.defaultBlockState(), FLAGS);
                } else if (random.nextFloat() < 0.16) {
                    level.setBlock(g.above(), Blocks.SHORT_GRASS.defaultBlockState(), FLAGS);
                }
            }
        }
        for (int x : new int[]{-28, -14, 0, 14, 28}) {
            for (int z : new int[]{-22, 22}) {
                for (int y = 6; y <= 8; y++) {
                    level.setBlock(site.offset(x + 3, y, z), Blocks.BRICKS.defaultBlockState(), FLAGS);
                }
                level.setBlock(site.offset(x + 3, 9, z), Blocks.CAMPFIRE.defaultBlockState(), FLAGS);
            }
        }
    }
}
