package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.FlowField;
import io.github.kotselidis.voxelflow.FlowFieldSolver;
import io.github.kotselidis.voxelflow.FlowFieldSolvers;
import io.github.kotselidis.voxelflow.Terrain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Scans on the server thread, solves on its own thread, steers on the server thread. */
public final class CrowdManager {
    /** Reading a larger map again and again would take too much of each tick. */
    private static final int REFRESH_LIMIT = 256;

    private final List<Crowd> crowds = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("voxelflow-solver").daemon().factory());

    // Only touched by the solver thread.
    private FlowFieldSolver solver;
    private int solverSize;
    private volatile double lastSolveMillis;

    /** Returns null when the goal is not on walkable open ground. */
    public Crowd gather(ServerLevel level, BlockPos goal, int size, List<? extends Mob> mobs) {
        int originX = (goal.getX() - size / 2) & ~15;
        int originZ = (goal.getZ() - size / 2) & ~15;
        CompletableFuture<Crowd.Map2D> first = plan(level, goal, originX, originZ, size);
        if (first == null) {
            return null;
        }
        mobs.forEach(this::release);
        Crowd crowd = new Crowd(level, goal, originX, originZ, mobs, size <= REFRESH_LIMIT, first,
                () -> plan(level, goal, originX, originZ, size));
        crowds.add(crowd);
        return crowd;
    }

    private CompletableFuture<Crowd.Map2D> plan(ServerLevel level, BlockPos goal, int originX, int originZ, int size) {
        Terrain terrain = SurfaceScanner.scan(level, originX, originZ, size);
        int gx = goal.getX() - originX;
        int gz = goal.getZ() - originZ;
        if (!terrain.isWalkable(gx, gz)) {
            return null;
        }
        terrain.addGoal(gx, gz);
        return CompletableFuture.supplyAsync(() -> new Crowd.Map2D(terrain, solve(terrain)), executor);
    }

    /** How long the latest flow field took to solve. */
    public double lastSolveMillis() {
        return lastSolveMillis;
    }

    /** The crowd that was called last, or null when nobody is walking. */
    Crowd latest(ServerLevel level) {
        return crowds.reversed().stream().filter(crowd -> crowd.level() == level).findFirst().orElse(null);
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

    void tick(ServerLevel level) {
        crowds.removeIf(crowd -> crowd.level() == level && !crowd.tick());
    }

    void close() {
        crowds.clear();
        executor.execute(this::closeSolver);
        executor.shutdown();
    }

    private FlowField solve(Terrain terrain) {
        if (solver == null || solverSize != terrain.width()) {
            closeSolver();
            solver = FlowFieldSolvers.create(terrain.width(), terrain.depth());
            solverSize = terrain.width();
        }
        long start = System.nanoTime();
        FlowField field = solver.solve(terrain);
        lastSolveMillis = (System.nanoTime() - start) / 1e6;
        VoxelFlowMod.LOGGER.debug("Solved {}x{} with {} in {} ms", terrain.width(), terrain.depth(),
                solver.getClass().getSimpleName(), lastSolveMillis);
        return field;
    }

    private void closeSolver() {
        if (solver != null) {
            solver.close();
            solver = null;
        }
    }
}
