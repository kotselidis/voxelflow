package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.Hazard;
import io.github.kotselidis.voxelflow.Heat;
import io.github.kotselidis.voxelflow.Lava;
import io.github.kotselidis.voxelflow.VolcanoShape;
import io.github.kotselidis.voxelflow.dialogue.Wish;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * One volcano: it rises, pours lava that is simulated apart from the game, goes cold, and can sink again, which puts
 * back every block that it changed. All methods run on the server thread.
 */
public final class Volcano {
    public enum Phase { GROWING, ERUPTING, RESTING, SINKING, GONE }

    /** How far the lava is followed, in columns. */
    static final int MAP = 256;
    private static final int ERUPTION_TICKS = 20 * 60;
    /** After this whatever still flows turns to rock. */
    private static final int COOLING_TICKS = 20 * 90;
    private static final int FLOW_TICKS = 2;
    private static final int FLOW_STEPS = 6;
    /** How many blocks of lava come up in that time, for every block of the crater's radius squared. */
    private static final double FLOW = 0.2;
    /** The crater fills much faster than that. */
    private static final int BURST_TICKS = 20 * 3;
    private static final int BURST = 4;
    /** Thinner lava than this, in 256ths of a block, is not shown. */
    private static final int VISIBLE = 44;
    private static final int SINKING_TICKS = 80;
    private static final int SINKING_LEAST = 200;
    private static final int LEAVES_REACH = 5;
    /** How far from rising ground, and from lava, villagers want to be. */
    private static final int GROUND_REACH = 40;
    private static final int LAVA_REACH = 22;
    /** Leaves no trace in the game's own plans, so that the lava only goes where the simulation says. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ON_PLACE;

    private record Flow(Lava.State state, Heat heat) {
    }

    private final ServerLevel level;
    private final BlockPos centre;
    private final Site site;
    private final VolcanoShape shape;
    private Wish.Mood mood;
    private final long seed;
    private final ExecutorService executor;
    private final int half;
    private final int growingTicks;
    private final int[] rise;
    private final int[] risen;
    private final Long2ObjectLinkedOpenHashMap<BlockState> before = new Long2ObjectLinkedOpenHashMap<>();
    private final Map<BlockPos, CompoundTag> contents = new HashMap<>();
    private final Deque<Long> toRestore = new ArrayDeque<>();
    private int restoredPerTick;

    private Phase phase = Phase.GROWING;
    private long since;
    private boolean hasErupted;
    private Eruption eruption = Eruption.NONE;
    private Hazard hazard;

    // The lava, by column of its map.
    private final int originX;
    private final int originZ;
    private Lava lava;
    private int[] vents;
    private int[] base;
    private int[] rock;
    /** In eighths of a block from the bottom of the world's coordinates, or {@link #DRY}. */
    private int[] surface;
    private static final int DRY = Integer.MIN_VALUE;
    private CompletableFuture<Flow> flowing;
    private volatile double flowMillis;

    /** @param site the natural land around {@code centre} */
    Volcano(ServerLevel level, BlockPos centre, Site site, int half, VolcanoShape shape, Wish.Mood mood, int growingTicks, long seed,
            ExecutorService executor) {
        this.level = level;
        this.centre = centre;
        this.site = site;
        this.half = half;
        this.shape = shape;
        this.mood = mood;
        this.growingTicks = growingTicks;
        this.seed = seed;
        this.executor = executor;
        originX = centre.getX() - MAP / 2;
        originZ = centre.getZ() - MAP / 2;
        since = level.getGameTime();
        int side = 2 * half + 1;
        rise = new int[side * side];
        risen = new int[side * side];
        boolean[] hot = new boolean[MAP * MAP];
        for (int i = 0; i < rise.length; i++) {
            int dx = i % side - half;
            int dz = i / side - half;
            rise[i] = (int) Math.round(shape.rise(dx, dz));
            hot[(dz + MAP / 2) * MAP + dx + MAP / 2] = rise[i] > 0;
        }
        hazard = new Heat(hot, MAP, originX, originZ, GROUND_REACH);
    }

    public Phase phase() {
        return phase;
    }

    ServerLevel level() {
        return level;
    }

    public BlockPos centre() {
        return centre;
    }

    /** What everybody had better run from, or null. */
    Hazard hazard() {
        return hazard;
    }

    Eruption eruption() {
        return eruption;
    }

    /** How long the latest steps of the lava took. */
    public double flowMillis() {
        return flowMillis;
    }

    /** How many blocks it has changed. */
    public int changed() {
        return before.size();
    }

    /** How many columns have lava at the top. */
    public int lavaColumns() {
        int n = 0;
        for (int i = 0; surface != null && i < surface.length; i++) {
            n += surface[i] == DRY ? 0 : 1;
        }
        return n;
    }

    /** Whether this block is as the volcano wants it. */
    boolean owns(BlockPos pos) {
        return before.containsKey(pos.asLong());
    }

    void tick() {
        long age = level.getGameTime() - since;
        switch (phase) {
            case GROWING -> grow(age);
            case ERUPTING -> erupt(age);
            case SINKING -> sink();
            default -> {
            }
        }
    }

    private void next(Phase phase) {
        this.phase = phase;
        since = level.getGameTime();
    }

    // Growing.

    private void grow(long age) {
        double t = Math.min(1, age / (double) growingTicks);
        double grown = t * t * (3 - 2 * t);
        int side = 2 * half + 1;
        for (int i = 0; i < rise.length; i++) {
            int want = (int) (rise[i] * grown + 1e-6);
            if (want <= risen[i]) {
                continue;
            }
            int x = i % side - half;
            int z = i / side - half;
            int ground = site.height(x, z);
            if (risen[i] == 0) {
                clear(x, z);
                remember(new BlockPos(centre.getX() + x, ground, centre.getZ() + z));
            }
            for (int y = risen[i] + 1; y <= want; y++) {
                set(new BlockPos(centre.getX() + x, ground + y, centre.getZ() + z), stone(x, y, z, rise[i]));
            }
            risen[i] = want;
        }
        lift();
        if (age % 14 == 0) {
            sound(SoundEvents.WARDEN_DIG, 5, 0.5f);
        }
        if (t < 1) {
            return;
        }
        trim();
        hazard = null;
        switch (mood) {
            case SLEEPING -> next(Phase.RESTING);
            case SMOKING -> {
                blow(Integer.MAX_VALUE, false);
                next(Phase.RESTING);
            }
            case ERUPTING -> burst();
        }
    }

    private void blow(int ticks, boolean violent) {
        eruption = new Eruption(centre.getX() + 0.5, centre.getY() + shape.height(), centre.getZ() + 0.5, level.getGameTime(), ticks, shape.crater(), violent);
        eruption.send(level);
    }

    private void burst() {
        hasErupted = true;
        blow(ERUPTION_TICKS + 20 * 20, true);
        next(Phase.ERUPTING);
        prepare();
        sound(SoundEvents.GENERIC_EXPLODE.value(), 12, 0.5f);
        sound(SoundEvents.LIGHTNING_BOLT_THUNDER, 12, 0.6f);
    }

    /** Lets it erupt, or do so as soon as it has grown. Returns false when it already has. */
    boolean awaken() {
        if (hasErupted || mood == Wish.Mood.ERUPTING || phase != Phase.GROWING && phase != Phase.RESTING) {
            return false;
        }
        mood = Wish.Mood.ERUPTING;
        if (phase == Phase.RESTING) {
            burst();
        }
        return true;
    }

    /** Removes the plants from a column that is about to rise. */
    private void clear(int x, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(centre.getX() + x, 0, centre.getZ() + z);
        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX(), p.getZ());
        for (int y = top; y > site.height(x, z); y--) {
            p.setY(y);
            if (!level.getBlockState(p).isAir()) {
                set(p.immutable(), Blocks.AIR.defaultBlockState());
            }
        }
    }

    /** Removes what is left of the trees that stood there. */
    private void trim() {
        int reach = half + LEAVES_REACH;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int z = -reach; z <= reach; z++) {
            for (int x = -reach; x <= reach; x++) {
                if (!isBeside(x, z)) {
                    continue;
                }
                p.set(centre.getX() + x, 0, centre.getZ() + z);
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX(), p.getZ());
                int low = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ());
                for (int y = top; y >= low; y--) {
                    p.setY(y);
                    if (level.getBlockState(p).is(BlockTags.LEAVES) && !Site.hasTrunk(level, p)) {
                        set(p.immutable(), Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
    }

    /** Whether it did not rise here, but close by. */
    private boolean isBeside(int x, int z) {
        if (riseAt(x, z) > 0) {
            return false;
        }
        for (int dz = -LEAVES_REACH; dz <= LEAVES_REACH; dz++) {
            for (int dx = -LEAVES_REACH; dx <= LEAVES_REACH; dx++) {
                if (riseAt(x + dx, z + dz) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private int riseAt(int x, int z) {
        return Math.abs(x) > half || Math.abs(z) > half ? 0 : rise[(z + half) * (2 * half + 1) + x + half];
    }

    /** Takes along whoever stands on the rising ground. */
    private void lift() {
        for (LivingEntity one : around()) {
            int x = one.getBlockX() - centre.getX();
            int z = one.getBlockZ() - centre.getZ();
            if (Math.abs(x) > half || Math.abs(z) > half || one.isPassenger()) {
                continue;
            }
            int ground = site.height(x, z);
            int top = ground + 1 + risen[(z + half) * (2 * half + 1) + x + half];
            // Not whoever is in a cave below.
            if (one.getY() < top && one.getY() > ground - 1) {
                one.teleportTo(one.getX(), top, one.getZ());
                one.resetFallDistance();
            }
        }
    }

    private Iterable<LivingEntity> around() {
        return level.getEntitiesOfClass(LivingEntity.class,
                new AABB(centre.getX(), level.getMinY(), centre.getZ(), centre.getX() + 1, level.getMaxY(), centre.getZ() + 1).inflate(half + 1, 0, half + 1));
    }

    private BlockState stone(int x, int y, int z, int top) {
        int dice = dice(x, y, z);
        double high = y / (double) shape.height();
        boolean alive = mood != Wish.Mood.SLEEPING;
        boolean inCrater = Math.hypot(x, z) < shape.crater();
        if (!alive && y == top && !inCrater && high < 0.3 + dice(x, 0, z) / 400.0) {
            return (dice < 70 ? Blocks.GRASS_BLOCK : Blocks.COARSE_DIRT).defaultBlockState();
        }
        if (alive && (inCrater ? dice < 45 : high > 0.55 && dice < 6)) {
            return Blocks.MAGMA_BLOCK.defaultBlockState();
        }
        if (high < 0.12 + dice(x, 1, z) / 900.0) {
            return (dice < 40 ? Blocks.TUFF : dice < 65 ? Blocks.ANDESITE : dice < 85 ? Blocks.COBBLED_DEEPSLATE : Blocks.GRAVEL).defaultBlockState();
        }
        return cold(dice);
    }

    private static BlockState cold(int dice) {
        return (dice < 45 ? Blocks.BASALT : dice < 78 ? Blocks.BLACKSTONE : dice < 90 ? Blocks.SMOOTH_BASALT : Blocks.COBBLED_DEEPSLATE).defaultBlockState();
    }

    /** 0 to 99, always the same for the same place. */
    private int dice(int x, int y, int z) {
        long h = seed + x * 0x9E3779B97F4A7C15L + y * 0xC2B2AE3D27D4EB4FL + z * 0x165667B19E3779F9L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return (int) Math.floorMod(h ^ h >>> 31, 100L);
    }

    // Lava.

    private void prepare() {
        int count = MAP * MAP;
        base = new int[count];
        rock = new int[count];
        surface = new int[count];
        vents = new int[count];
        int[] ground = new int[count];
        double wide = Math.max(1.5, shape.crater() * 0.45);
        int columns = 0;
        for (int i = 0; i < count; i++) {
            int x = originX + i % MAP;
            int z = originZ + i / MAP;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            // Nothing flows into land that is not there.
            int top = chunk == null ? level.getMaxY() + 1 : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            base[i] = top;
            rock[i] = top;
            surface[i] = DRY;
            ground[i] = top * Lava.BLOCK;
            boolean isWet = chunk != null && chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15) + 1 < top;
            boolean isVent = distance(i) < wide;
            vents[i] = isWet ? -1 : isVent ? 1 : 0;
            columns += isVent ? 1 : 0;
        }
        // The bigger the crater, the more comes out.
        int each = (int) Math.ceil(shape.crater() * shape.crater() * Lava.BLOCK * FLOW / FLOW_STEPS / columns);
        for (int i = 0; i < count; i++) {
            vents[i] = vents[i] > 0 ? each : vents[i];
        }
        executor.execute(() -> lava = Lava.on(ground, MAP));
    }

    private double distance(int column) {
        return Math.hypot(column % MAP - MAP / 2.0, column / MAP - MAP / 2.0);
    }

    private void erupt(long age) {
        if (flowing != null && flowing.isDone()) {
            Flow flow = flowing.join();
            flowing = null;
            show(flow.state, age > ERUPTION_TICKS);
            hazard = flow.heat;
        }
        if (age == ERUPTION_TICKS) {
            for (int i = 0; i < vents.length; i++) {
                vents[i] = Math.min(0, vents[i]);
            }
        }
        if (age > ERUPTION_TICKS && flowing == null && (age > ERUPTION_TICKS + COOLING_TICKS || !flowsOutside())) {
            harden(false);
            release();
            next(Phase.RESTING);
            return;
        }
        if (flowing == null && age % FLOW_TICKS == 0) {
            int[] now = vents.clone();
            for (int i = 0; i < now.length && age < BURST_TICKS; i++) {
                now[i] = now[i] > 0 ? now[i] * BURST : now[i];
            }
            flowing = CompletableFuture.supplyAsync(() -> flow(now), executor);
        }
        if (age < ERUPTION_TICKS && level.getRandom().nextInt(45) == 0) {
            sound(SoundEvents.GENERIC_EXPLODE.value(), 9, 0.45f + level.getRandom().nextFloat() * 0.25f);
        }
        if (age < ERUPTION_TICKS && age % 40 == 0) {
            sound(SoundEvents.LAVA_AMBIENT, 6, 0.5f);
        }
    }

    /** On the lava's own thread. */
    private Flow flow(int[] vents) {
        long start = System.nanoTime();
        Lava.State state = new Lava.State(MAP);
        lava.flow(vents, FLOW_STEPS, state);
        flowMillis = (System.nanoTime() - start) / 1e6;
        boolean[] hot = new boolean[MAP * MAP];
        for (int i = 0; i < hot.length; i++) {
            hot[i] = state.depth()[i] > VISIBLE;
        }
        return new Flow(state, new Heat(hot, MAP, originX, originZ, LAVA_REACH));
    }

    /** Changes the blocks to match. The lake in the crater stays once the eruption is over. */
    private void show(Lava.State state, boolean isOver) {
        for (int i = 0; i < rock.length; i++) {
            if (isOver && surface[i] != DRY && distance(i) < shape.crater()) {
                continue;
            }
            int ground = state.ground()[i];
            int newRock = Math.max(rock[i], ground + Lava.BLOCK / 2 >> 8);
            int newSurface = DRY;
            if (state.depth()[i] > VISIBLE) {
                newSurface = Math.max(newRock * 8 + 1, Math.ceilDiv(ground + state.depth()[i], Lava.BLOCK / 8));
            }
            boolean isWobble = newRock == rock[i] && newSurface != DRY && surface[i] != DRY && Math.abs(newSurface - surface[i]) < 2;
            if (newRock == rock[i] && newSurface == surface[i] || isWobble) {
                continue;
            }
            fill(i, newRock, newSurface);
        }
    }

    private void fill(int column, int newRock, int newSurface) {
        int x = originX + column % MAP;
        int z = originZ + column / MAP;
        if (surface[column] == DRY && rock[column] == base[column]) {
            remember(new BlockPos(x, base[column] - 1, z));
        }
        int oldTop = surface[column] == DRY ? rock[column] : Math.ceilDiv(surface[column], 8);
        int newTop = newSurface == DRY ? newRock : Math.ceilDiv(newSurface, 8);
        for (int y = rock[column]; y < Math.max(oldTop, newTop); y++) {
            BlockState state;
            if (y < newRock) {
                int dice = dice(x, y, z);
                state = dice < 14 ? Blocks.MAGMA_BLOCK.defaultBlockState() : cold(dice);
            } else if (y < newTop) {
                int amount = Math.min(8, newSurface - y * 8);
                state = Blocks.LAVA.defaultBlockState().setValue(LiquidBlock.LEVEL, 8 - amount);
            } else {
                state = Blocks.AIR.defaultBlockState();
            }
            BlockPos p = new BlockPos(x, y, z);
            if (owns(p) || Site.isPlant(level.getBlockState(p))) {
                set(p, state);
            }
        }
        rock[column] = newRock;
        surface[column] = newSurface;
    }

    private boolean flowsOutside() {
        for (int i = 0; i < surface.length; i++) {
            if (surface[i] != DRY && distance(i) >= shape.crater()) {
                return true;
            }
        }
        return false;
    }

    /** Turns the lava to rock, except that in the crater unless {@code everywhere}. */
    private void harden(boolean everywhere) {
        for (int i = 0; surface != null && i < surface.length; i++) {
            if (surface[i] != DRY && (everywhere || distance(i) >= shape.crater())) {
                fill(i, Math.ceilDiv(surface[i], 8), DRY);
            }
        }
        hazard = null;
    }

    private void release() {
        if (surface != null) {
            executor.execute(() -> {
                if (lava != null) {
                    lava.close();
                    lava = null;
                }
            });
        }
    }

    // Undoing.

    /** Lets it sink and puts the land back. */
    void undo() {
        if (phase == Phase.SINKING || phase == Phase.GONE) {
            return;
        }
        if (phase == Phase.ERUPTING) {
            release();
        }
        flowing = null;
        hazard = null;
        eruption = Eruption.NONE;
        eruption.send(level);
        next(Phase.SINKING);
        // First everything that was air, from the top; then the ground and what grew on it, from below.
        before.long2ObjectEntrySet().stream().filter(e -> e.getValue().isAir())
                .sorted((a, b) -> BlockPos.getY(b.getLongKey()) - BlockPos.getY(a.getLongKey())).forEach(e -> toRestore.add(e.getLongKey()));
        before.long2ObjectEntrySet().stream().filter(e -> !e.getValue().isAir())
                .sorted((a, b) -> BlockPos.getY(a.getLongKey()) - BlockPos.getY(b.getLongKey())).forEach(e -> toRestore.add(e.getLongKey()));
        restoredPerTick = Math.max(SINKING_LEAST, toRestore.size() / SINKING_TICKS);
        sound(SoundEvents.WARDEN_DIG, 5, 0.4f);
    }

    private void sink() {
        for (int i = 0; i < restoredPerTick && !toRestore.isEmpty(); i++) {
            BlockPos p = BlockPos.of(toRestore.remove());
            if (level.getBlockState(p) == before.get(p.asLong())) {
                continue;
            }
            level.setBlock(p, before.get(p.asLong()), FLAGS);
            CompoundTag content = contents.get(p);
            if (content != null) {
                level.setBlockEntity(BlockEntity.loadStatic(p, before.get(p.asLong()), content, level.registryAccess()));
            }
        }
        for (LivingEntity one : around()) {
            one.resetFallDistance();
        }
        if (toRestore.isEmpty()) {
            before.clear();
            contents.clear();
            next(Phase.GONE);
        }
    }

    /** Leaves nothing behind that the game would let flow or burn once nobody looks after it. */
    void close() {
        if (phase == Phase.SINKING) {
            while (phase != Phase.GONE) {
                sink();
            }
        } else {
            if (phase == Phase.ERUPTING) {
                release();
            }
            harden(true);
        }
    }

    private void set(BlockPos p, BlockState state) {
        BlockState old = level.getBlockState(p);
        if (old == state) {
            return;
        }
        remember(p);
        level.setBlock(p, state, FLAGS);
    }

    /** Also for the ground below, where grass dries up. */
    private void remember(BlockPos p) {
        if (before.putIfAbsent(p.asLong(), level.getBlockState(p)) == null) {
            BlockEntity entity = level.getBlockEntity(p);
            if (entity != null) {
                contents.put(p, entity.saveWithFullMetadata(level.registryAccess()));
            }
        }
    }

    private void sound(SoundEvent sound, float volume, float pitch) {
        level.playSound(null, centre.getX() + 0.5, centre.getY() + Mth.floor(shape.height() * 0.7), centre.getZ() + 0.5, sound, SoundSource.BLOCKS, volume, pitch);
    }
}
