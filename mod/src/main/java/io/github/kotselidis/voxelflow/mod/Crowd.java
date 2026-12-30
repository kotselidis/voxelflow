package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** Mobs walking to a shared destination. All methods run on the server thread. */
public final class Crowd {
    private static final double VILLAGER_SPEED = 0.65;
    private static final double SPEED = 1;
    /** Mobs closer than this push each other apart. */
    private static final double PERSONAL_SPACE = 1.1;
    private static final double PUSH = 1.4;
    /** A mob that others keep from its place stops looking for it after this long. */
    private static final int SETTLE_TICKS = 60;

    /** Where a mob comes to rest, so that a crowd fills its space instead of piling up at the edge. */
    private static final class Place {
        /** 0 is right at the goal, 1 the edge of the crowd. */
        private final double share;
        private int ticksInside;

        Place(double share) {
            this.share = share;
        }
    }

    /** A solved field with the terrain it belongs to. */
    record Map2D(Terrain terrain, FlowField field) {
    }

    /** Decides when to solve again. */
    interface Planner {
        /** Called every tick while nothing is being solved. Returns null to keep the field there is. */
        CompletableFuture<Map2D> next(int age);
    }

    private final ServerLevel level;
    private final BlockPos goal;
    private final int originX;
    private final int originZ;
    private final Planner planner;
    private final double speed;
    private final Map<Mob, Place> mobs = new LinkedHashMap<>();
    private Consumer<Mob> onArrival = mob -> { };

    private CompletableFuture<Map2D> pending;
    private Map2D map;
    private int age;
    private int joined;
    private boolean open;
    /** How many places the crowd is spread over. */
    private int goals = 1;

    Crowd(ServerLevel level, BlockPos goal, int originX, int originZ, List<? extends Mob> mobs,
          CompletableFuture<Map2D> first, Planner planner) {
        this(level, goal, originX, originZ, mobs, VILLAGER_SPEED, first, planner);
    }

    /** @param speed how fast villagers walk */
    Crowd(ServerLevel level, BlockPos goal, int originX, int originZ, List<? extends Mob> mobs, double speed,
          CompletableFuture<Map2D> first, Planner planner) {
        this.level = level;
        this.goal = goal;
        this.originX = originX;
        this.originZ = originZ;
        this.planner = planner;
        this.speed = speed;
        this.pending = first;
        mobs.forEach(this::add);
    }

    public int size() {
        return mobs.size();
    }

    void add(Mob mob) {
        // The square root spreads places evenly over a disc.
        if (mobs.putIfAbsent(mob, new Place(Math.sqrt(mob.getRandom().nextDouble()))) == null) {
            joined++;
        }
    }

    /** Called for each mob that reaches its place; it has already left the crowd by the end of the tick. */
    void onArrival(Consumer<Mob> action) {
        onArrival = action;
    }

    /** An open crowd waits for more mobs even when it is empty. */
    void setOpen(boolean open) {
        this.open = open;
    }

    void setGoals(int goals) {
        this.goals = goals;
    }

    Iterable<Mob> mobs() {
        return mobs.keySet();
    }

    boolean contains(Mob mob) {
        return mobs.containsKey(mob);
    }

    void release(Mob mob) {
        mobs.remove(mob);
    }

    ServerLevel level() {
        return level;
    }

    BlockPos goal() {
        return goal;
    }

    int originX() {
        return originX;
    }

    int originZ() {
        return originZ;
    }

    /** The field the crowd follows, or null while the first one is being solved. */
    Map2D map() {
        return map;
    }

    /** Returns false once nobody is left walking. */
    boolean tick() {
        if (pending != null && pending.isDone()) {
            if (pending.isCompletedExceptionally()) {
                VoxelFlowMod.LOGGER.error("Flow field failed", pending.exceptionNow());
                return false;
            }
            map = pending.join();
            pending = null;
        }
        if (map == null) {
            return true;
        }
        age++;
        if (pending == null) {
            pending = planner.next(age);
        }
        Map<Long, List<Mob>> neighbours = byColumn();
        // A bigger crowd needs a bigger space to stand in.
        double radius = 0.9 * Math.sqrt((double) joined / goals);
        mobs.entrySet().removeIf(e -> !steer(e.getKey(), e.getValue(), neighbours, radius));
        return open || !mobs.isEmpty();
    }

    private boolean steer(Mob mob, Place place, Map<Long, List<Mob>> neighbours, double radius) {
        int x = mob.getBlockX() - originX;
        int z = mob.getBlockZ() - originZ;
        FlowField field = map.field;
        if (mob.isRemoved() || !mob.isAlive() || mob.level() != level
                || x < 0 || z < 0 || x >= field.width() || z >= field.depth()
                || !field.isReachable(x, z)) {
            return false;
        }
        double blocks = field.distanceAt(x, z) / 10.0 - 1;
        if (blocks <= radius) {
            place.ticksInside++;
        }
        if (blocks <= radius * place.share || place.ticksInside > SETTLE_TICKS) {
            onArrival.accept(mob);
            return false;
        }
        int stepX = x + field.stepX(x, z);
        int stepZ = z + field.stepZ(x, z);
        double toX = originX + stepX + 0.5;
        double toZ = originZ + stepZ + 0.5;

        Vec3 push = push(mob, neighbours);
        if (push.lengthSqr() > 0) {
            Vec3 ahead = new Vec3(toX - mob.getX(), 0, toZ - mob.getZ()).normalize().add(push).normalize();
            int asideX = (int) Math.floor(mob.getX() + ahead.x) - originX;
            int asideZ = (int) Math.floor(mob.getZ() + ahead.z) - originZ;
            if (isOpen(asideX, asideZ, x, z)) {
                stepX = asideX;
                stepZ = asideZ;
                toX = mob.getX() + ahead.x;
                toZ = mob.getZ() + ahead.z;
            }
        }
        mob.getNavigation().stop();
        // The height of the next step is what makes a mob jump up to it.
        int floor = level.getMinY() + map.terrain.height(stepX, stepZ);
        mob.getMoveControl().setWantedPosition(toX, floor, toZ, mob instanceof Villager ? speed : SPEED);
        // Not when the step lies across a corner, though, which is too far away for the game to jump by itself.
        if (mob.horizontalCollision && mob.onGround() && floor - mob.getY() > mob.maxUpStep()) {
            mob.getJumpControl().jump();
        }
        return true;
    }

    /** Level ground all around, so that stepping aside cannot catch on a corner or lead over an edge. */
    private boolean isOpen(int x, int z, int fromX, int fromZ) {
        Terrain t = map.terrain;
        int height = t.height(fromX, fromZ);
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = x + dx;
                int cz = z + dz;
                if (cx < 0 || cz < 0 || cx >= t.width() || cz >= t.depth()
                        || !t.isWalkable(cx, cz) || t.height(cx, cz) != height) {
                    return false;
                }
            }
        }
        return map.field.isReachable(x, z);
    }

    private Vec3 push(Mob mob, Map<Long, List<Mob>> neighbours) {
        double px = 0;
        double pz = 0;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (Mob other : neighbours.getOrDefault(column(mob.getBlockX() + dx, mob.getBlockZ() + dz), List.of())) {
                    double ox = mob.getX() - other.getX();
                    double oz = mob.getZ() - other.getZ();
                    double distance = Math.sqrt(ox * ox + oz * oz);
                    if (other != mob && distance < PERSONAL_SPACE && distance > 1e-3) {
                        double strength = PUSH * (PERSONAL_SPACE - distance) / distance;
                        px += ox * strength;
                        pz += oz * strength;
                    }
                }
            }
        }
        return new Vec3(px, 0, pz);
    }

    private Map<Long, List<Mob>> byColumn() {
        Map<Long, List<Mob>> columns = new HashMap<>();
        for (Mob mob : mobs.keySet()) {
            columns.computeIfAbsent(column(mob.getBlockX(), mob.getBlockZ()), k -> new ArrayList<>(2)).add(mob);
        }
        return columns;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
