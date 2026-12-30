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

import java.util.ArrayList;
import java.util.List;

/**
 * Ten houses around a square, with fifty villagers who each have a bed. On a hillside every building gets a terrace
 * of its own, and steps lead from one to the next.
 */
final class DemoVillage {
    static final int WIDTH = 80;
    static final int DEPTH = 64;
    /** Room around the buildings for the land to run out into the landscape. */
    private static final int MARGIN = 14;
    private static final int ROAD_WEST = -30;
    private static final int ROAD_EAST = 32;
    private static final int CHURCH_X = -34;
    private static final int[] HOUSE_X = {-28, -14, 0, 14, 28};
    private static final int HOUSE_Z = 22;
    private static final int BEDS = 5;
    private static final List<ResourceKey<VillagerProfession>> TRADES = List.of(
            VillagerProfession.FARMER, VillagerProfession.LIBRARIAN, VillagerProfession.BUTCHER,
            VillagerProfession.CLERIC, VillagerProfession.MASON, VillagerProfession.SHEPHERD,
            VillagerProfession.FISHERMAN, VillagerProfession.TOOLSMITH, VillagerProfession.CARTOGRAPHER,
            VillagerProfession.LEATHERWORKER);

    private final ServerLevel level;
    private final BlockPos centre;
    private final Site site;
    private final List<BlockPos> beds = new ArrayList<>();
    /** The y of the ground under whatever is being built. */
    private int base;

    private DemoVillage(ServerLevel level, BlockPos centre, Site site) {
        this.level = level;
        this.centre = centre;
        this.site = site;
    }

    /** Builds only on natural, dry ground, so that it never damages anything. */
    static void build(ServerLevel level, BlockPos centre) throws Site.Unsuitable {
        DemoVillage village = new DemoVillage(level, centre, new Site(level, centre, WIDTH / 2 + MARGIN, DEPTH / 2 + MARGIN));
        village.plan();
        village.square();
        for (int i = 0; i < HOUSE_X.length; i++) {
            village.house(HOUSE_X[i], -HOUSE_Z, 1, i);
            village.house(HOUSE_X[i], HOUSE_Z, -1, i + HOUSE_X.length);
        }
        village.church(CHURCH_X);
        village.villagers();
    }

    /** Gives the square, the road, the buildings and the paths their heights, each as close to the land as steps allow. */
    private void plan() throws Site.Unsuitable {
        int middle = site.median(-13, -9, 13, 9);
        site.fix(-14, -10, 14, 10, middle);
        int[] road = new int[WIDTH + 1];
        for (int side : new int[]{-1, 1}) {
            int y = middle;
            for (int x = 0; x <= WIDTH / 2; x++) {
                // One step every other block.
                if (x > 14 && x % 2 == 0 && x <= (side < 0 ? -ROAD_WEST - 2 : ROAD_EAST)) {
                    y += Integer.signum(site.median(side * x - 1, -2, side * x + 1, 2) - y);
                }
                road[WIDTH / 2 + side * x] = y;
            }
        }
        int church = road[WIDTH / 2 + ROAD_WEST];
        site.fix(CHURCH_X - 5, -5, CHURCH_X + 5, 5, church);
        for (int x = ROAD_WEST; x <= ROAD_EAST; x++) {
            site.fix(x, -2, x, 2, road[WIDTH / 2 + x]);
        }
        for (int cx : HOUSE_X) {
            for (int side : new int[]{-1, 1}) {
                boolean atSquare = Math.abs(cx) <= 14;
                int from = atSquare ? 10 : 2;
                int start = atSquare ? middle : road[WIDTH / 2 + cx];
                int door = HOUSE_Z - 5;
                int most = door - from - 1;
                int wanted = side < 0 ? site.median(cx - 5, -HOUSE_Z - 5, cx + 5, -HOUSE_Z + 5)
                        : site.median(cx - 5, HOUSE_Z - 5, cx + 5, HOUSE_Z + 5);
                int y = Math.clamp(wanted, start - most, start + most);
                site.fix(cx - 5, side * HOUSE_Z - 5, cx + 5, side * HOUSE_Z + 5, y);
                for (int z = from + 1; z < door; z++) {
                    int step = Math.round(start + (y - start) * (z - from) / (float) (door - from));
                    site.fix(cx - 1, side * z, cx + 1, side * z, step);
                }
            }
        }
        site.shape();
        base = middle;
    }

    /** {@code y} counts from the ground of the current building, so 1 is the first block above it. */
    private void set(int x, int y, int z, BlockState state) {
        level.setBlock(at(x, y, z), state, Block.UPDATE_CLIENTS);
    }

    private BlockPos at(int x, int y, int z) {
        return new BlockPos(centre.getX() + x, base + y, centre.getZ() + z);
    }

    /** One block of road, with a stair where it climbs. */
    private void pave(int x, int z, Direction along) {
        base = site.height(x, z);
        BlockState state = Blocks.DIRT_PATH.defaultBlockState();
        for (Direction uphill : new Direction[]{along, along.getOpposite()}) {
            if (site.height(x - uphill.getStepX(), z - uphill.getStepZ()) == base - 1) {
                state = Blocks.COBBLESTONE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, uphill);
            }
        }
        set(x, 0, z, state);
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
        for (int x = ROAD_WEST; x <= ROAD_EAST; x++) {
            for (int z = -1; z <= 1; z++) {
                if (Math.abs(x) > 13) {
                    pave(x, z, Direction.EAST);
                }
            }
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
        base = site.height(cx, cz);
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
            beds.add(at(x, 1, cz - 3 * front));
        }
        for (int z = cz + 5 * front; Math.abs(z) > 1; z -= Integer.signum(z)) {
            if (Math.abs(z) > 9 || Math.abs(cx) > 13) {
                pave(cx, z, Direction.SOUTH);
            }
        }
    }

    private void church(int cx) {
        base = site.height(cx, 0);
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
            BlockPos spot = free((int) (radius * Math.cos(angle)), (int) (radius * Math.sin(angle)));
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

    /** The nearest open ground to the east. */
    private BlockPos free(int x, int z) {
        while (true) {
            base = site.height(x, z);
            BlockPos spot = at(x, 1, z);
            if (level.getBlockState(spot).isAir() && level.getBlockState(spot.above()).isAir()) {
                return spot;
            }
            x++;
        }
    }
}
