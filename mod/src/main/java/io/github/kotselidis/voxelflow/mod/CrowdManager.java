package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.Hazard;
import io.github.kotselidis.voxelflow.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** Scans on the server thread, solves on its own thread, steers on the server thread. */
public final class CrowdManager {
    /** How often a crowd looks for a better way. */
    private static final int REFRESH_TICKS = 60;
    /** The same while there is a danger that moves. */
    private static final int DANGER_TICKS = 4;
    /** How far from where it was meant to be a refuge may lie. */
    private static final int REFUGE_REACH = 10;

    private final List<Crowd> crowds = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("voxelflow-solver").daemon().factory());
    private final Solvers solvers = new Solvers();
    private final List<Function<ServerLevel, Hazard>> dangers = new ArrayList<>();

    /** What a crowd knows of the land. It is read again bit by bit, as reading it all takes too much of one tick. */
    private final class Plan implements Crowd.Planner {
        private final ServerLevel level;
        private final int originX;
        private final int originZ;
        private final Terrain land;
        private final List<BlockPos> goals;
        private int row;
        private boolean wasInDanger;

        Plan(ServerLevel level, int originX, int originZ, int size, List<BlockPos> goals) {
            this.level = level;
            this.originX = originX;
            this.originZ = originZ;
            this.goals = goals;
            land = SurfaceScanner.scan(level, originX, originZ, size);
        }

        @Override
        public CompletableFuture<Crowd.Map2D> next(int age) {
            SurfaceScanner.scanRow(level, originX, originZ, land, row);
            row = (row + 1) % (land.depth() / Terrain.TILE);
            boolean inDanger = danger(level) != null;
            // Once more when it is over, for the ways to be straight again.
            boolean due = age % (inDanger ? DANGER_TICKS : REFRESH_TICKS) == 0 || wasInDanger && !inDanger;
            if (!due) {
                return null;
            }
            wasInDanger = inDanger;
            return solve();
        }

        /** Returns null when no goal is walkable. */
        CompletableFuture<Crowd.Map2D> solve() {
            Terrain terrain = land.copy();
            Hazard danger = danger(level);
            // Nobody should run to a place that is about to be in danger, unless there is no other.
            List<BlockPos> safe = danger == null ? goals
                    : goals.stream().filter(g -> !danger.isNear(g.getX(), g.getZ())).toList();
            boolean any = false;
            for (BlockPos goal : safe.isEmpty() ? goals : safe) {
                int x = goal.getX() - originX;
                int z = goal.getZ() - originZ;
                if (terrain.isWalkable(x, z)) {
                    terrain.addGoal(x, z);
                    any = true;
                }
            }
            if (!any) {
                return null;
            }
            if (danger != null) {
                danger.mark(terrain, originX, originZ);
            }
            return CompletableFuture.supplyAsync(() -> {
                FlowField field = solvers.solve(terrain);
                return new Crowd.Map2D(terrain, field);
            }, executor);
        }

        /** The walkable column closest to {@code wanted}, or null. */
        private BlockPos walkable(BlockPos wanted) {
            BlockPos best = null;
            for (int dz = -REFUGE_REACH; dz <= REFUGE_REACH; dz++) {
                for (int dx = -REFUGE_REACH; dx <= REFUGE_REACH; dx++) {
                    BlockPos p = wanted.offset(dx, 0, dz);
                    int x = p.getX() - originX;
                    int z = p.getZ() - originZ;
                    if (x >= 0 && z >= 0 && x < land.width() && z < land.depth() && land.isWalkable(x, z)
                            && (best == null || p.distSqr(wanted) < best.distSqr(wanted))) {
                        best = p;
                    }
                }
            }
            return best;
        }
    }

    /** Crowds keep away from what this says as well, which may be null. */
    void addDanger(Function<ServerLevel, Hazard> danger) {
        dangers.add(danger);
    }

    private Hazard danger(ServerLevel level) {
        List<Hazard> now = dangers.stream().map(d -> d.apply(level)).filter(Objects::nonNull).toList();
        return now.isEmpty() ? null : Hazard.all(now);
    }

    /** Returns null when the goal is not on walkable open ground. */
    public Crowd gather(ServerLevel level, BlockPos goal, int size, List<? extends Mob> mobs) {
        Plan plan = new Plan(level, origin(goal.getX(), size), origin(goal.getZ(), size), size, List.of(goal));
        CompletableFuture<Crowd.Map2D> first = plan.solve();
        if (first == null) {
            return null;
        }
        mobs.forEach(this::release);
        Crowd crowd = new Crowd(level, goal, plan.originX, plan.originZ, mobs, first, plan);
        crowds.add(crowd);
        return crowd;
    }

    /** Opens a crowd whose mobs each run to the refuge that is easiest to get to. Returns null when there is none. */
    Crowd flee(ServerLevel level, List<BlockPos> refuges, int size, double speed) {
        BlockPos middle = refuges.getFirst();
        List<BlockPos> goals = new ArrayList<>();
        Plan plan = new Plan(level, origin(middle.getX(), size), origin(middle.getZ(), size), size, goals);
        for (BlockPos refuge : refuges) {
            BlockPos goal = plan.walkable(refuge);
            if (goal != null) {
                goals.add(goal);
            }
        }
        CompletableFuture<Crowd.Map2D> first = plan.solve();
        if (first == null) {
            return null;
        }
        Crowd crowd = new Crowd(level, middle, plan.originX, plan.originZ, List.of(), speed, first, plan);
        crowd.setGoals(goals.size());
        crowd.setOpen(true);
        // Players who watch would rather see a crowd that was called.
        crowds.addFirst(crowd);
        return crowd;
    }

    /** Where a map around {@code middle} starts, at the edge of a chunk. */
    private static int origin(int middle, int size) {
        return (middle - size / 2) & ~15;
    }

    /** How the latest flow fields were solved. */
    public Solvers solvers() {
        return solvers;
    }

    /** How long the latest flow field took to solve. */
    public double lastSolveMillis() {
        return solvers.lastMillis();
    }

    /** The crowd that was called last, or null when nobody is walking. */
    Crowd latest(ServerLevel level) {
        return crowds.reversed().stream().filter(crowd -> crowd.level() == level).findFirst().orElse(null);
    }

    boolean isActive(Crowd crowd) {
        return crowds.contains(crowd);
    }

    /** How many mobs are walking. */
    public int walking(ServerLevel level) {
        return crowds.stream().filter(crowd -> crowd.level() == level).mapToInt(Crowd::size).sum();
    }

    boolean isWalking(Mob mob) {
        return crowds.stream().anyMatch(crowd -> crowd.contains(mob));
    }

    void release(Mob mob) {
        crowds.forEach(crowd -> crowd.release(mob));
    }

    public void stop(ServerLevel level) {
        crowds.removeIf(crowd -> crowd.level() == level);
    }

    void stop(Crowd crowd) {
        crowds.remove(crowd);
    }

    void tick(ServerLevel level) {
        crowds.removeIf(crowd -> crowd.level() == level && !crowd.tick());
    }

    void close() {
        crowds.clear();
        executor.execute(solvers::close);
        executor.shutdown();
    }
}
