package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.dialogue.Action;
import io.github.kotselidis.voxelflow.dialogue.Outcome;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Carries out what villagers were asked to do, when it is possible. All methods run on the server thread. */
final class Errands {
    /** How far a call to the whole village carries. */
    private static final int VILLAGE_RADIUS = 64;
    private static final double LOSE_SIGHT = 48;
    private static final double WALK = 0.6;
    private static final double RUN = 0.8;
    private static final String[] COMING = {"Coming!", "What's going on?", "Wait for me!", "To the meeting!", "On my way."};
    private static final String[] RUNNING = {"Run!", "Get inside!", "Hurry, everyone!", "Bolt the doors!", "Oh no, oh no..."};
    private static final String[] LOST = {"Where do I go?", "I have no home!"};
    private static final int REPATH_TICKS = 10;
    private static final int LISTEN_TICKS = 20 * 6;
    private static final int STAY_TICKS = 20 * 30;
    private static final int HIDE_TICKS = 20 * 60;
    private static final int WALK_TICKS = 20 * 90;

    /** Follows {@code leader} if set, or just faces it when {@code speed} is 0, else walks to within {@code near} blocks of {@code place} if set, else stays put.
     * With {@code hide}, it then stays there until the time is up and any thunderstorm is over. */
    private record Errand(LivingEntity leader, BlockPos place, int near, double speed, int until, boolean hide) {
    }

    private record Going(News news, Runnable done) {
    }

    private final Map<Villager, Errand> errands = new HashMap<>();
    private final List<Going> news = new ArrayList<>();
    private final CrowdManager crowds;
    private final SpeechBubbles bubbles;

    Errands(CrowdManager crowds, SpeechBubbles bubbles) {
        this.crowds = crowds;
        this.bubbles = bubbles;
    }

    /** Makes a villager with nothing better to do stand still and face whoever is talking to it. */
    void listen(Villager villager, LivingEntity speaker) {
        if (!errands.containsKey(villager) && !crowds.isWalking(villager)) {
            errands.put(villager, new Errand(speaker, null, 0, 0, villager.tickCount + LISTEN_TICKS, false));
        }
    }

    Outcome perform(Action action, Villager villager, LivingEntity speaker) {
        if (action == Action.NONE || !villager.isAlive() || villager.isRemoved()
                || !speaker.isAlive() || speaker.level() != villager.level()) {
            return Outcome.JUST_TALK;
        }
        return switch (action) {
            case NONE -> Outcome.JUST_TALK;
            case FOLLOW -> {
                start(villager, new Errand(speaker, null, 0, WALK, Integer.MAX_VALUE, false));
                yield new Outcome("You agree and are now following the traveller.", "Lead the way.");
            }
            case STOP -> {
                start(villager, new Errand(null, null, 0, 0, villager.tickCount + STAY_TICKS, false));
                yield new Outcome("You agree and are now standing still here.", "I'll wait here.");
            }
            case HOME -> goHome(villager, false)
                    ? new Outcome("You agree and are now walking home.", "Home it is, then.")
                    : new Outcome("You cannot go home, because you have no home.", "I have no home to go to.");
            case GATHER -> gather(villager, speaker);
            case SHELTER -> shelter(villager);
        };
    }

    private Outcome gather(Villager villager, LivingEntity speaker) {
        Crowd crowd = crowds.gather((ServerLevel) villager.level(), speaker.blockPosition(), VILLAGE_RADIUS * 2, List.of());
        if (crowd == null) {
            return new Outcome("You cannot call the village here, because this is not open ground.",
                    "There's no room for them here.");
        }
        crowd.setOpen(true);
        crowd.onArrival(mob -> errands.put((Villager) mob, new Errand(null, null, 0, 0, mob.tickCount + STAY_TICKS, false)));
        BlockPos meeting = speaker.blockPosition();
        spread(villager, v -> {
            cancel(v);
            crowds.release(v);
            if (v.level().canSeeSky(v.blockPosition())) {
                crowd.add(v);
            } else {
                // The crowd's map only covers open ground.
                start(v, new Errand(null, meeting, 6, WALK, v.tickCount + WALK_TICKS, false));
            }
            return pick(v, COMING);
        }, () -> crowd.setOpen(false));
        return new Outcome("You agree and have just called the whole village to come here.", "Everyone, over here!");
    }

    private Outcome shelter(Villager villager) {
        if (village(villager).stream().noneMatch(v -> home(v) != null)) {
            return new Outcome("You are worried, because nobody here has a home to hide in.",
                    "But we have nowhere to hide!");
        }
        spread(villager, v -> pick(v, goHome(v, true) ? RUNNING : LOST), () -> { });
        return new Outcome("You believe the traveller and you are frightened.",
                "Shout a short, urgent warning to the whole village, telling everyone to run home.",
                "Everyone, get inside!");
    }

    /** Newer news replaces whatever was still going round. */
    private void spread(Villager source, Function<Villager, String> reaction, Runnable done) {
        ServerLevel level = (ServerLevel) source.level();
        endNews(level);
        news.add(new Going(new News(source, village(source), reaction, bubbles), done));
    }

    private void endNews(ServerLevel level) {
        news.removeIf(n -> {
            if (n.news.level() != level) {
                return false;
            }
            n.done.run();
            return true;
        });
    }

    private static String pick(Villager villager, String[] lines) {
        return lines[villager.getRandom().nextInt(lines.length)];
    }

    void cancel(Villager villager) {
        errands.remove(villager);
    }

    void stop(ServerLevel level) {
        endNews(level);
        errands.keySet().removeIf(v -> v.level() == level);
    }

    void tick(ServerLevel level) {
        news.removeIf(n -> {
            if (n.news.level() != level || n.news.tick()) {
                return false;
            }
            n.done.run();
            return true;
        });
        errands.entrySet().removeIf(e -> e.getKey().level() == level && !advance(e.getKey(), e.getValue()));
    }

    /** Returns false when the errand is over. */
    private static boolean advance(Villager villager, Errand errand) {
        if (!villager.isAlive() || villager.isRemoved()
                || villager.tickCount > errand.until && !(errand.hide && villager.level().isThundering())) {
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
            if (errand.speed == 0) {
                villager.getNavigation().stop();
                villager.getLookControl().setLookAt(leader);
                return true;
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
            double distance = villager.distanceToSqr(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            // Beds stand close together, so anywhere under the same roof will do.
            if (distance < errand.near * errand.near
                    || distance < 9 && !villager.level().canSeeSky(villager.blockPosition())) {
                villager.getNavigation().stop();
                return errand.hide;
            }
            if (villager.tickCount % REPATH_TICKS == 0) {
                villager.getNavigation().moveTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, errand.speed);
            }
            return true;
        }
        villager.getNavigation().stop();
        return true;
    }

    private boolean goHome(Villager villager, boolean hide) {
        BlockPos home = home(villager);
        if (home == null) {
            return false;
        }
        start(villager, new Errand(null, bedside(villager.level(), home), 2, hide ? RUN : WALK,
                villager.tickCount + (hide ? HIDE_TICKS : WALK_TICKS), hide));
        return true;
    }

    /** The free block at the foot of a bed. The bed itself can be closer to the outside of the wall behind it. */
    private static BlockPos bedside(Level level, BlockPos bed) {
        BlockState state = level.getBlockState(bed);
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            return bed;
        }
        BlockPos side = bed.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite(), 2);
        return level.getBlockState(side).getCollisionShape(level, side).isEmpty() ? side : bed;
    }

    private static BlockPos home(Villager villager) {
        return villager.getBrain().getMemory(MemoryModuleType.HOME)
                .filter(home -> home.dimension() == villager.level().dimension()).map(GlobalPos::pos).orElse(null);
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
