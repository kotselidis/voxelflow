package io.github.kotselidis.voxelflow.mod;

import io.github.kotselidis.voxelflow.Danger;
import io.github.kotselidis.voxelflow.Steering;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Lets villagers run from a whirlwind, to wherever it does not go. All methods run on the server thread. */
public final class Escape {
    private static final int MAP = 512;
    private static final double SPEED = 0.85;
    /** Outside the circle that the whirlwind goes round. Its middle is safe as well. */
    private static final double OUTSIDE = 108;
    private static final int PLACES_OUTSIDE = 12;
    /** A steered whirlwind can go anywhere, so there are safe places everywhere, this far apart. */
    private static final int SPACING = 36;
    private static final int LOOK_TICKS = 5;
    private static final int SCORE_TICKS = 10;
    /** How long the fright lasts once it is gone. */
    private static final int FRIGHT_TICKS = 40;
    /** Villagers this close to the middle count for the score. */
    private static final double CROWD_RADIUS = 128;
    /** How much farther than it should a steered whirlwind may get in one step. */
    private static final double LENIENCE = 1.5;
    private static final String[] CRIES = {"Run!", "It's coming this way!", "Get away from it!", "TornadoVM!", "This way, quick!"};
    private static final String[] SCREAMS = {"Whoaaa!", "Put me down!", "I can see my house!", "Not again!"};

    private static final class Threat {
        private final Whirlwind whirlwind;
        private final Foresight foresight;
        private final Updraft updraft = new Updraft();
        private Crowd fleeing;
        /** Null when it wanders by itself. */
        private final ServerPlayer pilot;
        /** Where the pilot has got it to. */
        private Vec3 steered;
        private int villagers;
        /** Whether the light of the flow field is only on for this. */
        private boolean lit;

        Threat(Whirlwind whirlwind, ServerPlayer pilot) {
            this.whirlwind = whirlwind;
            this.pilot = pilot;
            foresight = new Foresight(pilot == null ? null : pilot.getUUID());
            steered = new Vec3(whirlwind.x(), 0, whirlwind.z() + Steering.START);
        }

        Vec3 place(long now) {
            return pilot == null ? whirlwind.place(now) : steered;
        }
    }

    private final CrowdManager crowds;
    private final Errands errands;
    private final SpeechBubbles bubbles;
    private final Map<ServerLevel, Threat> threats = new HashMap<>();
    private String lastResult = "";

    Escape(CrowdManager crowds, Errands errands, SpeechBubbles bubbles) {
        this.crowds = crowds;
        this.errands = errands;
        this.bubbles = bubbles;
        crowds.addDanger(this::danger);
    }

    /** Lets a whirlwind loose, instead of the last one. */
    public void start(ServerLevel level, Whirlwind whirlwind) {
        stop(level);
        threats.put(level, new Threat(whirlwind, null));
        whirlwind.send(level);
    }

    /** Lets a player steer one around where they stand. Returns false when their game cannot do that. */
    public boolean fly(ServerPlayer pilot, int ticks) {
        if (!ServerPlayNetworking.canSend(pilot, Flying.Score.TYPE)) {
            return false;
        }
        ServerLevel level = pilot.level();
        stop(level);
        Threat threat = new Threat(new Whirlwind(pilot.getX(), pilot.getZ(), level.getGameTime(), ticks, 0, pilot.getId()), pilot);
        threat.villagers = level.getEntitiesOfClass(Villager.class, pilot.getBoundingBox().inflate(CROWD_RADIUS), Villager::isAlive).size();
        threat.lit = !VoxelFlowMod.flow().isWatching(pilot) && VoxelFlowMod.flow().show(pilot);
        threats.put(level, threat);
        threat.whirlwind.send(level);
        return true;
    }

    /** How the last flight went, in words. */
    String lastResult() {
        return lastResult;
    }

    public boolean isFlying(ServerPlayer player) {
        return threats.values().stream().anyMatch(t -> t.pilot == player);
    }

    /** The pilot's game says where the whirlwind is now. */
    void steer(ServerPlayer player, double x, double z) {
        Threat threat = threats.get(player.level());
        if (threat == null || threat.pilot != player || !Double.isFinite(x) || !Double.isFinite(z)) {
            return;
        }
        Vec3 middle = new Vec3(threat.whirlwind.x(), 0, threat.whirlwind.z());
        Vec3 way = shorten(new Vec3(x, 0, z).subtract(threat.steered), LENIENCE * Steering.SPEED / Steering.TICKS_PER_SECOND);
        threat.steered = middle.add(shorten(threat.steered.add(way).subtract(middle), Steering.LIMIT));
        Flying.Place place = new Flying.Place(threat.steered.x, threat.steered.z);
        for (ServerPlayer other : player.level().players()) {
            if (other != player && ServerPlayNetworking.canSend(other, Flying.Place.TYPE)) {
                ServerPlayNetworking.send(other, place);
            }
        }
    }

    private static Vec3 shorten(Vec3 v, double most) {
        double length = v.length();
        return length > most ? v.scale(most / length) : v;
    }

    /** Where it touches the ground, or null when there is none; y is not set. */
    public Vec3 place(ServerLevel level) {
        Threat threat = threats.get(level);
        return threat == null ? null : threat.place(level.getGameTime());
    }

    /** How many catches the pilot has made so far. */
    public int caught(ServerLevel level) {
        Threat threat = threats.get(level);
        return threat == null ? 0 : threat.updraft.caught();
    }

    void stop(ServerLevel level) {
        Threat threat = threats.remove(level);
        if (threat != null) {
            crowds.stop(threat.fleeing);
            land(level, threat);
        }
        Whirlwind.NONE.send(level);
    }

    /** Ends what only a steered whirlwind has. */
    private void land(ServerLevel level, Threat threat) {
        if (threat.pilot == null) {
            return;
        }
        threat.updraft.stop(level.getGameTime());
        lastResult = "You made " + threat.updraft.caught() + (threat.updraft.caught() == 1 ? " catch" : " catches") + " among " + threat.villagers + " villagers";
        if (threat.pilot.hasDisconnected()) {
            return;
        }
        if (threat.lit) {
            VoxelFlowMod.flow().hide(threat.pilot);
        }
        double miss = threat.foresight.miss();
        threat.pilot.sendSystemMessage(Component.literal(lastResult + "."
                + (Double.isNaN(miss) ? "" : String.format(Locale.ROOT, " In the end they knew where you would be three seconds later, to within %.0f blocks.", miss))));
    }

    /** Tells somebody who has just come in. */
    void greet(ServerPlayer player) {
        Threat threat = threats.get(player.level());
        if (threat != null && ServerPlayNetworking.canSend(player, Whirlwind.TYPE)) {
            ServerPlayNetworking.send(player, threat.whirlwind);
        }
    }

    /** How good the forecasts are, or null when there is no whirlwind. */
    public Foresight foresight(ServerLevel level) {
        Threat threat = threats.get(level);
        return threat == null ? null : threat.foresight;
    }

    /** Null when there is none. */
    private Danger danger(ServerLevel level) {
        Threat threat = threats.get(level);
        long now = level.getGameTime();
        if (threat == null || threat.whirlwind.strength(now) <= 0.02) {
            return null;
        }
        // Nobody knows where it will really go.
        Vec3 place = threat.place(now);
        return new Danger(threat.foresight.places(now, place.x, place.z));
    }

    void tick(ServerLevel level) {
        Threat threat = threats.get(level);
        if (threat == null) {
            return;
        }
        if (threat.pilot != null && (threat.pilot.hasDisconnected() || !threat.pilot.isAlive() || threat.pilot.level() != level)) {
            stop(level);
            return;
        }
        if (level.getGameTime() > threat.whirlwind.from() + threat.whirlwind.ticks()) {
            threats.remove(level);
            land(level, threat);
            if (threat.fleeing != null) {
                // Whoever is still running gets to a safe place first.
                threat.fleeing.setOpen(false);
            }
            return;
        }
        if (level.getGameTime() % Foresight.TICKS == 0) {
            Vec3 place = threat.place(level.getGameTime());
            threat.foresight.look(level.getGameTime(), place.x, place.z);
        }
        if (threat.pilot != null) {
            sweep(level, threat);
        }
        Danger danger = danger(level);
        if (danger == null || level.getGameTime() % LOOK_TICKS != 0) {
            return;
        }
        List<Villager> near = near(level, danger).stream().filter(v -> !threat.updraft.holds(v)).toList();
        threat.fleeing = scare(level, threat.fleeing, () -> refuges(threat.whirlwind), near, CRIES);
    }

    /**
     * Frightens villagers, and sends those who are outdoors running.
     *
     * @param fleeing the crowd they join, or null when there is none yet
     * @return the crowd they have joined, or null when there is nowhere to go
     */
    Crowd scare(ServerLevel level, Crowd fleeing, Supplier<List<BlockPos>> refuges, List<Villager> villagers, String[] cries) {
        Crowd crowd = fleeing;
        if (!crowds.isActive(crowd)) {
            crowd = crowds.flee(level, refuges.get(), MAP, SPEED);
            if (crowd == null) {
                return null;
            }
        }
        for (Villager villager : villagers) {
            if (isOutdoors(villager)) {
                Mood.feel(villager, Mood.AFRAID, FRIGHT_TICKS);
            }
            // Being indoors is safe, and so is anybody who is on the way there.
            if (!crowds.isWalking(villager) && !errands.isHiding(villager) && isOutdoors(villager)) {
                errands.cancel(villager);
                if (villager.isSleeping()) {
                    villager.stopSleeping();
                }
                crowd.add(villager);
                if (villager.getRandom().nextInt(12) == 0) {
                    bubbles.say(villager, cries[villager.getRandom().nextInt(cries.length)]);
                }
            }
        }
        return crowd;
    }

    /** Catches whoever is too close to a steered whirlwind. */
    private void sweep(ServerLevel level, Threat threat) {
        long now = level.getGameTime();
        Vec3 at = threat.steered;
        threat.updraft.tick(now, at.x, at.z);
        if (threat.whirlwind.strength(now) > 0.5) {
            AABB column = new AABB(at.x, level.getMinY(), at.z, at.x, level.getMaxY(), at.z).inflate(Updraft.REACH, 0, Updraft.REACH);
            for (Villager villager : level.getEntitiesOfClass(Villager.class, column, Villager::isAlive)) {
                if (Math.hypot(villager.getX() - at.x, villager.getZ() - at.z) < Updraft.REACH
                        && !threat.updraft.holds(villager) && isOutdoors(villager)) {
                    crowds.release(villager);
                    errands.cancel(villager);
                    threat.updraft.lift(villager, at.x, at.z);
                    if (villager.getRandom().nextInt(4) == 0) {
                        bubbles.say(villager, SCREAMS[villager.getRandom().nextInt(SCREAMS.length)]);
                    }
                }
            }
        }
        if (now % SCORE_TICKS == 0) {
            double miss = threat.foresight.miss();
            ServerPlayNetworking.send(threat.pilot, new Flying.Score(threat.updraft.caught(), Double.isNaN(miss) ? 0 : (float) miss));
        }
    }

    /** Trees are no shelter. */
    public static boolean isOutdoors(Villager villager) {
        return villager.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, villager.getBlockX(), villager.getBlockZ()) <= villager.getY() + 0.5;
    }

    private static List<Villager> near(ServerLevel level, Danger danger) {
        double[] at = danger.places();
        AABB box = new AABB(at[0], level.getMinY(), at[1], at[0], level.getMaxY(), at[1]);
        for (int i = 2; i < at.length; i += 2) {
            box = box.minmax(new AABB(at[i], level.getMinY(), at[i + 1], at[i], level.getMaxY(), at[i + 1]));
        }
        return level.getEntitiesOfClass(Villager.class, box.inflate(Danger.FEAR, 0, Danger.FEAR),
                v -> v.isAlive() && danger.isNear(v.getX(), v.getZ()));
    }

    /** The middle first. */
    private static List<BlockPos> refuges(Whirlwind whirlwind) {
        List<BlockPos> all = new ArrayList<>();
        all.add(BlockPos.containing(whirlwind.x(), 0, whirlwind.z()));
        if (whirlwind.isSteered()) {
            int most = (int) (Steering.LIMIT / SPACING);
            for (int z = -most; z <= most; z++) {
                for (int x = -most; x <= most; x++) {
                    // Within the pilot's reach, or there would soon be nobody left to catch.
                    if ((x != 0 || z != 0) && Math.hypot(x, z) * SPACING < Steering.LIMIT) {
                        all.add(all.getFirst().offset(x * SPACING, 0, z * SPACING));
                    }
                }
            }
            return all;
        }
        for (int i = 0; i < PLACES_OUTSIDE; i++) {
            double angle = i * 2 * Math.PI / PLACES_OUTSIDE;
            all.add(new BlockPos(Mth.floor(whirlwind.x() + OUTSIDE * Math.cos(angle)), 0,
                    Mth.floor(whirlwind.z() + OUTSIDE * Math.sin(angle))));
        }
        return all;
    }
}
