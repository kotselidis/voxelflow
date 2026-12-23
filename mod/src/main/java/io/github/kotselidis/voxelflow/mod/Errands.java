package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.dialogue.Action;
import io.github.kotselidis.voxelflow.dialogue.Outcome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Carries out what villagers were asked to do, when it is possible. All methods run on the server thread. */
final class Errands {
    /** How far a call to the whole village carries. */
    private static final int VILLAGE_RADIUS = 64;
    private static final double LOSE_SIGHT = 48;
    private static final double WALK = 0.6;
    private static final double RUN = 0.8;
    private static final int REPATH_TICKS = 10;
    private static final int STAY_TICKS = 20 * 30;
    private static final int WALK_TICKS = 20 * 90;

    /** Follows {@code leader} if set, else walks to {@code place} if set, else stays put. */
    private record Errand(LivingEntity leader, BlockPos place, double speed, int until) {
    }

    private final Map<Villager, Errand> errands = new HashMap<>();
    private final CrowdManager crowds;

    Errands(CrowdManager crowds) {
        this.crowds = crowds;
    }

    Outcome perform(Action action, Villager villager, LivingEntity speaker) {
        if (action == Action.NONE || !villager.isAlive() || villager.isRemoved()
                || !speaker.isAlive() || speaker.level() != villager.level()) {
            return Outcome.JUST_TALK;
        }
        return switch (action) {
            case NONE -> Outcome.JUST_TALK;
            case FOLLOW -> {
                start(villager, new Errand(speaker, null, WALK, Integer.MAX_VALUE));
                yield new Outcome("You agree and are now following the traveller.", "Lead the way.");
            }
            case STOP -> {
                start(villager, new Errand(null, null, 0, villager.tickCount + STAY_TICKS));
                yield new Outcome("You agree and are now standing still here.", "I'll wait here.");
            }
            case HOME -> goHome(villager, WALK)
                    ? new Outcome("You agree and are now walking home.", "Home it is, then.")
                    : new Outcome("You cannot go home, because you have no home.", "I have no home to go to.");
            case GATHER -> {
                List<Villager> village = village(villager);
                village.forEach(this::cancel);
                yield crowds.gather((ServerLevel) villager.level(), speaker.blockPosition(), VILLAGE_RADIUS * 2, village) != null
                        ? new Outcome("You agree and have just called the whole village to come here.", "Everyone, over here!")
                        : new Outcome("You cannot call the village here, because this is not open ground.", "There's no room for them here.");
            }
            case SHELTER -> {
                int running = 0;
                for (Villager v : village(villager)) {
                    if (goHome(v, RUN)) {
                        running++;
                    }
                }
                yield running > 0
                        ? new Outcome("You have just warned the whole village, and everyone is running home.", "Everyone, get inside!")
                        : new Outcome("You are worried, because nobody here has a home to hide in.", "But we have nowhere to hide!");
            }
        };
    }

    void cancel(Villager villager) {
        errands.remove(villager);
    }

    void stop(ServerLevel level) {
        errands.keySet().removeIf(v -> v.level() == level);
    }

    void tick(ServerLevel level) {
        errands.entrySet().removeIf(e -> e.getKey().level() == level && !advance(e.getKey(), e.getValue()));
    }

    /** Returns false when the errand is over. */
    private static boolean advance(Villager villager, Errand errand) {
        if (!villager.isAlive() || villager.isRemoved() || villager.tickCount > errand.until) {
            return false;
        }
        // Otherwise the villager's own plans would pull it elsewhere.
        villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (errand.leader != null) {
            LivingEntity leader = errand.leader;
            double distance = villager.distanceToSqr(leader);
            if (!leader.isAlive() || leader.isRemoved() || leader.level() != villager.level()
                    || distance > LOSE_SIGHT * LOSE_SIGHT) {
                return false;
            }
            if (distance < 9) {
                villager.getNavigation().stop();
            } else if (villager.tickCount % REPATH_TICKS == 0) {
                villager.getNavigation().moveTo(leader, errand.speed);
            }
            return true;
        }
        if (errand.place != null) {
            BlockPos p = errand.place;
            if (villager.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5) < 4) {
                villager.getNavigation().stop();
                return false;
            }
            if (villager.tickCount % REPATH_TICKS == 0) {
                villager.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, errand.speed);
            }
            return true;
        }
        villager.getNavigation().stop();
        return true;
    }

    private boolean goHome(Villager villager, double speed) {
        GlobalPos home = villager.getBrain().getMemory(MemoryModuleType.HOME).orElse(null);
        if (home == null || home.dimension() != villager.level().dimension()) {
            return false;
        }
        start(villager, new Errand(null, home.pos(), speed, villager.tickCount + WALK_TICKS));
        return true;
    }

    private void start(Villager villager, Errand errand) {
        crowds.release(villager);
        errands.put(villager, errand);
    }

    private static List<Villager> village(Villager centre) {
        return centre.level().getEntitiesOfClass(Villager.class, centre.getBoundingBox().inflate(VILLAGE_RADIUS),
                v -> v.isAlive() && !v.isSleeping());
    }
}
