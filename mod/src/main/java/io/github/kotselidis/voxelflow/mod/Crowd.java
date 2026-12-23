package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Mobs walking to a shared destination. All methods run on the server thread. */
public final class Crowd {
    /** Two straight steps from the goal counts as arrived. */
    private static final int ARRIVED = 20;
    private static final double SPEED = 1.0;

    private final ServerLevel level;
    private final int originX;
    private final int originZ;
    private final CompletableFuture<FlowField> pending;
    private final List<Mob> mobs;

    Crowd(ServerLevel level, int originX, int originZ, List<? extends Mob> mobs, CompletableFuture<FlowField> pending) {
        this.level = level;
        this.originX = originX;
        this.originZ = originZ;
        this.mobs = new ArrayList<>(mobs);
        this.pending = pending;
    }

    public int size() {
        return mobs.size();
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
        if (!pending.isDone()) {
            return true;
        }
        if (pending.isCompletedExceptionally()) {
            VoxelFlowMod.LOGGER.error("Flow field failed", pending.exceptionNow());
            return false;
        }
        FlowField field = pending.join();
        mobs.removeIf(mob -> !steer(field, mob));
        return !mobs.isEmpty();
    }

    private boolean steer(FlowField field, Mob mob) {
        int x = mob.getBlockX() - originX;
        int z = mob.getBlockZ() - originZ;
        if (mob.isRemoved() || !mob.isAlive() || mob.level() != level
                || x < 0 || z < 0 || x >= field.width() || z >= field.depth()
                || !field.isReachable(x, z) || field.distanceAt(x, z) <= ARRIVED) {
            return false;
        }
        mob.getNavigation().stop();
        mob.getMoveControl().setWantedPosition(
                mob.getBlockX() + field.stepX(x, z) + 0.5,
                mob.getY(),
                mob.getBlockZ() + field.stepZ(x, z) + 0.5,
                SPEED);
        return true;
    }
}
