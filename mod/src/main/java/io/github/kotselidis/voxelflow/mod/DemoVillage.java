package io.github.kotselidis.voxelflow.mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/** Ten houses around a square, with fifty villagers who each have a bed. */
final class DemoVillage {
    static final int WIDTH = 80;
    static final int DEPTH = 64;
    private static final int[] HOUSE_X = {-28, -14, 0, 14, 28};
    private static final int HOUSE_Z = 22;
    private static final int BEDS = 5;
    private static final List<ResourceKey<VillagerProfession>> TRADES = List.of(
            VillagerProfession.FARMER, VillagerProfession.LIBRARIAN, VillagerProfession.BUTCHER,
            VillagerProfession.CLERIC, VillagerProfession.MASON, VillagerProfession.SHEPHERD,
            VillagerProfession.FISHERMAN, VillagerProfession.TOOLSMITH, VillagerProfession.CARTOGRAPHER,
            VillagerProfession.LEATHERWORKER);

    private final ServerLevel level;
    private final BlockPos ground;
    private final List<BlockPos> beds = new ArrayList<>();

    private DemoVillage(ServerLevel level, BlockPos ground) {
        this.level = level;
        this.ground = ground;
    }

    /** Builds only on flat, empty ground, so that it never damages anything. Returns false otherwise. */
    static boolean build(ServerLevel level, BlockPos centre) {
        Integer top = flatGround(level, centre);
        if (top == null) {
            return false;
        }
        DemoVillage village = new DemoVillage(level, new BlockPos(centre.getX(), top, centre.getZ()));
        village.square();
        for (int i = 0; i < HOUSE_X.length; i++) {
            village.house(HOUSE_X[i], -HOUSE_Z, 1, i);
            village.house(HOUSE_X[i], HOUSE_Z, -1, i + HOUSE_X.length);
        }
        village.church(-34);
        village.villagers();
        return true;
    }

    private static Integer flatGround(ServerLevel level, BlockPos centre) {
        Integer top = null;
        for (int z = -DEPTH / 2; z < DEPTH / 2; z++) {
            for (int x = -WIDTH / 2; x < WIDTH / 2; x++) {
                int wx = centre.getX() + x;
                int wz = centre.getZ() + z;
                LevelChunk chunk = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
                if (chunk == null) {
                    return null;
                }
                int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15);
                int solid = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, wx & 15, wz & 15);
                if (surface != solid || top != null && top != surface) {
                    return null;
                }
                top = surface;
            }
        }
        return top;
    }

    /** {@code y} counts from the ground block, so 1 is the first block above it. */
    private void set(int x, int y, int z, BlockState state) {
        level.setBlock(ground.offset(x, y, z), state, Block.UPDATE_CLIENTS);
    }

    private void set(int x, int y, int z, Block block) {
        set(x, y, z, block.defaultBlockState());
    }

    private void square() {
        for (int z = -9; z <= 9; z++) {
            for (int x = -13; x <= 13; x++) {
                int edge = Math.max(Math.abs(x) - 4, Math.abs(z));
                if (edge <= 9) {
                    set(x, 0, z, (x * 7 + z * 13 & 3) == 0 ? Blocks.STONE_BRICKS : Blocks.COBBLESTONE);
                }
            }
        }
        for (int x = -30; x <= 32; x++) {
            for (int z = -1; z <= 1; z++) {
                if (Math.abs(x) > 13) {
                    set(x, 0, z, Blocks.DIRT_PATH);
                }
            }
        }
        for (int x : new int[]{-10, 10}) {
            for (int z : new int[]{-7, 7}) {
                set(x, 1, z, Blocks.OAK_LOG);
                set(x, 2, z, Blocks.OAK_LOG);
                set(x, 3, z, Blocks.LANTERN);
            }
        }
        for (int x : new int[]{-7, 5}) {
            stall(x, -5);
            stall(x, 5);
        }
    }

    private void stall(int x, int z) {
        for (int dx = 0; dx < 3; dx++) {
            set(x + dx, 1, z, Blocks.OAK_PLANKS);
            set(x + dx, 3, z, Blocks.OAK_PLANKS);
        }
        set(x, 2, z, Blocks.OAK_LOG);
        set(x + 2, 2, z, Blocks.OAK_LOG);
    }

    /** @param front the direction of the door along z, towards the square */
    private void house(int cx, int cz, int front, int number) {
        for (int z = -4; z <= 4; z++) {
            for (int x = -4; x <= 4; x++) {
                boolean wallX = Math.abs(x) == 4;
                boolean wallZ = Math.abs(z) == 4;
                set(cx + x, 0, cz + z, Blocks.OAK_PLANKS);
                for (int y = 1; y <= 3; y++) {
                    if (wallX && wallZ) {
                        set(cx + x, y, cz + z, Blocks.OAK_LOG);
                    } else if (wallX || wallZ) {
                        boolean door = z == 4 * front && x == 0 && y < 3;
                        boolean window = y == 2 && (wallX ? z == 0 : Math.abs(x) == 2);
                        if (!door) {
                            set(cx + x, y, cz + z, window ? Blocks.GLASS
                                    : y == 1 ? Blocks.COBBLESTONE : Blocks.OAK_PLANKS);
                        }
                    }
                }
                for (int layer = 0; layer < 5; layer++) {
                    int rim = 4 - layer;
                    if (Math.max(Math.abs(x), Math.abs(z)) == rim || layer == 0) {
                        set(cx + x, 4 + (Math.max(Math.abs(x), Math.abs(z)) == rim ? layer : 0), cz + z,
                                number % 2 == 0 ? Blocks.BRICKS : Blocks.DARK_OAK_PLANKS);
                    }
                }
            }
        }
        set(cx, 3, cz, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        Block bed = Blocks.BED.pick(DyeColor.values()[number]);
        // Heads against the back wall, feet towards the door.
        BlockState state = bed.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, front > 0 ? Direction.NORTH : Direction.SOUTH);
        for (int i = 0; i < BEDS; i++) {
            int x = cx + i - BEDS / 2;
            set(x, 1, cz - 2 * front, state.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
            set(x, 1, cz - 3 * front, state.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
            beds.add(ground.offset(x, 1, cz - 3 * front));
        }
        for (int z = cz + 5 * front; Math.abs(z) > 1; z -= Integer.signum(z)) {
            if (Math.abs(z) > 9 || Math.abs(cx) > 13) {
                set(cx, 0, z, Blocks.DIRT_PATH);
            }
        }
    }

    private void church(int cx) {
        for (int z = -4; z <= 4; z++) {
            for (int x = -4; x <= 4; x++) {
                int rim = Math.max(Math.abs(x), Math.abs(z));
                set(cx + x, 0, z, Blocks.STONE_BRICKS);
                boolean tower = rim <= 2;
                for (int y = 1; y <= (tower ? 12 : 5); y++) {
                    boolean door = x == 4 && Math.abs(z) <= 1 && y <= 3;
                    boolean window = y >= 2 && y <= 4 && rim == 4 && (Math.abs(x) == 2 || Math.abs(z) == 2);
                    boolean belfry = tower && y >= 9 && y <= 10 && (x == 0 || z == 0);
                    boolean shell = rim == 4 || tower && rim == 2 && y > 5;
                    if (shell && !door && !belfry) {
                        set(cx + x, y, z, window ? Blocks.GLASS : Blocks.STONE_BRICKS);
                    }
                }
                set(cx + x, tower ? 13 : 6, z, Blocks.DARK_OAK_PLANKS);
            }
        }
        set(cx, 5, 0, Blocks.LANTERN.defaultBlockState());
        set(cx, 4, 0, Blocks.STONE_BRICKS);
    }

    private void villagers() {
        for (int i = 0; i < beds.size(); i++) {
            // A sunflower spiral spreads them evenly over the square and around it.
            double radius = 2.5 + 1.9 * Math.sqrt(i);
            double angle = i * 2.39996;
            BlockPos spot = free(ground.offset((int) (radius * Math.cos(angle)), 1, (int) (radius * Math.sin(angle))));
            Villager villager = EntityTypes.VILLAGER.spawn(level, spot, EntitySpawnReason.COMMAND);
            if (villager == null) {
                continue;
            }
            villager.setVillagerData(villager.getVillagerData()
                    .withProfession(level.registryAccess(), TRADES.get(i % TRADES.size())));
            villager.setVillagerXp(1);
            villager.setPersistenceRequired();
            villager.getBrain().setMemory(MemoryModuleType.HOME, GlobalPos.of(level.dimension(), beds.get(i)));
        }
    }

    private BlockPos free(BlockPos spot) {
        while (!level.getBlockState(spot).isAir() || !level.getBlockState(spot.above()).isAir()) {
            spot = spot.east();
        }
        return spot;
    }
}
