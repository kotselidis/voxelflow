package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.dialogue.Action;
import io.github.kotselidis.voxelflow.dialogue.Outcome;
import io.github.kotselidis.voxelflow.trust.Warning;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Carries out what villagers were asked to do, when it is possible. All methods run on the server thread. */
final class Errands {
    /** How far a call to the whole village carries. */
    static final int VILLAGE_RADIUS = 64;
    private static final double LOSE_SIGHT = 48;
    private static final double WALK = 0.6;
    private static final double RUN = 0.8;
    private static final String[] COMING = {"Coming!", "What's going on?", "Wait for me!", "To the meeting!", "On my way."};
    private static final String[] RUNNING = {"Run!", "Get inside!", "Hurry, everyone!", "Bolt the doors!", "Oh no, oh no..."};
    private static final String[] LOST = {"Where do I go?", "I have no home!"};
    private static final String[] DOUBTING = {"Not this time.", "We've heard that before.", "Nice try!", "Fool me once..."};
    private static final String[] FOOLED = {"There's nothing out there!", "You made that up!", "Very funny.", "I ran for nothing!"};
    private static final String[] SORRY = {"It was true!", "You were right!", "It's real! Run!", "We should have listened!"};
    /** A warning with no danger in sight after this long was a false alarm. */
    private static final int PROOF_TICKS = 20 * 30;
    private static final int COMPLAIN_TICKS = 20 * 25;
    private static final double DANGER_RADIUS = 32;
    private static final int REPATH_TICKS = 10;
    private static final int LISTEN_TICKS = 20 * 6;
    private static final int STAY_TICKS = 20 * 30;
    private static final int HIDE_TICKS = 20 * 60;
    private static final int WALK_TICKS = 20 * 90;

    /** Follows {@code leader} to within {@code near} blocks if set, or just faces it when {@code speed} is 0, else walks to within {@code near} blocks of {@code place} if set, else stays put.
     * {@code arrived} runs on first reaching the leader. With {@code hide}, it then stays there until the time is up and any thunderstorm is over. */
    private record Errand(LivingEntity leader, BlockPos place, int near, double speed, int until, boolean hide, Once arrived) {
        Errand(LivingEntity leader, BlockPos place, int near, double speed, int until, boolean hide) {
            this(leader, place, near, speed, until, hide, null);
        }
    }

    private static final class Once {
        private Runnable action;

        Once(Runnable action) {
            this.action = action;
        }

        void run() {
            if (action != null) {
                action.run();
                action = null;
            }
        }
    }

    private record Going(News news, Runnable done) {
    }

    /** Lets a villager react in its own words; false when it cannot right now. */
    interface Voice {
        boolean remark(Villager villager, Outcome outcome);
    }

    /** The first few villagers to react find their own words. The rest use stock lines, as the model takes turns. */
    private static final class Speakers {
        private final Voice voice;
        private int left = 5;

        Speakers(Voice voice) {
            this.voice = voice;
        }

        String speak(Villager villager, Outcome outcome) {
            if (left > 0 && voice.remark(villager, outcome)) {
                left--;
                return "";
            }
            return outcome.line();
        }
    }

    /** A warning that has yet to prove true or false. */
    private static final class Alarm {
        private final Villager told;
        private final LivingEntity speaker;
        private final String message;
        private final Warning warning;
        private final Voice voice;
        private final long until;
        private final Set<Villager> believers = new LinkedHashSet<>();
        private final Set<Villager> doubters = new LinkedHashSet<>();
        /** Null until known. */
        private Boolean wasTrue;

        Alarm(Villager told, LivingEntity speaker, String message, Voice voice, long until) {
            this.told = told;
            this.speaker = speaker;
            this.message = message;
            this.warning = Trust.warning(speaker, Warning.Topic.of(message));
            this.voice = voice;
            this.until = until;
        }

        /** Everybody the word has reached. */
        Set<Villager> heard() {
            Set<Villager> all = new LinkedHashSet<>(believers);
            all.addAll(doubters);
            all.add(told);
            return all;
        }
    }

    private final List<Alarm> alarms = new ArrayList<>();
    private final Map<Villager, Errand> errands = new HashMap<>();
    private final List<Going> news = new ArrayList<>();
    private final CrowdManager crowds;
    private final SpeechBubbles bubbles;
    private final Trust trust;

    Errands(CrowdManager crowds, SpeechBubbles bubbles, Trust trust) {
        this.trust = trust;
        this.crowds = crowds;
        this.bubbles = bubbles;
    }

    /** Makes a villager with nothing better to do stand still and face whoever is talking to it. */
    void listen(Villager villager, LivingEntity speaker) {
        if (!errands.containsKey(villager) && !crowds.isWalking(villager)) {
            errands.put(villager, new Errand(speaker, null, 0, 0, villager.tickCount + LISTEN_TICKS, false));
        }
    }

    /** Sends a villager over to someone; {@code arrived} runs once it is close enough to talk. */
    void visit(Villager villager, LivingEntity other, int ticks, Runnable arrived) {
        start(villager, new Errand(other, null, 3, WALK, villager.tickCount + ticks, false, new Once(arrived)));
    }

    /** Whether a villager is running for cover or already there. */
    boolean isHiding(Villager villager) {
        Errand errand = errands.get(villager);
        return errand != null && errand.hide;
    }

    Outcome perform(Action action, Villager villager, LivingEntity speaker, String message, Voice voice) {
        if (action == Action.NONE || !villager.isAlive() || villager.isRemoved()
                || !speaker.isAlive() || speaker.level() != villager.level()) {
            return Outcome.JUST_TALK;
        }
        return switch (action) {
            case NONE -> Outcome.JUST_TALK;
            case FOLLOW -> {
                start(villager, new Errand(speaker, null, 3, WALK, Integer.MAX_VALUE, false));
                yield new Outcome("You agree and are now following the traveller.", "Lead the way.");
            }
            case STOP -> {
                start(villager, new Errand(null, null, 0, 0, villager.tickCount + STAY_TICKS, false));
                yield new Outcome("You agree and are now standing still here.", "I'll wait here.");
            }
            case HOME -> goHome(villager, false)
                    ? new Outcome("You agree and are now walking home.", "Home it is, then.")
                    : sad(villager, "You cannot go home, because you have no home.", "I have no home to go to.");
            case GATHER -> gather(villager, speaker);
            case SHELTER -> shelter(villager, speaker, message, voice);
        };
    }

    private static Outcome sad(Villager villager, String situation, String line) {
        Mood.feel(villager, Mood.SAD, 160);
        return new Outcome(situation, line);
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
        spread(villager, village(villager), v -> {
            cancel(v);
            crowds.release(v);
            if (v.level().canSeeSky(v.blockPosition())) {
                crowd.add(v);
            } else {
                // The crowd's map only covers open ground.
                start(v, new Errand(null, meeting, 6, WALK, v.tickCount + WALK_TICKS, false));
            }
            Mood.feel(v, Mood.HAPPY, 200);
            return pick(v, COMING);
        }, () -> crowd.setOpen(false));
        return new Outcome("You agree and have just called the whole village to come here.", "Everyone, over here!");
    }

    private Outcome shelter(Villager villager, LivingEntity speaker, String message, Voice voice) {
        List<Villager> village = village(villager);
        if (village.stream().noneMatch(v -> home(v) != null)) {
            return new Outcome("You are worried, because nobody here has a home to hide in.",
                    "But we have nowhere to hide!");
        }
        boolean danger = isDangerous(villager);
        Warning heard = Trust.warning(speaker, Warning.Topic.of(message));
        boolean believed = danger || trust.believes(villager, heard);
        Alarm alarm = alarm(villager, speaker, message, voice);
        Speakers speakers = new Speakers(voice);
        spread(villager, village, v -> {
            String warning = "A neighbour passes on a warning from the traveller: \"" + message + "\" ";
            boolean proven = Boolean.TRUE.equals(alarm.wasTrue);
            boolean believes = danger || proven || trust.believes(v, heard);
            if (alarm.wasTrue != null) {
                // The word reached this one after the matter was settled.
                trust.remember(v, alarm.warning, alarm.wasTrue);
            }
            if (believes) {
                alarm.believers.add(v);
                Mood.feel(v, Mood.AFRAID, 160);
                boolean home = goHome(v, true);
                return v == villager ? "" : speakers.speak(v, new Outcome(warning
                        + (home ? "You believe it and are running home." : "You believe it, but you have no home to hide in."),
                        "Shout one short sentence, in character, to make your neighbours run home too.", pick(v, home ? RUNNING : LOST)));
            }
            alarm.doubters.add(v);
            Mood.feel(v, Mood.DOUBTFUL, 160);
            return v == villager ? "" : speakers.speak(v, new Outcome(warning
                    + "You do not believe it, because the traveller lied about danger before. You stay outside.",
                    "Mock the traveller in one short sentence, in character, for trying the same trick twice.", pick(v, DOUBTING)));
        });
        return believed ? new Outcome("You believe the traveller and you are frightened.",
                "Shout a short, urgent warning to the whole village, telling everyone to run home.",
                "Everyone, get inside!")
                : new Outcome("The traveller gave a false warning before, and you ran home for nothing. "
                + "You do not believe this one, so you stay outside and keep working.",
                "Tell the traveller, in one short sentence, that you will not fall for the same lie again.", "You fooled us once already.");
    }

    /** Repeating a warning that is still open does not buy a liar more time. */
    private Alarm alarm(Villager told, LivingEntity speaker, String message, Voice voice) {
        for (Alarm a : alarms) {
            if (a.speaker == speaker && a.told.level() == told.level() && a.warning.topic() == Warning.Topic.of(message)) {
                return a;
            }
        }
        Alarm alarm = new Alarm(told, speaker, message, voice, told.level().getGameTime() + PROOF_TICKS);
        alarms.add(alarm);
        return alarm;
    }

    /** Whether there is anything to hide from. */
    private static boolean isDangerous(Villager villager) {
        return isHere(Warning.Topic.OTHER, Set.of(villager));
    }

    /** Whether the danger warned of is near any of {@code villagers}. A warning that names none is true if there is any. */
    private static boolean isHere(Warning.Topic danger, Set<Villager> villagers) {
        Villager first = villagers.iterator().next();
        if (danger != Warning.Topic.MONSTER && first.level().isThundering()) {
            return true;
        }
        if (danger == Warning.Topic.STORM) {
            return false;
        }
        List<AABB> near = villagers.stream().filter(v -> v.isAlive() && !v.isRemoved())
                .map(v -> v.getBoundingBox().inflate(DANGER_RADIUS)).toList();
        return near.stream().reduce(AABB::minmax).filter(all -> !first.level().getEntitiesOfClass(Monster.class, all,
                m -> m.isAlive() && near.stream().anyMatch(m.getBoundingBox()::intersects)).isEmpty()).isPresent();
    }

    /** Returns false once the village knows whether the warning was true. */
    private boolean judge(Alarm alarm) {
        long now = alarm.told.level().getGameTime();
        if (now % 20 == 0 && isHere(alarm.warning.topic(), alarm.heard())) {
            provenRight(alarm);
            return false;
        }
        if (now < alarm.until) {
            return true;
        }
        provenWrong(alarm);
        return false;
    }

    private void remember(Alarm alarm, boolean wasTrue) {
        alarm.wasTrue = wasTrue;
        for (Set<Villager> heard : List.of(alarm.believers, alarm.doubters)) {
            heard.stream().filter(v -> v.isAlive() && !v.isRemoved())
                    .forEach(v -> trust.remember(v, alarm.warning, wasTrue));
        }
    }

    private void provenRight(Alarm alarm) {
        remember(alarm, true);
        Speakers speakers = new Speakers(alarm.voice);
        reveal(alarm.told, alarm.doubters, v -> {
            Mood.feel(v, Mood.AFRAID, 160);
            boolean home = goHome(v, true);
            return speakers.speak(v, new Outcome("The traveller warned you: \"" + alarm.message
                    + "\" You did not believe it. Now the danger is really here, and you are running home.",
                    "Cry out, in one short sentence and in character, that the traveller told the truth and you should have listened.",
                    pick(v, home ? SORRY : LOST)));
        });
    }

    private void provenWrong(Alarm alarm) {
        remember(alarm, false);
        if (isHere(Warning.Topic.OTHER, alarm.heard())) {
            // Something else is out there, so nobody comes out to complain.
            return;
        }
        // Whoever has found something else to do by now lets it go.
        alarm.believers.removeIf(v -> !errands.containsKey(v) || !errands.get(v).hide);
        Speakers speakers = new Speakers(alarm.voice);
        reveal(alarm.told, alarm.believers, v -> {
            // They come back to have a word with whoever fooled them.
            Once complain = new Once(() -> {
                String line = speakers.speak(v, new Outcome("The traveller warned you: \"" + alarm.message
                        + "\" You ran home and hid, but there was no danger at all. The traveller lied to you.",
                        "Tell the traveller off in one short, angry sentence, in character. Mention the work you left behind because of the lie.", pick(v, FOOLED)));
                if (!line.isEmpty() && v.getRandom().nextInt(3) == 0) {
                    bubbles.say(v, line);
                }
            });
            Mood.feel(v, Mood.DOUBTFUL, COMPLAIN_TICKS);
            start(v, new Errand(alarm.speaker, null, 3 + v.getRandom().nextInt(5), WALK,
                    v.tickCount + COMPLAIN_TICKS, false, complain));
            return "";
        });
    }

    /** Lets each of {@code those} find out for itself. */
    private void reveal(Villager first, Set<Villager> those, Function<Villager, String> reaction) {
        List<Villager> there = those.stream().filter(v -> v.isAlive() && !v.isRemoved()).toList();
        if (!there.isEmpty()) {
            spread(there.contains(first) ? first : there.getFirst(), there, reaction);
            news.getLast().news.isPlainToSee();
        }
    }

    private void spread(Villager source, List<Villager> village, Function<Villager, String> reaction) {
        spread(source, village, reaction, () -> { });
    }

    /** Newer news replaces whatever was still going round. */
    private void spread(Villager source, List<Villager> village, Function<Villager, String> reaction, Runnable done) {
        ServerLevel level = (ServerLevel) source.level();
        endNews(level);
        news.add(new Going(new News(source, village, reaction, bubbles), done));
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
        alarms.removeIf(a -> a.told.level() == level);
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
        for (Alarm alarm : List.copyOf(alarms)) {
            if (alarm.told.level() == level && !judge(alarm)) {
                alarms.remove(alarm);
            }
        }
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
            if (distance < errand.near * errand.near) {
                villager.getNavigation().stop();
                villager.getLookControl().setLookAt(leader);
                if (errand.arrived != null) {
                    errand.arrived.run();
                }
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
