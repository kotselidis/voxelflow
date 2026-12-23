package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.Terrain;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Mobs walking to a shared destination. All methods run on the server thread. */
public final class Crowd {
    private static final double VILLAGER_SPEED = 0.65;
    private static final double SPEED = 1;
    /** Mobs closer than this push each other apart. */
    private static final double PERSONAL_SPACE = 1.1;
    private static final double PUSH = 1.4;
    private static final int REFRESH_TICKS = 60;

    /** A solved field with the terrain it belongs to. */
    record Map2D(Terrain terrain, FlowField field) {
    }

    private final ServerLevel level;
    private final int originX;
    private final int originZ;
    private final Supplier<CompletableFuture<Map2D>> solver;
    private final boolean refreshing;
    private final Set<Mob> mobs = new LinkedHashSet<>();

    private CompletableFuture<Map2D> pending;
    private Map2D map;
    private int age;
    private int joined;
    private boolean open;

    /**
     * @param solver     reads the terrain and starts solving; null when the goal is no longer walkable
     * @param refreshing whether to look at the terrain again now and then
     */
    Crowd(ServerLevel level, int originX, int originZ, List<? extends Mob> mobs, boolean refreshing,
          CompletableFuture<Map2D> first, Supplier<CompletableFuture<Map2D>> solver) {
        this.level = level;
        this.originX = originX;
        this.originZ = originZ;
        this.solver = solver;
        this.refreshing = refreshing;
        this.pending = first;
        mobs.forEach(this::add);
    }

    public int size() {
        return mobs.size();
    }

    void add(Mob mob) {
        if (mobs.add(mob)) {
            joined++;
        }
    }

    /** An open crowd waits for more mobs even when it is empty. */
    void setOpen(boolean open) {
        this.open = open;
    }

    boolean contains(Mob mob) {
        return mobs.contains(mob);
    }

    void release(Mob mob) {
        mobs.remove(mob);
    }

    ServerLevel level() {
        return level;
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
        if (refreshing && pending == null && ++age % REFRESH_TICKS == 0) {
            pending = solver.get();
        }
        Map<Long, List<Mob>> neighbours = byColumn();
        // A bigger crowd needs a bigger space to stand in.
        int arrived = (int) (10 * (1.5 + 0.7 * Math.sqrt(joined)));
        mobs.removeIf(mob -> !steer(mob, neighbours, arrived));
        return open || !mobs.isEmpty();
    }

    private boolean steer(Mob mob, Map<Long, List<Mob>> neighbours, int arrived) {
        int x = mob.getBlockX() - originX;
        int z = mob.getBlockZ() - originZ;
        FlowField field = map.field;
        if (mob.isRemoved() || !mob.isAlive() || mob.level() != level
                || x < 0 || z < 0 || x >= field.width() || z >= field.depth()
                || !field.isReachable(x, z) || field.distanceAt(x, z) <= arrived) {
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
        mob.getMoveControl().setWantedPosition(toX, level.getMinY() + map.terrain.height(stepX, stepZ), toZ,
                mob instanceof Villager ? VILLAGER_SPEED : SPEED);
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
        for (Mob mob : mobs) {
            columns.computeIfAbsent(column(mob.getBlockX(), mob.getBlockZ()), k -> new ArrayList<>(2)).add(mob);
        }
        return columns;
    }

    private static long column(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
