package io.github.kotselidis.voxelflow.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Natural ground that is about to be built on. Parts of it are given a height of their own; the land around them
 * is graded so that it never rises or falls by more than one block per step, which every mob can walk.
 */
final class Site {
    static final class Unsuitable extends Exception {
        Unsuitable(String reason) {
            super(reason);
        }
    }

    /** More digging or filling than this would leave a scar rather than a terrace. */
    private static final int MOST_CHANGE = 16;
    private static final int FREE = Integer.MIN_VALUE;
    /** Trees this close to a building are felled. */
    private static final int CLEARING = 3;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final ServerLevel level;
    private final BlockPos centre;
    private final int halfWidth;
    private final int halfDepth;
    private final int width;
    private final int depth;
    private final int[] natural;
    private final int[] top;
    private final int[] fixed;
    private int[] height;

    /** Looks at the land without changing it. */
    Site(ServerLevel level, BlockPos centre, int halfWidth, int halfDepth) throws Unsuitable {
        this.level = level;
        this.centre = centre;
        this.halfWidth = halfWidth;
        this.halfDepth = halfDepth;
        width = 2 * halfWidth + 1;
        depth = 2 * halfDepth + 1;
        natural = new int[width * depth];
        top = new int[width * depth];
        fixed = new int[width * depth];
        Arrays.fill(fixed, FREE);
        for (int z = -halfDepth; z <= halfDepth; z++) {
            for (int x = -halfWidth; x <= halfWidth; x++) {
                survey(x, z);
            }
        }
        height = natural.clone();
    }

    private void survey(int x, int z) throws Unsuitable {
        int wx = centre.getX() + x;
        int wz = centre.getZ() + z;
        Shaping.Ground ground = ground(level, wx, wz);
        if (ground.problem() != null) {
            throw new Unsuitable(ground.problem());
        }
        top[index(x, z)] = level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz) - 1;
        natural[index(x, z)] = ground.y();
    }

    static Shaping.Ground ground(Level level, int wx, int wz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
        if (chunk == null) {
            return new Shaping.Ground(level.getMinY(), "the land around is not loaded yet");
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(wx,
                chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15), wz);
        while (p.getY() > level.getMinY()) {
            BlockState state = chunk.getBlockState(p);
            if (!state.getFluidState().isEmpty()) {
                return new Shaping.Ground(p.getY(), "there is water in the way");
            }
            if (isGround(state)) {
                break;
            }
            if (!isPlant(state)) {
                return new Shaping.Ground(p.getY(), state.getBlock().getName().getString() + " is in the way at "
                        + p.getX() + " " + p.getY() + " " + p.getZ());
            }
            p.move(0, -1, 0);
        }
        return new Shaping.Ground(p.getY(), null);
    }

    private static boolean isGround(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.GRASS_BLOCKS) || s.is(BlockTags.SUBSTRATE_OVERWORLD)
                || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SAND) || s.is(BlockTags.BADLANDS_TERRACOTTA)
                || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.SANDSTONE) || s.is(Blocks.CALCITE);
    }

    /** Whatever may give way: air, plants and trees. */
    static boolean isPlant(BlockState s) {
        return s.isAir() || s.canBeReplaced() || isTree(s) || s.is(BlockTags.FLOWERS) || s.is(BlockTags.SAPLINGS)
                || s.is(BlockTags.SNOW) || s.is(Blocks.BEE_NEST) || s.is(Blocks.BROWN_MUSHROOM) || s.is(Blocks.RED_MUSHROOM);
    }

    private static boolean isTree(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES);
    }

    private int index(int x, int z) {
        return (z + halfDepth) * width + x + halfWidth;
    }

    /** The y of the ground block, as it is or, once {@link #shape} has run, as it will be. */
    int height(int x, int z) {
        return height[index(x, z)];
    }

    /** The middle height of the land in a rectangle. */
    int median(int fromX, int fromZ, int toX, int toZ) {
        int[] all = new int[(toX - fromX + 1) * (toZ - fromZ + 1)];
        int n = 0;
        for (int z = fromZ; z <= toZ; z++) {
            for (int x = fromX; x <= toX; x++) {
                all[n++] = natural[index(x, z)];
            }
        }
        Arrays.sort(all);
        return all[n / 2];
    }

    /** Gives a rectangle its height, except where it already has one. */
    void fix(int fromX, int fromZ, int toX, int toZ, int y) {
        for (int z = fromZ; z <= toZ; z++) {
            for (int x = fromX; x <= toX; x++) {
                if (fixed[index(x, z)] == FREE) {
                    fixed[index(x, z)] = y;
                }
            }
        }
    }

    /** Works out the ground between the fixed parts and then changes the world to match. */
    void shape() throws Unsuitable {
        int[] highest = new int[fixed.length];
        int[] lowest = new int[fixed.length];
        int[] near = new int[fixed.length];
        for (int i = 0; i < fixed.length; i++) {
            boolean free = fixed[i] == FREE;
            highest[i] = free ? 1 << 20 : fixed[i];
            lowest[i] = free ? -(1 << 20) : fixed[i];
            near[i] = free ? 1 << 20 : 0;
        }
        spread(highest);
        spread(near);
        for (int i = 0; i < lowest.length; i++) {
            lowest[i] = -lowest[i];
        }
        spread(lowest);
        int[] planned = new int[fixed.length];
        for (int i = 0; i < fixed.length; i++) {
            planned[i] = fixed[i] != FREE ? fixed[i] : Math.max(-lowest[i], Math.min(natural[i], highest[i]));
            if (Math.abs(planned[i] - natural[i]) > MOST_CHANGE) {
                throw new Unsuitable("the land is too steep");
            }
        }
        height = planned;
        clear(near);
        for (int z = -halfDepth; z <= halfDepth; z++) {
            for (int x = -halfWidth; x <= halfWidth; x++) {
                grade(x, z);
            }
        }
    }

    /** Lowers every value to at most one more than its neighbours', in two sweeps. */
    private void spread(int[] v) {
        for (int z = 0; z < depth; z++) {
            for (int x = 0; x < width; x++) {
                int i = z * width + x;
                if (x > 0) {
                    v[i] = Math.min(v[i], v[i - 1] + 1);
                }
                for (int dx = -1; dx <= 1 && z > 0; dx++) {
                    if (x + dx >= 0 && x + dx < width) {
                        v[i] = Math.min(v[i], v[i - width + dx] + 1);
                    }
                }
            }
        }
        for (int z = depth - 1; z >= 0; z--) {
            for (int x = width - 1; x >= 0; x--) {
                int i = z * width + x;
                if (x < width - 1) {
                    v[i] = Math.min(v[i], v[i + 1] + 1);
                }
                for (int dx = -1; dx <= 1 && z < depth - 1; dx++) {
                    if (x + dx >= 0 && x + dx < width) {
                        v[i] = Math.min(v[i], v[i + width + dx] + 1);
                    }
                }
            }
        }
    }

    /** Removes the plants where the ground changes, along with the whole of every tree that stood there. */
    private void clear(int[] near) {
        Set<BlockPos> felled = new HashSet<>();
        for (int z = -halfDepth; z <= halfDepth; z++) {
            for (int x = -halfWidth; x <= halfWidth; x++) {
                int i = index(x, z);
                if (near[i] > CLEARING && height[i] == natural[i]) {
                    continue;
                }
                for (int y = top[i]; y > natural[i]; y--) {
                    BlockPos p = at(x, y, z);
                    if (level.getBlockState(p).is(BlockTags.LOGS)) {
                        fell(p, felled);
                    }
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
        }
        for (BlockPos log : felled) {
            for (BlockPos p : BlockPos.betweenClosed(log.offset(-5, -3, -5), log.offset(5, 5, 5))) {
                if (level.getBlockState(p).is(BlockTags.LEAVES) && !hasTrunk(level, p)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS);
                }
            }
        }
    }

    private void fell(BlockPos log, Set<BlockPos> felled) {
        Deque<BlockPos> next = new ArrayDeque<>();
        next.add(log.immutable());
        while (!next.isEmpty()) {
            BlockPos at = next.remove();
            if (!felled.add(at)) {
                continue;
            }
            for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1))) {
                if (level.getBlockState(p).is(BlockTags.LOGS)) {
                    next.add(p.immutable());
                }
            }
            level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    static boolean hasTrunk(ServerLevel level, BlockPos leaf) {
        for (BlockPos p : BlockPos.betweenClosed(leaf.offset(-4, -4, -4), leaf.offset(4, 2, 4))) {
            if (level.getBlockState(p).is(BlockTags.LOGS)) {
                return true;
            }
        }
        return false;
    }

    private void grade(int x, int z) {
        int i = index(x, z);
        int from = natural[i];
        int to = height[i];
        if (from == to) {
            return;
        }
        BlockState surface = level.getBlockState(at(x, from, z));
        for (int y = from; y > to; y--) {
            level.setBlock(at(x, y, z), Blocks.AIR.defaultBlockState(), FLAGS);
        }
        for (int y = from; y < to; y++) {
            level.setBlock(at(x, y, z), Blocks.DIRT.defaultBlockState(), FLAGS);
        }
        level.setBlock(at(x, to, z), surface, FLAGS);
    }

    private BlockPos at(int x, int y, int z) {
        return new BlockPos(centre.getX() + x, y, centre.getZ() + z);
    }
}
